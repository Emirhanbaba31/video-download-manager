package com.vdm.mobile.viewmodel

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vdm.mobile.EngineInitState
import com.vdm.mobile.VdmApplication
import com.vdm.mobile.data.AccentTheme
import com.vdm.mobile.data.AppSettings
import com.vdm.mobile.data.AudioFormat
import com.vdm.mobile.data.DetectedMedia
import com.vdm.mobile.data.DownloadJob
import com.vdm.mobile.data.DownloadRequest
import com.vdm.mobile.data.LibraryFilter
import com.vdm.mobile.data.MediaItem
import com.vdm.mobile.data.MediaType
import com.vdm.mobile.data.SubtitleTrack
import com.vdm.mobile.data.SurfaceMood
import com.vdm.mobile.data.VdmTab
import com.vdm.mobile.data.VideoContainer
import com.vdm.mobile.data.VideoPreview
import com.vdm.mobile.data.VideoQuality
import com.vdm.mobile.engine.MediaSniffer
import com.vdm.mobile.engine.ProgressParser
import com.vdm.mobile.engine.YtDlpUpdateOutcome
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface PreviewUiState {
    data object Idle : PreviewUiState
    data object Loading : PreviewUiState
    data class Loaded(val preview: VideoPreview) : PreviewUiState
    data class Error(val message: String, val suggestBrowser: Boolean = false) : PreviewUiState
}

sealed interface YtDlpUpdateUiState {
    data object Idle : YtDlpUpdateUiState
    data object Updating : YtDlpUpdateUiState
    data class Message(val text: String, val isError: Boolean = false) : YtDlpUpdateUiState
}

class VdmViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as VdmApplication
    private val settingsRepo = app.settingsRepository
    private val engine = app.downloadEngine
    private val manager = app.downloadManager

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val engineInitState: StateFlow<EngineInitState> = app.engineInitState
    val jobs: StateFlow<List<DownloadJob>> = manager.jobs
    val library: StateFlow<List<MediaItem>> = manager.library

    private val _selectedTab = MutableStateFlow(VdmTab.DOWNLOAD)
    val selectedTab: StateFlow<VdmTab> = _selectedTab.asStateFlow()

    private val _urlInput = MutableStateFlow("")
    val urlInput: StateFlow<String> = _urlInput.asStateFlow()

    private val _clipboardUrl = MutableStateFlow<String?>(null)
    val clipboardUrl: StateFlow<String?> = _clipboardUrl.asStateFlow()

    private val _previewState = MutableStateFlow<PreviewUiState>(PreviewUiState.Idle)
    val previewState: StateFlow<PreviewUiState> = _previewState.asStateFlow()

    private val _mediaType = MutableStateFlow(MediaType.VIDEO)
    val mediaType: StateFlow<MediaType> = _mediaType.asStateFlow()

    private val _videoQuality = MutableStateFlow(VideoQuality.FHD_1080)
    val videoQuality: StateFlow<VideoQuality> = _videoQuality.asStateFlow()

    private val _videoContainer = MutableStateFlow(VideoContainer.MP4)
    val videoContainer: StateFlow<VideoContainer> = _videoContainer.asStateFlow()

    private val _audioFormat = MutableStateFlow(AudioFormat.MP3)
    val audioFormat: StateFlow<AudioFormat> = _audioFormat.asStateFlow()

    private val _embedSubtitles = MutableStateFlow(false)
    val embedSubtitles: StateFlow<Boolean> = _embedSubtitles.asStateFlow()

    private val _embedMetadata = MutableStateFlow(true)
    val embedMetadata: StateFlow<Boolean> = _embedMetadata.asStateFlow()

    private val _useAria2c = MutableStateFlow(true)
    val useAria2c: StateFlow<Boolean> = _useAria2c.asStateFlow()

    private val _downloadPlaylist = MutableStateFlow(false)
    val downloadPlaylist: StateFlow<Boolean> = _downloadPlaylist.asStateFlow()

    private val _libraryFilter = MutableStateFlow(LibraryFilter.ALL)
    val libraryFilter: StateFlow<LibraryFilter> = _libraryFilter.asStateFlow()

    private val _activePlayerItem = MutableStateFlow<MediaItem?>(null)
    val activePlayerItem: StateFlow<MediaItem?> = _activePlayerItem.asStateFlow()

    private val _ytDlpUpdateState = MutableStateFlow<YtDlpUpdateUiState>(YtDlpUpdateUiState.Idle)
    val ytDlpUpdateState: StateFlow<YtDlpUpdateUiState> = _ytDlpUpdateState.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _browserCurrentUrl = MutableStateFlow("https://www.google.com")
    val browserCurrentUrl: StateFlow<String> = _browserCurrentUrl.asStateFlow()

    private val _browserPendingUrl = MutableStateFlow<String?>(null)
    val browserPendingUrl: StateFlow<String?> = _browserPendingUrl.asStateFlow()

    private val _detectedBrowserMedia = MutableStateFlow<List<DetectedMedia>>(emptyList())
    val detectedBrowserMedia: StateFlow<List<DetectedMedia>> = _detectedBrowserMedia.asStateFlow()

    // Survives configuration changes while runtime permission dialogs are open
    private var pendingBrowserDownload: Pair<DetectedMedia, MediaType>? = null

    private var analyzeJob: Job? = null
    private var defaultsLoaded = false

    init {
        viewModelScope.launch {
            settingsRepo.settingsFlow.collect { s ->
                if (!defaultsLoaded) {
                    defaultsLoaded = true
                    _mediaType.value = s.defaultMediaType
                    _videoQuality.value = s.defaultVideoQuality
                    _videoContainer.value = s.defaultVideoContainer
                    _audioFormat.value = s.defaultAudioFormat
                    _embedSubtitles.value = s.embedSubtitles
                    _embedMetadata.value = s.embedMetadata
                    _useAria2c.value = s.useAria2c
                }
            }
        }
    }

    fun selectTab(tab: VdmTab) {
        _selectedTab.value = tab
    }

    fun setUrlInput(value: String) {
        _urlInput.value = value
        if (value.isBlank()) {
            analyzeJob?.cancel()
            _previewState.value = PreviewUiState.Idle
        }
    }

    fun checkClipboard(context: Context) {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        val clip = cm.primaryClip ?: return
        if (clip.itemCount <= 0) return
        val text = clip.getItemAt(0).coerceToText(context)?.toString()
        val found = ProgressParser.extractFirstUrl(text)
        _clipboardUrl.value = if (found != null && found != _urlInput.value.trim()) found else null
    }

    fun applyClipboardUrl() {
        val url = _clipboardUrl.value ?: return
        _urlInput.value = url
        _clipboardUrl.value = null
        analyzeUrl(url)
    }

    fun pasteFromClipboard(context: Context) {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        val clip = cm.primaryClip ?: return
        if (clip.itemCount <= 0) {
            showToast("Panoda metin bulunamadı")
            return
        }
        val text = clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
        val url = ProgressParser.extractFirstUrl(text)
        if (url != null) {
            _urlInput.value = url
            _clipboardUrl.value = null
            analyzeUrl(url)
        } else if (text.isNotBlank()) {
            _urlInput.value = text.trim()
            showToast("Geçerli bir URL algılanmadı")
        }
    }

    fun analyzeUrl(overrideUrl: String? = null) {
        val raw = (overrideUrl ?: _urlInput.value).trim()
        val url = ProgressParser.extractFirstUrl(raw)
        if (url == null) {
            _previewState.value = PreviewUiState.Error("Geçerli bir http/https bağlantısı girin")
            return
        }
        _urlInput.value = url
        analyzeJob?.cancel()
        analyzeJob = viewModelScope.launch {
            _previewState.value = PreviewUiState.Loading
            runCatching {
                engine.fetchInfo(url)
            }.onSuccess { preview ->
                _previewState.value = PreviewUiState.Loaded(preview)
                if (preview.isPlaylist) {
                    _downloadPlaylist.value = false
                }
            }.onFailure { e ->
                val rawErr = e.localizedMessage.orEmpty()
                val isBlockedOrGeneric = rawErr.contains("Cloudflare", ignoreCase = true) ||
                    rawErr.contains("HTTP Error 403", ignoreCase = true) ||
                    rawErr.contains("impersonation", ignoreCase = true) ||
                    rawErr.contains("Unsupported URL", ignoreCase = true) ||
                    rawErr.contains("No video formats found", ignoreCase = true)
                val friendly = when {
                    rawErr.contains("Cloudflare", ignoreCase = true) ||
                        rawErr.contains("impersonation", ignoreCase = true) ->
                        "Bu site doğrulama/koruma kullandığı için doğrudan analiz edilemiyor. Dahili Tarayıcıda açıp videoyu oynatarak indirebilirsin."
                    rawErr.contains("Unsupported URL", ignoreCase = true) ||
                        rawErr.contains("No video formats found", ignoreCase = true) ->
                        "Doğrudan video akışı bulunamadı. Dahili Tarayıcıda açıp videoyu oynattığında VDM akışı otomatik algılar."
                    rawErr.contains("HTTP Error 403", ignoreCase = true) ->
                        "Site doğrudan erişimi reddetti (403). Dahili Tarayıcıda açıp videoyu oynatarak indirebilirsin."
                    else -> rawErr.take(180).ifBlank { "Bağlantı analiz edilemedi" }
                }
                _previewState.value = PreviewUiState.Error(friendly, suggestBrowser = isBlockedOrGeneric)
            }
        }
    }

    fun setMediaType(type: MediaType) { _mediaType.value = type }
    fun setVideoQuality(q: VideoQuality) { _videoQuality.value = q }
    fun setVideoContainer(c: VideoContainer) { _videoContainer.value = c }
    fun setAudioFormat(f: AudioFormat) { _audioFormat.value = f }
    fun setEmbedSubtitles(v: Boolean) { _embedSubtitles.value = v }
    fun setEmbedMetadata(v: Boolean) { _embedMetadata.value = v }
    fun setUseAria2c(v: Boolean) { _useAria2c.value = v }
    fun setDownloadPlaylist(v: Boolean) { _downloadPlaylist.value = v }
    fun setLibraryFilter(filter: LibraryFilter) { _libraryFilter.value = filter }

    fun startDownload(): Boolean {
        val url = ProgressParser.extractFirstUrl(_urlInput.value.trim())
        if (url == null) {
            showToast("Önce geçerli bir bağlantı girin")
            return false
        }
        val preview = (_previewState.value as? PreviewUiState.Loaded)?.preview
        val request = DownloadRequest(
            url = url,
            title = preview?.title.orEmpty(),
            thumbnailUrl = preview?.thumbnailUrl.orEmpty(),
            uploader = preview?.uploader.orEmpty(),
            durationSec = preview?.durationSec ?: 0L,
            mediaType = _mediaType.value,
            videoQuality = _videoQuality.value,
            videoContainer = _videoContainer.value,
            audioFormat = _audioFormat.value,
            embedSubtitles = _embedSubtitles.value,
            embedMetadata = _embedMetadata.value,
            useAria2c = _useAria2c.value,
            downloadPlaylist = _downloadPlaylist.value
        )
        manager.enqueue(request)
        _urlInput.value = ""
        _previewState.value = PreviewUiState.Idle
        _selectedTab.value = VdmTab.QUEUE
        showToast("Kuyruğa eklendi")
        return true
    }

    fun setBrowserCurrentUrl(url: String) {
        if (url.isNotBlank()) {
            _browserCurrentUrl.value = url
        }
    }

    fun openInBrowser(url: String? = null) {
        val target = (url ?: _urlInput.value).trim()
        if (target.isNotBlank()) {
            _browserCurrentUrl.value = target
            _browserPendingUrl.value = target
        }
        _selectedTab.value = VdmTab.BROWSER
    }

    fun consumeBrowserPendingUrl() {
        _browserPendingUrl.value = null
    }

    fun onBrowserMediaDetected(media: DetectedMedia) {
        _detectedBrowserMedia.value = MediaSniffer.mergeDetected(_detectedBrowserMedia.value, media)
    }

    fun clearDetectedBrowserMedia() {
        _detectedBrowserMedia.value = emptyList()
    }

    fun setPendingBrowserDownload(media: DetectedMedia?, mediaType: MediaType = MediaType.VIDEO) {
        pendingBrowserDownload = if (media != null) media to mediaType else null
    }

    fun executePendingDownloadOrStart() {
        val target = pendingBrowserDownload
        if (target != null) {
            pendingBrowserDownload = null
            enqueueDetectedMedia(target.first, target.second)
        } else {
            startDownload()
        }
    }

    fun clearPendingBrowserDownload() {
        pendingBrowserDownload = null
    }

    fun enqueueDetectedMedia(media: DetectedMedia, mediaType: MediaType) {
        if (media.isDrmProtected) {
            showToast("DRM korumalı yayınlar indirilemez")
            return
        }
        val s = settings.value
        val isSniffed = media.kind != "Sayfa"
        val request = DownloadRequest(
            url = media.url,
            title = media.pageTitle.ifBlank { media.displayName },
            uploader = media.host,
            mediaType = mediaType,
            videoQuality = s.defaultVideoQuality,
            videoContainer = s.defaultVideoContainer,
            audioFormat = s.defaultAudioFormat,
            embedSubtitles = false,
            embedMetadata = if (isSniffed) false else s.embedMetadata,
            useAria2c = s.useAria2c,
            downloadPlaylist = false,
            referer = media.referer,
            origin = media.origin,
            userAgent = media.userAgent,
            cookieHeader = media.cookieHeader,
            isSniffedStream = isSniffed,
            streamKind = if (isSniffed) media.kind else ""
        )
        manager.enqueue(request)
        _selectedTab.value = VdmTab.QUEUE
        showToast("Tarayıcı akışı kuyruğa eklendi")
    }

    fun cancelJob(jobId: String) = manager.cancelJob(jobId)
    fun retryJob(jobId: String) = manager.retryJob(jobId)
    fun removeJob(jobId: String) = manager.removeJob(jobId)
    fun clearFinishedJobs() {
        manager.clearFinishedJobs()
        showToast("Tamamlananlar temizlendi")
    }

    fun openPlayer(item: MediaItem) {
        _activePlayerItem.value = item
    }

    fun openCompletedJobInPlayer(job: DownloadJob) {
        val uri = job.outputUri ?: return
        val existing = library.value.firstOrNull { it.contentUri == uri }
        if (existing != null) {
            _activePlayerItem.value = existing
            return
        }
        _activePlayerItem.value = MediaItem(
            id = job.id,
            title = job.request.title.ifBlank { job.outputFileName ?: "Medya" },
            uploader = job.request.uploader,
            sourceUrl = job.request.url,
            thumbnailUrl = job.request.thumbnailUrl,
            mediaType = job.request.mediaType,
            extension = job.outputFileName?.substringAfterLast('.', "mp4") ?: "mp4",
            contentUri = uri,
            fileSizeBytes = job.fileSizeBytes,
            durationSec = job.request.durationSec
        )
    }

    fun closePlayer() {
        _activePlayerItem.value = null
    }

    fun attachSubtitleToMedia(item: MediaItem, track: SubtitleTrack) {
        manager.attachExternalSubtitle(item.id, track)
        _activePlayerItem.value?.let { cur ->
            if (cur.id == item.id) {
                val updated = cur.subtitles.filterNot { it.uri == track.uri } + track
                _activePlayerItem.value = cur.copy(subtitles = updated)
            }
        }
    }

    fun clearExternalSubtitles(item: MediaItem) {
        manager.clearExternalSubtitles(item.id)
        _activePlayerItem.value?.let { cur ->
            if (cur.id == item.id) {
                _activePlayerItem.value = cur.copy(subtitles = emptyList())
            }
        }
    }

    fun deleteLibraryItem(itemId: String) {
        if (_activePlayerItem.value?.id == itemId) {
            _activePlayerItem.value = null
        }
        manager.deleteLibraryItem(itemId)
        showToast("Dosya silindi")
    }

    // Settings mutations
    fun setSurfaceMood(mood: SurfaceMood) = viewModelScope.launch { settingsRepo.setSurfaceMood(mood) }
    fun setAccentTheme(accent: AccentTheme) = viewModelScope.launch { settingsRepo.setAccentTheme(accent) }
    fun setDefaultMediaType(type: MediaType) = viewModelScope.launch {
        settingsRepo.setDefaultMediaType(type)
        _mediaType.value = type
    }
    fun setDefaultVideoQuality(q: VideoQuality) = viewModelScope.launch {
        settingsRepo.setDefaultVideoQuality(q)
        _videoQuality.value = q
    }
    fun setDefaultVideoContainer(c: VideoContainer) = viewModelScope.launch {
        settingsRepo.setDefaultVideoContainer(c)
        _videoContainer.value = c
    }
    fun setDefaultAudioFormat(f: AudioFormat) = viewModelScope.launch {
        settingsRepo.setDefaultAudioFormat(f)
        _audioFormat.value = f
    }
    fun setDefaultEmbedSubtitles(v: Boolean) = viewModelScope.launch {
        settingsRepo.setEmbedSubtitles(v)
        _embedSubtitles.value = v
    }
    fun setDefaultEmbedMetadata(v: Boolean) = viewModelScope.launch {
        settingsRepo.setEmbedMetadata(v)
        _embedMetadata.value = v
    }
    fun setDefaultUseAria2c(v: Boolean) = viewModelScope.launch {
        settingsRepo.setUseAria2c(v)
        _useAria2c.value = v
    }
    fun setWifiOnly(v: Boolean) = viewModelScope.launch { settingsRepo.setWifiOnly(v) }
    fun setSpeedLimitKbps(kbps: Int) = viewModelScope.launch { settingsRepo.setSpeedLimitKbps(kbps) }

    fun updateYtDlp() {
        if (manager.hasActiveOrQueuedJobs()) {
            showToast("Aktif indirmeler bitmeden çekirdek güncellenemez")
            return
        }
        if (_ytDlpUpdateState.value is YtDlpUpdateUiState.Updating) return

        viewModelScope.launch {
            _ytDlpUpdateState.value = YtDlpUpdateUiState.Updating
            val (outcome, detail) = engine.updateYtDlp()
            when (outcome) {
                YtDlpUpdateOutcome.UPDATED -> {
                    app.refreshYtDlpVersion()
                    val vLabel = detail?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                    _ytDlpUpdateState.value = YtDlpUpdateUiState.Message("yt-dlp güncellendi$vLabel")
                }
                YtDlpUpdateOutcome.ALREADY_UP_TO_DATE -> {
                    app.refreshYtDlpVersion()
                    _ytDlpUpdateState.value = YtDlpUpdateUiState.Message("yt-dlp zaten en güncel sürümde")
                }
                YtDlpUpdateOutcome.FAILED -> {
                    _ytDlpUpdateState.value = YtDlpUpdateUiState.Message(
                        text = "Güncelleme başarısız: ${detail ?: "Ağ hatası"}",
                        isError = true
                    )
                }
            }
        }
    }

    fun showToast(message: String) {
        viewModelScope.launch {
            _toastMessage.value = message
            delay(2600L)
            if (_toastMessage.value == message) {
                _toastMessage.value = null
            }
        }
    }
}

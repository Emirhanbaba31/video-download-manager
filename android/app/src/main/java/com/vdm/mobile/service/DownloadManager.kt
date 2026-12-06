package com.vdm.mobile.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.vdm.mobile.data.DownloadJob
import com.vdm.mobile.data.DownloadRequest
import com.vdm.mobile.data.HistoryStore
import com.vdm.mobile.data.JobStatus
import com.vdm.mobile.data.MediaItem
import com.vdm.mobile.data.MediaType
import com.vdm.mobile.data.SettingsRepository
import com.vdm.mobile.data.SubtitleTrack
import com.vdm.mobile.engine.DownloadEngine
import com.vdm.mobile.engine.FfmpegArgs
import com.vdm.mobile.engine.MediaStoreExporter
import com.vdm.mobile.engine.SubtitleHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

sealed interface DownloadNotificationEvent {
    data class Completed(val title: String, val jobId: String) : DownloadNotificationEvent
    data class Failed(val title: String, val reason: String, val jobId: String) : DownloadNotificationEvent
}

@OptIn(FlowPreview::class)
class DownloadManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val engine: DownloadEngine,
    private val settingsRepository: SettingsRepository,
    private val historyStore: HistoryStore,
    private val exporter: MediaStoreExporter
) {
    private val _jobs = MutableStateFlow<List<DownloadJob>>(emptyList())
    val jobs: StateFlow<List<DownloadJob>> = _jobs.asStateFlow()

    private val _library = MutableStateFlow<List<MediaItem>>(emptyList())
    val library: StateFlow<List<MediaItem>> = _library.asStateFlow()

    private val _events = MutableSharedFlow<DownloadNotificationEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<DownloadNotificationEvent> = _events.asSharedFlow()

    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()
    private val wakeChannel = Channel<Unit>(Channel.CONFLATED)
    @Volatile
    private var pausedByTimeout: Boolean = false

    init {
        // Long-lived sequential queue worker — eliminates wakeup race between break & enqueue
        scope.launch {
            for (signal in wakeChannel) {
                processQueueLoop()
            }
        }

        // Load persisted state without overwriting jobs/items added during cold-start (e.g. ShareActivity)
        scope.launch {
            val savedLibrary = historyStore.loadLibrary()
            _library.update { cur ->
                cur + savedLibrary.filter { s -> cur.none { it.id == s.id } }
            }

            val savedJobs = historyStore.loadJobs().map { job ->
                if (job.status.isActive) {
                    job.copy(
                        status = JobStatus.PAUSED,
                        phaseLabel = "Duraklatıldı — devam etmek için dokun",
                        speedText = "",
                        etaText = ""
                    )
                } else {
                    job
                }
            }
            _jobs.update { cur ->
                cur + savedJobs.filter { s -> cur.none { it.id == s.id } }
            }

            // Single ordered debounced collector for jobs persistence (scrub session cookies before writing to disk)
            scope.launch {
                _jobs
                    .debounce(300L)
                    .collect { snapshot ->
                        val sanitized = snapshot.take(60).map { job ->
                            if (job.request.cookieHeader.isNotEmpty()) {
                                job.copy(request = job.request.copy(cookieHeader = ""))
                            } else {
                                job
                            }
                        }
                        historyStore.saveJobs(sanitized)
                    }
            }

            // Single ordered collector for library persistence
            scope.launch {
                _library
                    .drop(1)
                    .debounce(200L)
                    .collect { snapshot ->
                        historyStore.saveLibrary(snapshot)
                    }
            }
        }
    }

    fun hasActiveOrQueuedJobs(): Boolean = _jobs.value.any { it.status.isActive }

    fun activeJob(): DownloadJob? = _jobs.value.firstOrNull {
        it.status == JobStatus.DOWNLOADING ||
            it.status == JobStatus.MERGING ||
            it.status == JobStatus.EXPORTING ||
            it.status == JobStatus.ANALYZING
    } ?: _jobs.value.firstOrNull { it.status == JobStatus.QUEUED }

    fun enqueue(request: DownloadRequest): DownloadJob {
        val job = DownloadJob(
            id = UUID.randomUUID().toString().take(12),
            request = request,
            status = JobStatus.QUEUED,
            phaseLabel = "Sırada bekliyor"
        )
        _jobs.update { listOf(job) + it }
        resumePausedJobsIfNeeded()
        DownloadForegroundService.start(context)
        wakeChannel.trySend(Unit)
        return job
    }

    fun cancelJob(jobId: String) {
        cancelledIds.add(jobId)
        engine.cancel(jobId)
        updateJob(jobId) {
            it.copy(
                status = JobStatus.CANCELLED,
                phaseLabel = "İptal edildi",
                speedText = "",
                etaText = "",
                progress = 0f
            )
        }
    }

    fun cancelAllActive() {
        val activeIds = _jobs.value.filter { it.status.isActive }.map { it.id }
        activeIds.forEach { cancelJob(it) }
    }

    fun retryJob(jobId: String) {
        cancelledIds.remove(jobId)
        updateJob(jobId) {
            it.copy(
                status = JobStatus.QUEUED,
                progress = 0f,
                phaseLabel = "Sırada bekliyor",
                speedText = "",
                etaText = "",
                errorMessage = null
            )
        }
        pausedByTimeout = false
        DownloadForegroundService.start(context)
        wakeChannel.trySend(Unit)
    }

    fun pauseAllForTimeout() {
        pausedByTimeout = true
        val running = _jobs.value.filter { it.status.isActive }
        running.forEach { job ->
            cancelledIds.add(job.id)
            engine.cancel(job.id)
            updateJob(job.id) {
                it.copy(
                    status = JobStatus.PAUSED,
                    phaseLabel = "Sistem zaman aşımı — uygulamayı açınca devam eder",
                    speedText = "",
                    etaText = ""
                )
            }
        }
    }

    fun resumePausedJobsIfNeeded() {
        if (!pausedByTimeout) return
        val paused = _jobs.value.filter { it.status == JobStatus.PAUSED }
        if (paused.isEmpty()) {
            pausedByTimeout = false
            return
        }
        pausedByTimeout = false
        paused.forEach { job ->
            cancelledIds.remove(job.id)
            updateJob(job.id) {
                it.copy(
                    status = JobStatus.QUEUED,
                    phaseLabel = "Devam ettiriliyor…",
                    errorMessage = null
                )
            }
        }
        DownloadForegroundService.start(context)
        wakeChannel.trySend(Unit)
    }

    fun removeJob(jobId: String) {
        val target = _jobs.value.firstOrNull { it.id == jobId }
        if (target?.status?.isActive == true) {
            cancelJob(jobId)
        }
        _jobs.update { list -> list.filterNot { it.id == jobId } }
    }

    fun clearFinishedJobs() {
        _jobs.update { list -> list.filter { it.status.isActive || it.status == JobStatus.PAUSED } }
    }

    fun attachExternalSubtitle(itemId: String, track: SubtitleTrack) {
        _library.update { list ->
            list.map { item ->
                if (item.id == itemId) {
                    val deduped = item.subtitles.filterNot { it.uri == track.uri } + track
                    item.copy(subtitles = deduped)
                } else {
                    item
                }
            }
        }
    }

    fun clearExternalSubtitles(itemId: String) {
        val item = _library.value.firstOrNull { it.id == itemId } ?: return
        _library.update { list ->
            list.map { if (it.id == itemId) it.copy(subtitles = emptyList()) else it }
        }
        deleteUnreferencedSubtitles(item.subtitles)
    }

    fun deleteLibraryItem(itemId: String) {
        val item = _library.value.firstOrNull { it.id == itemId } ?: return
        _library.update { list -> list.filterNot { it.id == itemId } }
        scope.launch {
            exporter.deleteMedia(item.contentUri)
            deleteUnreferencedSubtitles(item.subtitles)
        }
    }

    fun refreshLibraryExistence() {
        scope.launch {
            val snapshot = _library.value
            val missing = snapshot.filterNot { exporter.exists(it.contentUri) }
            if (missing.isNotEmpty()) {
                val missingIds = missing.map { it.id }.toSet()
                _library.update { current -> current.filterNot { it.id in missingIds } }
                deleteUnreferencedSubtitles(missing.flatMap { it.subtitles })
            }
        }
    }

    private fun deleteUnreferencedSubtitles(candidates: List<SubtitleTrack>) {
        if (candidates.isEmpty()) return
        val stillUsedUris = _library.value
            .flatMap { it.subtitles }
            .map { it.uri }
            .toSet()
        val orphanTracks = candidates.filter { it.uri !in stillUsedUris }
        SubtitleHelper.deleteManagedSubtitles(orphanTracks)
    }

    private suspend fun processQueueLoop() {
        while (true) {
            if (pausedByTimeout) break
            val next = _jobs.value.lastOrNull { it.status == JobStatus.QUEUED } ?: break
            executeJob(next)
        }
    }

    private suspend fun executeJob(job: DownloadJob) {
        if (cancelledIds.contains(job.id) || pausedByTimeout) return
        val settings = settingsRepository.current()

        // Re-check cancellation after suspending on DataStore read
        if (cancelledIds.contains(job.id) || pausedByTimeout) return

        if (settings.wifiOnly && !isOnWifi()) {
            updateJob(job.id) {
                it.copy(
                    status = JobStatus.FAILED,
                    phaseLabel = "Wi-Fi bağlantısı gerekli",
                    errorMessage = "Ayarlarda 'Yalnızca Wi-Fi' etkin. Wi-Fi'ye bağlanıp tekrar deneyin."
                )
            }
            _events.tryEmit(
                DownloadNotificationEvent.Failed(
                    title = job.request.title.ifBlank { job.request.url },
                    reason = "Wi-Fi bağlantısı gerekli",
                    jobId = job.id
                )
            )
            return
        }

        updateJob(job.id) {
            it.copy(
                status = JobStatus.DOWNLOADING,
                progress = -1f,
                phaseLabel = "Hazırlanıyor…",
                errorMessage = null
            )
        }

        try {
            val result = engine.download(
                job = job,
                settings = settings,
                isCancelled = { cancelledIds.contains(job.id) || pausedByTimeout }
            ) { event ->
                if (!cancelledIds.contains(job.id) && !pausedByTimeout) {
                    updateJob(job.id) { current ->
                        current.copy(
                            status = event.status,
                            progress = event.progress,
                            phaseLabel = event.phaseLabel,
                            speedText = event.speedText,
                            etaText = event.etaText,
                            downloadedBytes = event.downloadedBytes,
                            totalBytes = event.totalBytes
                        )
                    }
                }
            }

            val primary = result.exportedFiles.first()
            val now = System.currentTimeMillis()
            val companionAudios = result.exportedFiles.count { it.mediaType == MediaType.AUDIO }
            val hasVideo = result.exportedFiles.any { it.mediaType == MediaType.VIDEO }

            val newItems = result.exportedFiles.map { itemResult ->
                val exported = itemResult.media
                val isVideoItem = itemResult.mediaType == MediaType.VIDEO
                MediaItem(
                    id = UUID.randomUUID().toString().take(12),
                    title = exported.displayName.substringBeforeLast('.'),
                    uploader = job.request.uploader,
                    sourceUrl = job.request.url,
                    thumbnailUrl = job.request.thumbnailUrl,
                    mediaType = itemResult.mediaType,
                    extension = exported.extension,
                    contentUri = exported.contentUri,
                    relativePath = exported.relativePath,
                    fileSizeBytes = exported.fileSizeBytes,
                    durationSec = job.request.durationSec,
                    addedAtMs = now,
                    subtitles = if (isVideoItem) result.subtitles else emptyList(),
                    companionAudioCount = if (isVideoItem && hasVideo) companionAudios else 0
                )
            }

            _library.update { current -> newItems + current }

            updateJob(job.id) { current ->
                val extras = buildList {
                    if (result.exportedFiles.size > 1) add("${result.exportedFiles.size} dosya")
                    if (result.subtitles.isNotEmpty()) add("${result.subtitles.size} altyazı")
                }
                current.copy(
                    request = current.request.copy(title = result.resolvedTitle),
                    status = JobStatus.COMPLETED,
                    progress = 1f,
                    phaseLabel = if (extras.isNotEmpty()) {
                        "Tamamlandı (${extras.joinToString(" + ")})"
                    } else {
                        "Tamamlandı"
                    },
                    speedText = "",
                    etaText = "",
                    outputUri = primary.media.contentUri,
                    outputFileName = primary.media.displayName,
                    fileSizeBytes = primary.media.fileSizeBytes,
                    completedAtMs = now
                )
            }
            _events.tryEmit(DownloadNotificationEvent.Completed(result.resolvedTitle, job.id))
        } catch (e: Throwable) {
            if (pausedByTimeout) {
                updateJob(job.id) {
                    it.copy(
                        status = JobStatus.PAUSED,
                        phaseLabel = "Duraklatıldı",
                        speedText = "",
                        etaText = ""
                    )
                }
                return
            }
            if (cancelledIds.remove(job.id)) {
                updateJob(job.id) {
                    it.copy(
                        status = JobStatus.CANCELLED,
                        phaseLabel = "İptal edildi",
                        speedText = "",
                        etaText = ""
                    )
                }
                return
            }
            val friendly = simplifyError(e)
            Log.e(TAG, "Job ${job.id} failed: $friendly\nRAW:\n${e.message}", e)
            updateJob(job.id) {
                it.copy(
                    status = JobStatus.FAILED,
                    phaseLabel = "Başarısız",
                    speedText = "",
                    etaText = "",
                    errorMessage = friendly
                )
            }
            _events.tryEmit(
                DownloadNotificationEvent.Failed(
                    title = job.request.title.ifBlank { "İndirme" },
                    reason = friendly,
                    jobId = job.id
                )
            )
        }
    }

    private fun isOnWifi(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun simplifyError(e: Throwable): String {
        val raw = e.localizedMessage ?: e.message ?: "Bilinmeyen hata"
        val tail = FfmpegArgs.diagnosticTail(raw, maxChars = 220)
        return when {
            raw.contains("HTTP Error 403", ignoreCase = true) ||
                raw.contains("HTTP Error 410", ignoreCase = true) ->
                "Bağlantı süresi doldu veya erişim reddedildi (403). Tarayıcıda videoyu yeniden oynatıp tekrar deneyin ya da güncellemeleri kontrol edin."
            raw.contains("DRM", ignoreCase = true) ->
                "Bu yayın DRM ile şifrelenmiş olduğu için indirilemez."
            raw.contains("Sign in", ignoreCase = true) || raw.contains("Private video", ignoreCase = true) ->
                "Bu içerik oturum açma veya özel erişim gerektiriyor. Tarayıcı sekmesinden giriş yapıp deneyin."
            raw.contains("Unable to resolve host", ignoreCase = true) ||
                raw.contains("Temporary failure in name resolution", ignoreCase = true) ->
                "İnternet bağlantısı veya DNS çözümlenemedi."
            raw.contains("Unsupported URL", ignoreCase = true) ->
                "Desteklenmeyen bağlantı biçimi. Tarayıcı sekmesinde açıp videoyu oynatarak deneyin."
            raw.contains("exited with code 183", ignoreCase = true) ||
                raw.contains("Invalid data found", ignoreCase = true) ||
                raw.contains("allowed_extensions", ignoreCase = true) -> {
                val base = "Akış verisi bozuk veya gizlenmiş segmentler içeriyor; tüm yedek motorlar denendi."
                if (tail.isNotBlank()) "$base ($tail)" else base
            }
            else -> tail.ifBlank { raw.take(200) }
        }
    }

    private fun updateJob(jobId: String, transform: (DownloadJob) -> DownloadJob) {
        _jobs.update { list ->
            list.map { if (it.id == jobId) transform(it) else it }
        }
    }

    companion object {
        private const val TAG = "DownloadManager"
    }
}

package com.vdm.mobile

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vdm.mobile.data.DetectedMedia
import com.vdm.mobile.data.MediaItem
import com.vdm.mobile.data.MediaType
import com.vdm.mobile.data.SurfaceMood
import com.vdm.mobile.data.VdmTab
import com.vdm.mobile.ui.components.AetherWhisperHeader
import com.vdm.mobile.ui.components.FloatingSpatialDock
import com.vdm.mobile.ui.player.PrismPlayerScreen
import com.vdm.mobile.ui.screens.BrowserScreen
import com.vdm.mobile.ui.screens.DownloadScreen
import com.vdm.mobile.ui.screens.LibraryScreen
import com.vdm.mobile.ui.screens.QueueScreen
import com.vdm.mobile.ui.screens.SettingsScreen
import com.vdm.mobile.ui.theme.LiquidGlassBackground
import com.vdm.mobile.ui.theme.LocalAetherColors
import com.vdm.mobile.ui.theme.VdmAetherTheme
import com.vdm.mobile.viewmodel.VdmViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: VdmViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val engineState by viewModel.engineInitState.collectAsStateWithLifecycle()
            val jobs by viewModel.jobs.collectAsStateWithLifecycle()
            val library by viewModel.library.collectAsStateWithLifecycle()
            val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
            val urlInput by viewModel.urlInput.collectAsStateWithLifecycle()
            val clipboardUrl by viewModel.clipboardUrl.collectAsStateWithLifecycle()
            val previewState by viewModel.previewState.collectAsStateWithLifecycle()
            val mediaType by viewModel.mediaType.collectAsStateWithLifecycle()
            val videoQuality by viewModel.videoQuality.collectAsStateWithLifecycle()
            val videoContainer by viewModel.videoContainer.collectAsStateWithLifecycle()
            val audioFormat by viewModel.audioFormat.collectAsStateWithLifecycle()
            val embedSubtitles by viewModel.embedSubtitles.collectAsStateWithLifecycle()
            val embedMetadata by viewModel.embedMetadata.collectAsStateWithLifecycle()
            val useAria2c by viewModel.useAria2c.collectAsStateWithLifecycle()
            val downloadPlaylist by viewModel.downloadPlaylist.collectAsStateWithLifecycle()
            val libraryFilter by viewModel.libraryFilter.collectAsStateWithLifecycle()
            val activePlayerItem by viewModel.activePlayerItem.collectAsStateWithLifecycle()
            val updateCenterState by viewModel.updateCenterState.collectAsStateWithLifecycle()
            val availableAppVersion by viewModel.availableAppVersion.collectAsStateWithLifecycle()
            val bundledEngineVersions by viewModel.bundledEngineVersions.collectAsStateWithLifecycle()
            val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
            val browserCurrentUrl by viewModel.browserCurrentUrl.collectAsStateWithLifecycle()
            val browserPendingUrl by viewModel.browserPendingUrl.collectAsStateWithLifecycle()
            val detectedBrowserMedia by viewModel.detectedBrowserMedia.collectAsStateWithLifecycle()

            // Dynamically adapt system bar contrast to Obsidyen / Porselen / Derin Gece
            LaunchedEffect(settings.surfaceMood) {
                val isLight = settings.surfaceMood == SurfaceMood.PORCELAIN
                enableEdgeToEdge(
                    statusBarStyle = if (isLight) {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isLight) {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    }
                )
            }

            // Ask POST_NOTIFICATIONS on first download tap (Android 13+); proceed even if denied
            val notifPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) {
                viewModel.executePendingDownloadOrStart()
            }

            // Ask legacy storage write permission only on API 26–28
            val legacyStorageLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) {
                    viewModel.executePendingDownloadOrStart()
                } else {
                    viewModel.clearPendingBrowserDownload()
                    viewModel.showToast("Dosya kaydetmek için depolama izni gerekiyor")
                }
            }

            val triggerDownloadWithPermissions: () -> Unit = {
                when {
                    Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.WRITE_EXTERNAL_STORAGE
                        ) != PackageManager.PERMISSION_GRANTED -> {
                        legacyStorageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    }
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED -> {
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    else -> {
                        viewModel.executePendingDownloadOrStart()
                    }
                }
            }

            VdmAetherTheme(
                surfaceMood = settings.surfaceMood,
                accentTheme = settings.accentTheme
            ) {
                val c = LocalAetherColors.current
                val activeCount = jobs.count { it.status.isActive }

                Box(modifier = Modifier.fillMaxSize()) {
                    LiquidGlassBackground()

                    Column(modifier = Modifier.fillMaxSize()) {
                        AetherWhisperHeader(
                            engineState = engineState,
                            activeCount = activeCount
                        )

                        Box(modifier = Modifier.weight(1f)) {
                            Crossfade(targetState = selectedTab, label = "vdm_tabs") { tab ->
                                when (tab) {
                                    VdmTab.DOWNLOAD -> DownloadScreen(
                                        urlInput = urlInput,
                                        clipboardUrl = clipboardUrl,
                                        previewState = previewState,
                                        mediaType = mediaType,
                                        videoQuality = videoQuality,
                                        videoContainer = videoContainer,
                                        audioFormat = audioFormat,
                                        embedSubtitles = embedSubtitles,
                                        embedMetadata = embedMetadata,
                                        useAria2c = useAria2c,
                                        downloadPlaylist = downloadPlaylist,
                                        onUrlChange = viewModel::setUrlInput,
                                        onPasteClick = { viewModel.pasteFromClipboard(this@MainActivity) },
                                        onApplyClipboard = viewModel::applyClipboardUrl,
                                        onAnalyzeClick = { viewModel.analyzeUrl() },
                                        onMediaTypeChange = viewModel::setMediaType,
                                        onVideoQualityChange = viewModel::setVideoQuality,
                                        onVideoContainerChange = viewModel::setVideoContainer,
                                        onAudioFormatChange = viewModel::setAudioFormat,
                                        onEmbedSubtitlesChange = viewModel::setEmbedSubtitles,
                                        onEmbedMetadataChange = viewModel::setEmbedMetadata,
                                        onUseAria2cChange = viewModel::setUseAria2c,
                                        onDownloadPlaylistChange = viewModel::setDownloadPlaylist,
                                        onStartDownload = {
                                            viewModel.clearPendingBrowserDownload()
                                            triggerDownloadWithPermissions()
                                        },
                                        onOpenInBrowser = { viewModel.openInBrowser() }
                                    )
                                    VdmTab.BROWSER -> BrowserScreen(
                                        initialUrl = browserCurrentUrl,
                                        pendingUrl = browserPendingUrl,
                                        detectedMedia = detectedBrowserMedia,
                                        onUrlChanged = viewModel::setBrowserCurrentUrl,
                                        onConsumePendingUrl = viewModel::consumeBrowserPendingUrl,
                                        onMediaDetected = viewModel::onBrowserMediaDetected,
                                        onClearDetectedMedia = viewModel::clearDetectedBrowserMedia,
                                        onDownloadDetected = { media, type ->
                                            viewModel.setPendingBrowserDownload(media, type)
                                            triggerDownloadWithPermissions()
                                        },
                                        onDownloadCurrentPage = { pageUrl, pageTitle, ua, cookie, type ->
                                            val host = runCatching { java.net.URI(pageUrl).host.orEmpty() }.getOrDefault("")
                                            viewModel.setPendingBrowserDownload(
                                                DetectedMedia(
                                                    url = pageUrl,
                                                    kind = "Sayfa",
                                                    pageTitle = pageTitle,
                                                    host = host,
                                                    displayName = pageUrl,
                                                    referer = pageUrl,
                                                    userAgent = ua,
                                                    cookieHeader = cookie
                                                ),
                                                type
                                            )
                                            triggerDownloadWithPermissions()
                                        }
                                    )
                                    VdmTab.QUEUE -> QueueScreen(
                                        jobs = jobs,
                                        onCancelJob = viewModel::cancelJob,
                                        onRetryJob = viewModel::retryJob,
                                        onRemoveJob = viewModel::removeJob,
                                        onOpenCompleted = viewModel::openCompletedJobInPlayer,
                                        onClearFinished = viewModel::clearFinishedJobs
                                    )
                                    VdmTab.LIBRARY -> LibraryScreen(
                                        items = library,
                                        filter = libraryFilter,
                                        onFilterChange = viewModel::setLibraryFilter,
                                        onPlayItem = viewModel::openPlayer,
                                        onShareItem = { shareMediaItem(it) },
                                        onDeleteItem = { viewModel.deleteLibraryItem(it.id) }
                                    )
                                    VdmTab.SETTINGS -> SettingsScreen(
                                        settings = settings,
                                        hasActiveDownloads = activeCount > 0,
                                        updateState = updateCenterState,
                                        availableAppVersion = availableAppVersion,
                                        bundledVersions = bundledEngineVersions,
                                        onSurfaceMoodChange = viewModel::setSurfaceMood,
                                        onAccentThemeChange = viewModel::setAccentTheme,
                                        onDefaultQualityChange = viewModel::setDefaultVideoQuality,
                                        onDefaultContainerChange = viewModel::setDefaultVideoContainer,
                                        onDefaultAudioFormatChange = viewModel::setDefaultAudioFormat,
                                        onDefaultEmbedSubtitlesChange = viewModel::setDefaultEmbedSubtitles,
                                        onDefaultEmbedMetadataChange = viewModel::setDefaultEmbedMetadata,
                                        onDefaultUseAria2cChange = viewModel::setDefaultUseAria2c,
                                        onWifiOnlyChange = viewModel::setWifiOnly,
                                        onSpeedLimitChange = viewModel::setSpeedLimitKbps,
                                        onOneTapUpdateClick = viewModel::oneTapUpdateAll
                                    )
                                }
                            }
                        }
                    }

                    // VisionOS-style floating capsule dock
                    FloatingSpatialDock(
                        selectedTab = selectedTab,
                        activeQueueCount = activeCount,
                        detectedMediaCount = detectedBrowserMedia.size,
                        hasAppUpdate = availableAppVersion != null,
                        onSelect = viewModel::selectTab,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )

                    // Subtle glass toast pill
                    AnimatedVisibility(
                        visible = toastMessage != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 92.dp, start = 24.dp, end = 24.dp)
                    ) {
                        toastMessage?.let { msg ->
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(c.glassStrong)
                                    .border(1.dp, c.glassBorder, CircleShape)
                                    .padding(horizontal = 18.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.textPrimary
                                )
                            }
                        }
                    }

                    // Full-screen Prism Deck Media3 Player overlay
                    activePlayerItem?.let { item ->
                        PrismPlayerScreen(
                            item = item,
                            onClose = viewModel::closePlayer,
                            onShare = { shareMediaItem(it) },
                            onDelete = { viewModel.deleteLibraryItem(it.id) },
                            onAttachSubtitle = viewModel::attachSubtitleToMedia,
                            onClearSubtitles = viewModel::clearExternalSubtitles
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as VdmApplication
        app.downloadManager.resumePausedJobsIfNeeded()
        app.downloadManager.refreshLibraryExistence()
        app.updateCoordinator.resumePendingInstallIfPermitted()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            viewModel.checkClipboard(this)
        }
    }

    private fun shareMediaItem(item: MediaItem) {
        val app = application as VdmApplication
        val mime = app.mediaStoreExporter.mimeTypeFor(item.extension, item.mediaType)
        val uri = Uri.parse(item.contentUri)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, item.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            startActivity(Intent.createChooser(intent, "Medyayı Paylaş"))
        }.onFailure {
            viewModel.showToast("Dosya paylaşılamadı")
        }
    }
}

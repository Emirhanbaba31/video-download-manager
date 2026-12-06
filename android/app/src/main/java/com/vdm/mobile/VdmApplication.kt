package com.vdm.mobile

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import com.vdm.mobile.data.HistoryStore
import com.vdm.mobile.data.SettingsRepository
import com.vdm.mobile.engine.AppUpdater
import com.vdm.mobile.engine.DownloadEngine
import com.vdm.mobile.engine.FfmpegRunner
import com.vdm.mobile.engine.MediaStoreExporter
import com.vdm.mobile.service.DownloadManager
import com.vdm.mobile.service.UpdateCoordinator
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface EngineInitState {
    data object Initializing : EngineInitState
    data class Ready(val ytDlpVersion: String?) : EngineInitState
    data class Failed(val message: String) : EngineInitState
}

class VdmApplication : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _engineInitState = MutableStateFlow<EngineInitState>(EngineInitState.Initializing)
    val engineInitState: StateFlow<EngineInitState> = _engineInitState.asStateFlow()

    val engineReadyDeferred = CompletableDeferred<Result<Unit>>()

    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var historyStore: HistoryStore
        private set
    lateinit var mediaStoreExporter: MediaStoreExporter
        private set
    lateinit var ffmpegRunner: FfmpegRunner
        private set
    lateinit var appUpdater: AppUpdater
        private set
    lateinit var downloadEngine: DownloadEngine
        private set
    lateinit var downloadManager: DownloadManager
        private set
    lateinit var updateCoordinator: UpdateCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this

        createNotificationChannels()

        settingsRepository = SettingsRepository(this)
        historyStore = HistoryStore(this)
        mediaStoreExporter = MediaStoreExporter(this)
        ffmpegRunner = FfmpegRunner(this)
        appUpdater = AppUpdater(this)
        downloadEngine = DownloadEngine(this, mediaStoreExporter, engineReadyDeferred, ffmpegRunner)
        downloadManager = DownloadManager(
            context = this,
            scope = appScope,
            engine = downloadEngine,
            settingsRepository = settingsRepository,
            historyStore = historyStore,
            exporter = mediaStoreExporter
        )
        updateCoordinator = UpdateCoordinator(
            context = this,
            scope = appScope,
            settingsRepository = settingsRepository,
            downloadEngine = downloadEngine,
            downloadManager = downloadManager,
            ffmpegRunner = ffmpegRunner,
            appUpdater = appUpdater,
            onYtDlpRefreshed = { refreshYtDlpVersion() }
        )

        initEmbeddedEnginesAsync()
    }

    private fun initEmbeddedEnginesAsync() {
        appScope.launch(Dispatchers.IO) {
            try {
                YoutubeDL.getInstance().init(this@VdmApplication)
                try {
                    FFmpeg.getInstance().init(this@VdmApplication)
                } catch (e: Throwable) {
                    Log.w(TAG, "FFmpeg init warning: ${e.message}", e)
                }
                try {
                    Aria2c.getInstance().init(this@VdmApplication)
                } catch (e: Throwable) {
                    Log.w(TAG, "Aria2c init warning: ${e.message}", e)
                }

                val version = runCatching {
                    YoutubeDL.getInstance().version(this@VdmApplication)
                }.getOrNull()

                if (!version.isNullOrBlank()) {
                    settingsRepository.setYtDlpVersion(version)
                }
                _engineInitState.value = EngineInitState.Ready(version)
                engineReadyDeferred.complete(Result.success(Unit))
                updateCoordinator.onEnginesInitialized()
                Log.i(TAG, "VDM embedded engine ready (yt-dlp: $version)")
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to initialize youtubedl-android", e)
                _engineInitState.value = EngineInitState.Failed(
                    e.localizedMessage ?: "İndirme motoru başlatılamadı"
                )
                engineReadyDeferred.complete(Result.failure(e))
            }
        }
    }

    fun refreshYtDlpVersion() {
        appScope.launch(Dispatchers.IO) {
            val version = runCatching {
                YoutubeDL.getInstance().version(this@VdmApplication)
            }.getOrNull()
            if (!version.isNullOrBlank()) {
                settingsRepository.setYtDlpVersion(version)
                _engineInitState.value = EngineInitState.Ready(version)
            }
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return

            val progressChannel = NotificationChannel(
                CHANNEL_DOWNLOADS,
                getString(R.string.notification_channel_downloads),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_downloads_desc)
                setShowBadge(false)
            }

            val completeChannel = NotificationChannel(
                CHANNEL_COMPLETE,
                getString(R.string.notification_channel_complete),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = getString(R.string.notification_channel_complete_desc)
            }

            nm.createNotificationChannels(listOf(progressChannel, completeChannel))
        }
    }

    companion object {
        private const val TAG = "VdmApplication"
        const val CHANNEL_DOWNLOADS = "vdm_downloads_progress"
        const val CHANNEL_COMPLETE = "vdm_downloads_complete"

        @Volatile
        lateinit var instance: VdmApplication
            private set
    }
}

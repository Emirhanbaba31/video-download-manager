package com.vdm.mobile.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.vdm.mobile.BuildConfig
import com.vdm.mobile.data.SettingsRepository
import com.vdm.mobile.engine.AppUpdateCheckResult
import com.vdm.mobile.engine.AppUpdater
import com.vdm.mobile.engine.DownloadEngine
import com.vdm.mobile.engine.FfmpegRunner
import com.vdm.mobile.engine.MobileReleaseInfo
import com.vdm.mobile.engine.YtDlpUpdateOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

data class BundledEngineVersions(
    val ffmpegVersion: String = "",
    val aria2Version: String = ""
)

sealed interface UpdateCenterUiState {
    data object Idle : UpdateCenterUiState
    data object UpdatingCore : UpdateCenterUiState
    data object CheckingApp : UpdateCenterUiState
    data class DownloadingApk(
        val versionName: String,
        val fraction: Float,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateCenterUiState

    data class VerifyingApk(val versionName: String) : UpdateCenterUiState
    data class NeedsInstallPermission(val apkFile: File, val versionName: String) : UpdateCenterUiState
    data class ReadyToInstall(val apkFile: File, val versionName: String) : UpdateCenterUiState
    data class Message(val text: String, val isError: Boolean = false) : UpdateCenterUiState

    val isBusy: Boolean
        get() = this is UpdatingCore || this is CheckingApp || this is DownloadingApk || this is VerifyingApk
}

/**
 * App-scoped coordinator for the unified one-tap Update Center:
 * updates yt-dlp Nightly core, checks/downloads/verifies VDM Mobile APK from GitHub Releases,
 * survives tab switches & Activity recreation, and resumes installation after unknown-sources permission.
 */
class UpdateCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val downloadEngine: DownloadEngine,
    private val downloadManager: DownloadManager,
    private val ffmpegRunner: FfmpegRunner,
    private val appUpdater: AppUpdater,
    private val onYtDlpRefreshed: () -> Unit
) {
    private val _uiState = MutableStateFlow<UpdateCenterUiState>(UpdateCenterUiState.Idle)
    val uiState: StateFlow<UpdateCenterUiState> = _uiState.asStateFlow()

    private val _availableRelease = MutableStateFlow<MobileReleaseInfo?>(null)
    val availableRelease: StateFlow<MobileReleaseInfo?> = _availableRelease.asStateFlow()

    private val _availableVersionBadge = MutableStateFlow<String?>(null)
    val availableVersionBadge: StateFlow<String?> = _availableVersionBadge.asStateFlow()

    private val _bundledVersions = MutableStateFlow(BundledEngineVersions())
    val bundledVersions: StateFlow<BundledEngineVersions> = _bundledVersions.asStateFlow()

    private val running = AtomicBoolean(false)

    fun onEnginesInitialized() {
        scope.launch(Dispatchers.IO) {
            appUpdater.cleanupStaleApks()
            val ffVer = ffmpegRunner.ffmpegVersion().orEmpty()
            val ariaVer = ffmpegRunner.aria2Version().orEmpty()
            _bundledVersions.value = BundledEngineVersions(
                ffmpegVersion = ffVer,
                aria2Version = ariaVer
            )
            checkSilentlyIfDue()
        }
    }

    private suspend fun checkSilentlyIfDue() {
        val settings = settingsRepository.current()
        val localSemver = AppUpdater.parseSemver(BuildConfig.VERSION_NAME)

        // Immediately reflect previously cached newer tag if still newer than installed version
        if (settings.latestMobileTag.isNotBlank() && localSemver != null) {
            val cachedVer = AppUpdater.parseSemver(settings.latestMobileTag)
            if (cachedVer != null && AppUpdater.isNewer(cachedVer, localSemver)) {
                _availableVersionBadge.value = AppUpdater.cleanVersionName(settings.latestMobileTag)
            } else {
                settingsRepository.setUpdateCheckMeta(settings.lastUpdateCheckMs, "")
                _availableVersionBadge.value = null
            }
        }

        val now = System.currentTimeMillis()
        if (now - settings.lastUpdateCheckMs < CHECK_INTERVAL_MS) return

        when (val result = appUpdater.checkForUpdate()) {
            is AppUpdateCheckResult.UpdateAvailable -> {
                _availableRelease.value = result.release
                _availableVersionBadge.value = result.release.versionName
                settingsRepository.setUpdateCheckMeta(now, result.release.tagName)
            }
            is AppUpdateCheckResult.UpToDate -> {
                _availableRelease.value = null
                _availableVersionBadge.value = null
                settingsRepository.setUpdateCheckMeta(now, "")
            }
            is AppUpdateCheckResult.Error -> {
                // Silent failure on background check
                Log.d(TAG, "Silent update check skipped: ${result.message}")
            }
        }
    }

    fun oneTapUpdateAll() {
        val current = _uiState.value
        if (current is UpdateCenterUiState.NeedsInstallPermission && current.apkFile.exists()) {
            launchPendingInstallOrPermission()
            return
        }
        if (current is UpdateCenterUiState.ReadyToInstall && current.apkFile.exists()) {
            launchPendingInstallOrPermission()
            return
        }
        if (downloadManager.hasActiveOrQueuedJobs()) {
            _uiState.value = UpdateCenterUiState.Message(
                text = "Aktif indirmeler bitmeden güncelleme başlatılamaz.",
                isError = true
            )
            return
        }
        if (!running.compareAndSet(false, true)) return

        scope.launch(Dispatchers.IO) {
            try {
                // Step 1: Update yt-dlp Nightly core first (never kills the process)
                _uiState.value = UpdateCenterUiState.UpdatingCore
                val (coreOutcome, coreDetail) = downloadEngine.updateYtDlp()
                onYtDlpRefreshed()

                val coreSummary = when (coreOutcome) {
                    YtDlpUpdateOutcome.UPDATED -> {
                        val v = coreDetail?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                        "yt-dlp güncellendi$v"
                    }
                    YtDlpUpdateOutcome.ALREADY_UP_TO_DATE -> "yt-dlp güncel"
                    YtDlpUpdateOutcome.FAILED -> "yt-dlp güncellenemedi"
                }

                // Step 2: Check GitHub vdm-releases for a newer mobile-v* APK
                _uiState.value = UpdateCenterUiState.CheckingApp
                val now = System.currentTimeMillis()
                when (val check = appUpdater.checkForUpdate()) {
                    is AppUpdateCheckResult.UpToDate -> {
                        _availableRelease.value = null
                        _availableVersionBadge.value = null
                        settingsRepository.setUpdateCheckMeta(now, "")
                        val msg = if (coreOutcome == YtDlpUpdateOutcome.FAILED) {
                            "VDM Mobile v${check.currentVersion} güncel, ancak yt-dlp güncellenemedi (${coreDetail ?: "ağ hatası"})."
                        } else {
                            "Her şey güncel · VDM v${check.currentVersion} · $coreSummary"
                        }
                        _uiState.value = UpdateCenterUiState.Message(
                            text = msg,
                            isError = coreOutcome == YtDlpUpdateOutcome.FAILED
                        )
                    }

                    is AppUpdateCheckResult.Error -> {
                        val msg = if (coreOutcome == YtDlpUpdateOutcome.UPDATED) {
                            "$coreSummary. Uygulama kontrolü başarısız: ${check.message}"
                        } else {
                            "Güncelleme kontrolü başarısız: ${check.message}"
                        }
                        _uiState.value = UpdateCenterUiState.Message(text = msg, isError = true)
                    }

                    is AppUpdateCheckResult.UpdateAvailable -> {
                        val release = check.release
                        _availableRelease.value = release
                        _availableVersionBadge.value = release.versionName
                        settingsRepository.setUpdateCheckMeta(now, release.tagName)

                        val settings = settingsRepository.current()
                        if (settings.wifiOnly && !isOnWifi()) {
                            _uiState.value = UpdateCenterUiState.Message(
                                text = "$coreSummary. Yeni VDM v${release.versionName} bulundu — 'Yalnızca Wi-Fi' açık olduğu için Wi-Fi'ye bağlanınca indirin.",
                                isError = false
                            )
                            return@launch
                        }

                        // Step 3: Download APK with progress + mandatory SHA-256 & signature verification
                        val apkFile = appUpdater.downloadAndVerifyApk(
                            release = release,
                            onProgress = { prog ->
                                _uiState.value = UpdateCenterUiState.DownloadingApk(
                                    versionName = release.versionName,
                                    fraction = prog.fraction,
                                    downloadedBytes = prog.downloadedBytes,
                                    totalBytes = prog.totalBytes
                                )
                            },
                            onVerifying = {
                                _uiState.value = UpdateCenterUiState.VerifyingApk(release.versionName)
                            }
                        )

                        // Step 4: Install last (Android kills the process during self-upgrade)
                        if (!appUpdater.canRequestPackageInstalls()) {
                            _uiState.value = UpdateCenterUiState.NeedsInstallPermission(apkFile, release.versionName)
                            runCatching {
                                context.startActivity(appUpdater.buildUnknownSourcesPermissionIntent())
                            }.onFailure { e ->
                                Log.w(TAG, "Could not open unknown sources settings: ${e.message}")
                            }
                        } else {
                            _uiState.value = UpdateCenterUiState.ReadyToInstall(apkFile, release.versionName)
                            launchInstaller(apkFile)
                        }
                    }
                }
            } catch (e: Throwable) {
                Log.e(TAG, "One-tap update failed: ${e.message}", e)
                _uiState.value = UpdateCenterUiState.Message(
                    text = e.localizedMessage ?: "Güncelleme başarısız oldu",
                    isError = true
                )
            } finally {
                running.set(false)
            }
        }
    }

    /**
     * Called from MainActivity.onResume() so if the user just granted "Install unknown apps",
     * the verified APK installer launches automatically without extra taps.
     */
    fun resumePendingInstallIfPermitted() {
        val state = _uiState.value as? UpdateCenterUiState.NeedsInstallPermission ?: return
        if (!state.apkFile.exists()) {
            _uiState.value = UpdateCenterUiState.Idle
            return
        }
        if (appUpdater.canRequestPackageInstalls()) {
            _uiState.value = UpdateCenterUiState.ReadyToInstall(state.apkFile, state.versionName)
            launchInstaller(state.apkFile)
        }
    }

    fun launchPendingInstallOrPermission() {
        when (val state = _uiState.value) {
            is UpdateCenterUiState.NeedsInstallPermission -> {
                if (!state.apkFile.exists()) {
                    _uiState.value = UpdateCenterUiState.Idle
                    return
                }
                if (appUpdater.canRequestPackageInstalls()) {
                    _uiState.value = UpdateCenterUiState.ReadyToInstall(state.apkFile, state.versionName)
                    launchInstaller(state.apkFile)
                } else {
                    runCatching {
                        context.startActivity(appUpdater.buildUnknownSourcesPermissionIntent())
                    }.onFailure { e ->
                        _uiState.value = UpdateCenterUiState.Message(
                            text = "Bilinmeyen kaynaklar ayarı açılamadı: ${e.localizedMessage}",
                            isError = true
                        )
                    }
                }
            }
            is UpdateCenterUiState.ReadyToInstall -> {
                if (!state.apkFile.exists()) {
                    _uiState.value = UpdateCenterUiState.Idle
                    return
                }
                launchInstaller(state.apkFile)
            }
            else -> Unit
        }
    }

    private fun launchInstaller(apkFile: File) {
        runCatching {
            context.startActivity(appUpdater.buildInstallIntent(apkFile))
        }.onFailure { e ->
            Log.e(TAG, "Failed to launch APK installer: ${e.message}", e)
            _uiState.value = UpdateCenterUiState.Message(
                text = "Kurulum ekranı açılamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}",
                isError = true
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

    companion object {
        private const val TAG = "UpdateCoordinator"
        private const val CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L // 12 hours
    }
}

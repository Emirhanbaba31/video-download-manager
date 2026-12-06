package com.vdm.mobile.engine

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.vdm.mobile.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class ReleaseAssetInfo(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long
)

data class MobileReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val apkAsset: ReleaseAssetInfo,
    val sha256Asset: ReleaseAssetInfo?
)

sealed interface AppUpdateCheckResult {
    data class UpdateAvailable(val release: MobileReleaseInfo) : AppUpdateCheckResult
    data class UpToDate(val currentVersion: String) : AppUpdateCheckResult
    data class Error(val message: String) : AppUpdateCheckResult
}

data class ApkDownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else -1f
}

/**
 * Self-updater for VDM Mobile APK from GitHub Releases (`Emirhanbaba31/vdm-releases`, `mobile-v*` tags).
 * Uses OkHttp + kotlinx.serialization JSON DOM (no reflection / no extra R8 keep rules).
 * Enforces mandatory SHA-256 verification against `VDM-Mobile-X.Y.Z-SHA256SUMS.txt` and signing certificate match.
 */
class AppUpdater(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private fun updatesDir(): File = File(context.cacheDir, "updates").apply { mkdirs() }

    /**
     * Deletes previously downloaded APKs once the installed version is >= the cached APK's version.
     */
    fun cleanupStaleApks() {
        runCatching {
            val dir = File(context.cacheDir, "updates")
            if (!dir.exists()) return
            val currentSemver = parseSemver(BuildConfig.VERSION_NAME) ?: return
            dir.listFiles()?.forEach { file ->
                if (file.name.endsWith(".part")) {
                    file.delete()
                } else if (file.name.endsWith(".apk")) {
                    val fileSemver = Regex("""VDM-Mobile-(\d+\.\d+\.\d+)""")
                        .find(file.name)
                        ?.groupValues
                        ?.getOrNull(1)
                        ?.let { parseSemver(it) }
                    if (fileSemver == null || !isNewer(fileSemver, currentSemver)) {
                        file.delete()
                    }
                }
            }
        }
    }

    suspend fun checkForUpdate(): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(RELEASES_API_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "VDM-Mobile/${BuildConfig.VERSION_NAME}")
            .build()

        runCatching {
            client.newCall(request).execute().use { response ->
                if (response.code == 403 || response.code == 429) {
                    return@withContext AppUpdateCheckResult.Error(
                        "GitHub hız sınırına ulaşıldı, birkaç dakika sonra tekrar deneyin."
                    )
                }
                if (!response.isSuccessful) {
                    return@withContext AppUpdateCheckResult.Error("Güncelleme kontrolü başarısız (HTTP ${response.code})")
                }
                val body = response.body?.string().orEmpty()
                val latest = pickLatestMobileRelease(body, Build.SUPPORTED_ABIS.toList())
                    ?: return@withContext AppUpdateCheckResult.UpToDate(cleanVersionName(BuildConfig.VERSION_NAME))

                val localVer = parseSemver(BuildConfig.VERSION_NAME)
                val remoteVer = parseSemver(latest.versionName)
                if (localVer != null && remoteVer != null && isNewer(remoteVer, localVer)) {
                    AppUpdateCheckResult.UpdateAvailable(latest)
                } else {
                    AppUpdateCheckResult.UpToDate(cleanVersionName(BuildConfig.VERSION_NAME))
                }
            }
        }.getOrElse { e ->
            Log.w(TAG, "Update check failed: ${e.message}")
            AppUpdateCheckResult.Error(e.localizedMessage ?: "Ağ hatası")
        }
    }

    /**
     * Downloads the release APK with progress, computes streaming SHA-256, verifies against the
     * release's mandatory SHA256SUMS.txt, and validates package name, versionCode, and signing cert.
     */
    suspend fun downloadAndVerifyApk(
        release: MobileReleaseInfo,
        onProgress: (ApkDownloadProgress) -> Unit,
        onVerifying: () -> Unit
    ): File = withContext(Dispatchers.IO) {
        val shaAsset = release.sha256Asset
            ?: throw IOException("Sürümde SHA-256 doğrulama dosyası bulunamadı, güvenlik nedeniyle durduruldu.")

        val dir = updatesDir()
        // Clean previous partial files
        dir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }

        val finalApk = File(dir, release.apkAsset.name)
        val partApk = File(dir, "${release.apkAsset.name}.part")

        // 1. Fetch mandatory SHA256SUMS.txt first so we fail fast if missing/unparseable
        val sumsText = fetchText(shaAsset.downloadUrl)
        val expectedSha256 = parseSha256ForFile(sumsText, release.apkAsset.name)
            ?: throw IOException("SHA256SUMS dosyasında ${release.apkAsset.name} kaydı bulunamadı.")

        // Reuse already-downloaded APK if it passes SHA-256 & signature check
        if (finalApk.exists() && finalApk.length() > 0L) {
            onVerifying()
            val cachedHash = sha256OfFile(finalApk)
            if (cachedHash.equals(expectedSha256, ignoreCase = true)) {
                verifyApkArchiveMetadata(finalApk)
                return@withContext finalApk
            } else {
                finalApk.delete()
            }
        }

        // 2. Download APK while streaming through SHA-256 digest
        val apkReq = Request.Builder()
            .url(release.apkAsset.downloadUrl)
            .header("User-Agent", "VDM-Mobile/${BuildConfig.VERSION_NAME}")
            .build()

        var computedSha256 = ""
        try {
            client.newCall(apkReq).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("APK indirilemedi (HTTP ${response.code})")
                }
                val body = response.body ?: throw IOException("APK yanıtı boş")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: release.apkAsset.sizeBytes
                val digest = MessageDigest.getInstance("SHA-256")

                var downloaded = 0L
                var lastEmit = 0L
                val buf = ByteArray(64 * 1024)

                DigestInputStream(body.byteStream(), digest).use { dis ->
                    FileOutputStream(partApk).use { fos ->
                        while (true) {
                            val read = dis.read(buf)
                            if (read == -1) break
                            fos.write(buf, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 150L) {
                                onProgress(ApkDownloadProgress(downloaded, totalBytes))
                                lastEmit = now
                            }
                        }
                        fos.flush()
                    }
                }
                onProgress(ApkDownloadProgress(downloaded, totalBytes.coerceAtLeast(downloaded)))
                computedSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            }

            // 3. Mandatory SHA-256 integrity verification
            onVerifying()
            if (!computedSha256.equals(expectedSha256, ignoreCase = true)) {
                partApk.delete()
                throw IOException("APK bütünlük doğrulaması (SHA-256) başarısız oldu! Dosya silindi.")
            }

            if (finalApk.exists()) finalApk.delete()
            if (!partApk.renameTo(finalApk)) {
                partApk.copyTo(finalApk, overwrite = true)
                partApk.delete()
            }

            // 4. Verify package name, versionCode > current, and signing certificate match
            verifyApkArchiveMetadata(finalApk)
            finalApk
        } catch (e: Throwable) {
            partApk.delete()
            finalApk.delete()
            throw e
        }
    }

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun buildUnknownSourcesPermissionIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildInstallIntent(apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun fetchText(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "VDM-Mobile/${BuildConfig.VERSION_NAME}")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("SHA256SUMS indirilemedi (HTTP ${resp.code})")
            }
            return resp.body?.string().orEmpty()
        }
    }

    private fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    private fun verifyApkArchiveMetadata(apkFile: File) {
        val pm = context.packageManager
        // Include GET_SIGNATURES alongside GET_SIGNING_CERTIFICATES so Android 9 (API 28)
        // reliably populates certificate info for uninstalled APK archives.
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        } else {
            PackageManager.GET_SIGNATURES
        }

        val archiveInfo: PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
        } ?: throw IOException("İndirilen APK paketi okunamadı.")

        val installedInfo: PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageInfo(context.packageName, flags)
        }

        if (archiveInfo.packageName != context.packageName) {
            throw IOException("APK paket adı uyumsuz (${archiveInfo.packageName}).")
        }

        val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode
        } else {
            archiveInfo.versionCode.toLong()
        }
        val installedCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            installedInfo.longVersionCode
        } else {
            installedInfo.versionCode.toLong()
        }
        if (archiveCode <= installedCode) {
            throw IOException("İndirilen APK mevcut sürümden daha yeni değil.")
        }

        val archiveCerts = extractCertSha256Set(archiveInfo)
        val installedCerts = extractCertSha256Set(installedInfo)
        if (archiveCerts.isEmpty() || installedCerts.isEmpty() || archiveCerts.intersect(installedCerts).isEmpty()) {
            throw IOException("APK imza sertifikası mevcut kurulumla eşleşmiyor.")
        }
    }

    @Suppress("DEPRECATION")
    private fun extractCertSha256Set(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.let { si ->
                if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
            } ?: info.signatures
        } else {
            info.signatures
        } ?: return emptySet()

        return signatures.map { sig ->
            val md = MessageDigest.getInstance("SHA-256")
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    companion object {
        private const val TAG = "AppUpdater"
        const val RELEASES_API_URL =
            "https://api.github.com/repos/Emirhanbaba31/vdm-releases/releases?per_page=30"

        fun cleanVersionName(raw: String): String {
            return raw.trim()
                .removePrefix("mobile-v")
                .removePrefix("v")
                .substringBefore('-')
                .trim()
        }

        fun parseSemver(raw: String): List<Int>? {
            val cleaned = cleanVersionName(raw)
            val match = Regex("""^(\d+)\.(\d+)\.(\d+)$""").matchEntire(cleaned) ?: return null
            return listOf(
                match.groupValues[1].toInt(),
                match.groupValues[2].toInt(),
                match.groupValues[3].toInt()
            )
        }

        fun isNewer(remote: List<Int>, local: List<Int>): Boolean {
            for (i in 0 until minOf(remote.size, local.size)) {
                if (remote[i] != local[i]) return remote[i] > local[i]
            }
            return remote.size > local.size
        }

        fun pickLatestMobileRelease(
            releasesJson: String,
            supportedAbis: List<String>
        ): MobileReleaseInfo? {
            val array = runCatching { Json.parseToJsonElement(releasesJson).jsonArray }.getOrNull() ?: return null
            var bestVer: List<Int>? = null
            var bestRelease: MobileReleaseInfo? = null

            for (element in array) {
                val obj = runCatching { element.jsonObject }.getOrNull() ?: continue
                val isDraft = obj["draft"]?.jsonPrimitive?.booleanOrNull == true
                val isPrerelease = obj["prerelease"]?.jsonPrimitive?.booleanOrNull == true
                if (isDraft || isPrerelease) continue

                val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (!tag.startsWith("mobile-v")) continue
                val semver = parseSemver(tag) ?: continue

                val assetsJson = runCatching { obj["assets"]?.jsonArray }.getOrNull() ?: continue
                val assets = mutableListOf<ReleaseAssetInfo>()
                for (assetEl in assetsJson) {
                    val a = runCatching { assetEl.jsonObject }.getOrNull() ?: continue
                    val name = a["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val url = a["browser_download_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val size = a["size"]?.jsonPrimitive?.longOrNull ?: 0L
                    if (name.isNotEmpty() && url.startsWith("https://")) {
                        assets.add(ReleaseAssetInfo(name, url, size))
                    }
                }

                val apk = pickApkAsset(assets, supportedAbis) ?: continue
                val sha = assets.firstOrNull {
                    it.name.contains("SHA256SUMS", ignoreCase = true) && it.name.endsWith(".txt", ignoreCase = true)
                }

                if (bestVer == null || isNewer(semver, bestVer)) {
                    bestVer = semver
                    bestRelease = MobileReleaseInfo(
                        tagName = tag,
                        versionName = cleanVersionName(tag),
                        releaseNotes = obj["body"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                        apkAsset = apk,
                        sha256Asset = sha
                    )
                }
            }
            return bestRelease
        }

        fun pickApkAsset(
            assets: List<ReleaseAssetInfo>,
            supportedAbis: List<String>
        ): ReleaseAssetInfo? {
            val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
            if (apks.isEmpty()) return null
            val prefersArm64 = supportedAbis.firstOrNull()?.equals("arm64-v8a", ignoreCase = true) == true
            if (prefersArm64) {
                apks.firstOrNull { it.name.contains("arm64-v8a", ignoreCase = true) }?.let { return it }
            }
            apks.firstOrNull { it.name.contains("universal", ignoreCase = true) }?.let { return it }
            return apks.firstOrNull()
        }

        /**
         * Parses standard GNU `sha256sum` output supporting both `<hash>  <name>` and `<hash> *<name>`,
         * CRLF or LF line endings, and case-insensitive hex matching.
         */
        fun parseSha256ForFile(sumsText: String, targetFileName: String): String? {
            val target = targetFileName.trim()
            if (target.isEmpty()) return null
            val regex = Regex("""^([0-9a-fA-F]{64})\s+\*?(.+?)\s*$""")
            for (rawLine in sumsText.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue
                val m = regex.matchEntire(line) ?: continue
                val hash = m.groupValues[1].lowercase()
                val fileName = m.groupValues[2].trim().substringAfterLast('/')
                if (fileName.equals(target, ignoreCase = true)) {
                    return hash
                }
            }
            return null
        }
    }
}

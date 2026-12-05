package com.vdm.mobile.engine

import android.webkit.CookieManager
import com.vdm.mobile.data.AppSettings
import com.vdm.mobile.data.DownloadJob
import com.vdm.mobile.data.JobStatus
import com.vdm.mobile.data.MediaType
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Tier-3 direct HTTP streaming fallback for progressive Video/Audio URLs (MP4, WEBM, MP3, M4A)
 * with exact browser headers, Range resume on dropped connections, speed limiting, and real % progress.
 */
class DirectDownloader {

    private val baseClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val activeCalls = ConcurrentHashMap<String, Call>()

    fun cancel(jobId: String) {
        activeCalls.remove(jobId)?.cancel()
    }

    fun download(
        job: DownloadJob,
        settings: AppSettings,
        workDir: File,
        isCancelled: () -> Boolean,
        onProgress: (EngineProgressEvent) -> Unit
    ): File {
        val req = job.request
        val safeBase = ProgressParser.sanitizeFileName(
            req.title.ifBlank { "VDM_Media_${job.id}" }
        )

        var outFile: File? = null
        var downloaded = 0L
        var totalSize = -1L
        var attempt = 0
        val maxAttempts = 3

        val origHost = CookieExporter.extractHost(req.url)
        // Per-hop network interceptor ensures each redirect host receives ONLY its own cookies
        val callClient = baseClient.newBuilder()
            .addNetworkInterceptor { chain ->
                val hopReq = chain.request()
                val hopUrl = hopReq.url.toString()
                val hopHost = hopReq.url.host
                val liveCookie = runCatching {
                    CookieManager.getInstance().getCookie(hopUrl).orEmpty()
                }.getOrDefault("")
                val resolvedCookie = when {
                    liveCookie.isNotBlank() -> liveCookie
                    hopHost.equals(origHost, ignoreCase = true) -> req.cookieHeader
                    else -> ""
                }
                val cleanCookie = MediaSniffer.sanitizeHeaderValue(resolvedCookie)
                val updated = if (cleanCookie.isNotBlank()) {
                    hopReq.newBuilder().header("Cookie", cleanCookie).build()
                } else {
                    hopReq.newBuilder().removeHeader("Cookie").build()
                }
                chain.proceed(updated)
            }
            .build()

        while (attempt < maxAttempts) {
            attempt++
            if (isCancelled()) throw InterruptedException("İndirme iptal edildi")

            val httpReqBuilder = Request.Builder().url(req.url)
            if (req.userAgent.isNotBlank()) {
                httpReqBuilder.header("User-Agent", MediaSniffer.sanitizeHeaderValue(req.userAgent))
            }
            if (req.referer.isNotBlank()) {
                httpReqBuilder.header("Referer", MediaSniffer.sanitizeHeaderValue(req.referer))
            }
            if (req.origin.isNotBlank()) {
                httpReqBuilder.header("Origin", MediaSniffer.sanitizeHeaderValue(req.origin))
            }
            if (downloaded > 0L) {
                httpReqBuilder.header("Range", "bytes=$downloaded-")
            }

            val call = callClient.newCall(httpReqBuilder.build())
            activeCalls[job.id] = call

            try {
                call.execute().use { response ->
                    val code = response.code
                    if (code == 401 || code == 403 || code == 404 || code == 410) {
                        throw IOException("HTTP Error $code: Video bağlantısının süresi dolmuş veya erişim reddedildi")
                    }
                    if (!response.isSuccessful && code != 206) {
                        throw IOException("HTTP Error $code")
                    }

                    val contentType = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase().orEmpty()
                    if (contentType.startsWith("text/html") || contentType.startsWith("application/json")) {
                        throw IOException("Sunucu video yerine web sayfası döndürdü ($contentType)")
                    }

                    val body = response.body ?: throw IOException("Boş yanıt gövdesi")
                    val isResume = (code == 206 && downloaded > 0L)
                    if (!isResume) {
                        downloaded = 0L
                        totalSize = body.contentLength()
                    } else if (totalSize <= 0L && body.contentLength() > 0L) {
                        totalSize = downloaded + body.contentLength()
                    }

                    val targetFile = outFile ?: run {
                        val ext = guessExtension(req.url, contentType, req.mediaType)
                        File(workDir, "$safeBase.$ext").also { outFile = it }
                    }

                    val buffer = ByteArray(64 * 1024)
                    var lastEmitMs = 0L
                    var windowBytes = 0L
                    var windowStartMs = System.currentTimeMillis()
                    val speedLimitBps = if (settings.speedLimitKbps > 0) {
                        settings.speedLimitKbps.toLong() * 1024L
                    } else {
                        0L
                    }

                    FileOutputStream(targetFile, isResume).use { fos ->
                        val input = body.byteStream()
                        while (true) {
                            if (isCancelled()) throw InterruptedException("İndirme iptal edildi")
                            val read = input.read(buffer)
                            if (read == -1) break
                            fos.write(buffer, 0, read)
                            downloaded += read
                            windowBytes += read

                            val now = System.currentTimeMillis()
                            val elapsedMs = (now - windowStartMs).coerceAtLeast(1L)

                            // Optional speed cap throttle
                            if (speedLimitBps > 0L) {
                                val expectedMs = (windowBytes * 1000L) / speedLimitBps
                                if (expectedMs > elapsedMs) {
                                    Thread.sleep((expectedMs - elapsedMs).coerceAtMost(500L))
                                }
                            }

                            if (now - lastEmitMs >= 300L) {
                                val bps = (windowBytes * 1000.0) / elapsedMs.toDouble()
                                val ratio = if (totalSize > 0L) {
                                    (downloaded.toDouble() / totalSize.toDouble()).toFloat().coerceIn(0f, 1f)
                                } else {
                                    -1f
                                }
                                val etaSec = if (totalSize > 0L && bps > 1.0) {
                                    ((totalSize - downloaded) / bps).toLong().coerceAtLeast(0L)
                                } else {
                                    -1L
                                }
                                onProgress(
                                    EngineProgressEvent(
                                        status = JobStatus.DOWNLOADING,
                                        progress = ratio,
                                        phaseLabel = "Doğrudan indiriliyor",
                                        speedText = ProgressParser.formatSpeed(bps),
                                        etaText = if (etaSec >= 0L) ProgressParser.formatEta(etaSec) else "",
                                        downloadedBytes = downloaded,
                                        totalBytes = totalSize.coerceAtLeast(0L)
                                    )
                                )
                                lastEmitMs = now
                                if (elapsedMs >= 1500L) {
                                    windowBytes = 0L
                                    windowStartMs = now
                                }
                            }
                        }
                        fos.flush()
                    }

                    if (targetFile.exists() && targetFile.length() > 0L) {
                        return targetFile
                    }
                    throw IOException("İndirilen dosya boş")
                }
            } catch (e: InterruptedException) {
                throw e
            } catch (e: IOException) {
                val msg = e.message.orEmpty()
                val isPermanent = msg.contains("HTTP Error 401") ||
                    msg.contains("HTTP Error 403") ||
                    msg.contains("HTTP Error 404") ||
                    msg.contains("HTTP Error 410") ||
                    msg.contains("web sayfası döndürdü")
                if (isPermanent || attempt >= maxAttempts || isCancelled()) {
                    throw e
                }
                Thread.sleep(700L * attempt)
            } finally {
                activeCalls.remove(job.id)
            }
        }

        throw IOException("Doğrudan indirme tamamlanamadı")
    }

    internal fun guessExtension(url: String, contentType: String, mediaType: MediaType): String {
        val fromMime = when (contentType) {
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "video/x-matroska" -> "mkv"
            "video/quicktime" -> "mov"
            "audio/mpeg" -> "mp3"
            "audio/mp4" -> "m4a"
            "audio/ogg" -> "opus"
            "audio/webm" -> "webm"
            "audio/flac" -> "flac"
            "audio/wav" -> "wav"
            else -> ""
        }
        if (fromMime.isNotEmpty()) return fromMime

        val path = url.substringBefore('?').lowercase()
        val ext = path.substringAfterLast('.', "")
        if (ext in setOf("mp4", "webm", "mkv", "mov", "m4v", "mp3", "m4a", "opus", "ogg", "flac", "wav")) {
            return ext
        }
        return if (mediaType == MediaType.AUDIO) "m4a" else "mp4"
    }
}

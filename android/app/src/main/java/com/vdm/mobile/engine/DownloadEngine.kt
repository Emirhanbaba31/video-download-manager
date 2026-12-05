package com.vdm.mobile.engine

import android.content.Context
import android.util.Log
import com.vdm.mobile.data.AppSettings
import com.vdm.mobile.data.AudioFormat
import com.vdm.mobile.data.DownloadJob
import com.vdm.mobile.data.JobStatus
import com.vdm.mobile.data.MediaType
import com.vdm.mobile.data.SubtitleTrack
import com.vdm.mobile.data.VideoContainer
import com.vdm.mobile.data.VideoPreview
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class EngineProgressEvent(
    val status: JobStatus,
    val progress: Float,
    val phaseLabel: String,
    val speedText: String,
    val etaText: String,
    val downloadedBytes: Long,
    val totalBytes: Long
)

data class ExportedItemResult(
    val media: ExportedMedia,
    val mediaType: MediaType
)

data class DownloadExecutionResult(
    val exportedFiles: List<ExportedItemResult>,
    val resolvedTitle: String,
    val subtitles: List<SubtitleTrack> = emptyList()
)

enum class YtDlpUpdateOutcome {
    UPDATED,
    ALREADY_UP_TO_DATE,
    FAILED
}

class DownloadEngine(
    private val context: Context,
    private val exporter: MediaStoreExporter,
    private val engineReadyDeferred: CompletableDeferred<Result<Unit>>
) {
    private val directDownloader = DirectDownloader()

    private suspend fun ensureEngineReady() {
        val result = engineReadyDeferred.await()
        if (result.isFailure) {
            throw result.exceptionOrNull() ?: IllegalStateException("İndirme motoru hazır değil")
        }
    }

    suspend fun fetchInfo(url: String): VideoPreview = withContext(Dispatchers.IO) {
        ensureEngineReady()
        val request = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--no-warnings")
            addOption("--socket-timeout", "20")
        }
        val info = YoutubeDL.getInstance().getInfo(request)
        val heights = info.formats
            ?.mapNotNull { it.height }
            ?.filter { it >= 360 }
            ?.distinct()
            ?.sortedDescending()
            .orEmpty()

        val isPlaylistUrl = url.contains("list=", ignoreCase = true) ||
            url.contains("/playlist", ignoreCase = true)

        VideoPreview(
            url = url,
            title = info.title?.takeIf { it.isNotBlank() } ?: "İsimsiz Medya",
            uploader = info.uploader?.takeIf { it.isNotBlank() } ?: info.extractor.orEmpty(),
            durationSec = info.duration.toLong().coerceAtLeast(0L),
            thumbnailUrl = info.thumbnail.orEmpty(),
            extractor = info.extractor.orEmpty(),
            isPlaylist = isPlaylistUrl,
            playlistCount = 0,
            availableHeights = heights
        )
    }

    suspend fun download(
        job: DownloadJob,
        settings: AppSettings,
        isCancelled: () -> Boolean,
        onProgress: (EngineProgressEvent) -> Unit
    ): DownloadExecutionResult = withContext(Dispatchers.IO) {
        ensureEngineReady()

        if (!exporter.hasEnoughSpace()) {
            throw IOException("Yetersiz depolama alanı (en az 150 MB boş alan gerekir)")
        }

        val workDir = File(context.noBackupFilesDir, "jobs/${job.id}").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }

        // Write live Netscape cookies.txt from Android's WebView CookieManager (auto-cleaned in finally)
        val cookiesFile = runCatching {
            CookieExporter.writeNetscapeCookiesFile(
                targetUrl = job.request.url,
                refererUrl = job.request.referer,
                explicitCookieHeader = job.request.cookieHeader,
                outputFile = File(workDir, "vdm_cookies.txt")
            )
        }.getOrNull()

        var lastEvent = EngineProgressEvent(
            status = JobStatus.DOWNLOADING,
            progress = -1f,
            phaseLabel = "Bağlanıyor…",
            speedText = "",
            etaText = "",
            downloadedBytes = 0L,
            totalBytes = 0L
        )
        onProgress(lastEvent)

        val isRawMedia = job.request.isSniffedStream || MediaSniffer.isRawDirectMediaUrl(job.request.url)
        val isHlsOrDash = job.request.streamKind == "HLS" ||
            job.request.streamKind == "DASH" ||
            MediaSniffer.isStreamUrl(job.request.url)

        val useAria2c = job.request.useAria2c &&
            settings.useAria2c &&
            !isHlsOrDash

        try {
            val callback: (Float, Long, String) -> Unit = { progressPct, etaSec, line ->
                val parsed = ProgressParser.parseLine(line, workDir.absolutePath)
                if (parsed != null) {
                    lastEvent = EngineProgressEvent(
                        status = parsed.status ?: lastEvent.status,
                        progress = parsed.progress ?: lastEvent.progress,
                        phaseLabel = parsed.phaseLabel ?: lastEvent.phaseLabel,
                        speedText = parsed.speedText ?: lastEvent.speedText,
                        etaText = parsed.etaText ?: lastEvent.etaText,
                        downloadedBytes = parsed.downloadedBytes ?: lastEvent.downloadedBytes,
                        totalBytes = parsed.totalBytes ?: lastEvent.totalBytes
                    )
                    onProgress(lastEvent)
                } else if (progressPct >= 0f) {
                    lastEvent = lastEvent.copy(
                        status = JobStatus.DOWNLOADING,
                        progress = (progressPct / 100f).coerceIn(0f, 1f),
                        phaseLabel = "İndiriliyor",
                        etaText = if (etaSec > 0L) ProgressParser.formatEta(etaSec) else lastEvent.etaText
                    )
                    onProgress(lastEvent)
                }
            }

            if (isCancelled()) {
                throw InterruptedException("İndirme iptal edildi")
            }

            // Tier 1: yt-dlp (native HLS/DASH -N 4 or standard/aria2c)
            val tier1Request = buildRequest(
                job = job,
                settings = settings,
                workDir = workDir,
                cookiesFile = cookiesFile,
                enableAria2c = useAria2c,
                isRawMedia = isRawMedia,
                isHlsOrDash = isHlsOrDash,
                useFfmpegDownloader = false
            )

            var directFallbackFile: File? = null

            try {
                YoutubeDL.getInstance().execute(tier1Request, job.id, callback)
            } catch (e: Throwable) {
                if (isCancelled()) throw InterruptedException("İndirme iptal edildi")
                val msg = e.message.orEmpty()
                if (isPermanentFailure(msg)) {
                    throw e
                }

                // Clean partial temp fragments (keep cookiesFile intact!)
                cleanWorkDirKeepingCookies(workDir, cookiesFile)

                when {
                    // Fallback A: aria2c failed -> retry with native yt-dlp
                    useAria2c && (msg.contains("aria2c", true) || msg.contains("external downloader", true) || msg.contains("exited with code", true)) -> {
                        Log.w(TAG, "aria2c failed for ${job.id}, falling back to native yt-dlp: $msg")
                        onProgress(
                            lastEvent.copy(
                                status = JobStatus.DOWNLOADING,
                                progress = -1f,
                                phaseLabel = "Standart motora geçiliyor…",
                                speedText = "",
                                etaText = ""
                            )
                        )
                        if (isCancelled()) throw InterruptedException("İndirme iptal edildi")
                        val nativeReq = buildRequest(
                            job = job,
                            settings = settings,
                            workDir = workDir,
                            cookiesFile = cookiesFile,
                            enableAria2c = false,
                            isRawMedia = isRawMedia,
                            isHlsOrDash = isHlsOrDash,
                            useFfmpegDownloader = false
                        )
                        try {
                            YoutubeDL.getInstance().execute(nativeReq, job.id, callback)
                        } catch (e2: Throwable) {
                            if (isCancelled()) throw InterruptedException("İndirme iptal edildi")
                            if (isRawMedia && !isHlsOrDash &&
                                (job.request.mediaType == MediaType.VIDEO || job.request.streamKind == "Ses") &&
                                !isPermanentFailure(e2.message.orEmpty())
                            ) {
                                cleanWorkDirKeepingCookies(workDir, cookiesFile)
                                directFallbackFile = runDirectHttpFallback(job, settings, workDir, isCancelled, onProgress)
                            } else {
                                throw e2
                            }
                        }
                    }

                    // Fallback B (Tier 2): HLS/DASH failed in yt-dlp native -> retry via embedded FFmpeg downloader
                    isHlsOrDash -> {
                        Log.w(TAG, "yt-dlp native HLS/DASH failed for ${job.id}, trying FFmpeg downloader: $msg")
                        onProgress(
                            lastEvent.copy(
                                status = JobStatus.DOWNLOADING,
                                progress = -1f,
                                phaseLabel = "FFmpeg akış motoruna geçiliyor…",
                                speedText = "",
                                etaText = ""
                            )
                        )
                        if (isCancelled()) throw InterruptedException("İndirme iptal edildi")
                        val ffmpegReq = buildRequest(
                            job = job,
                            settings = settings,
                            workDir = workDir,
                            cookiesFile = cookiesFile,
                            enableAria2c = false,
                            isRawMedia = true,
                            isHlsOrDash = true,
                            useFfmpegDownloader = true
                        )
                        YoutubeDL.getInstance().execute(ffmpegReq, job.id, callback)
                    }

                    // Fallback C (Tier 3): Direct progressive MP4/WEBM/MP3 failed in yt-dlp -> direct OkHttp streaming
                    // Skip when user requested audio extraction from a video stream (needs FFmpeg transcode)
                    isRawMedia && (job.request.mediaType == MediaType.VIDEO || job.request.streamKind == "Ses") -> {
                        Log.w(TAG, "yt-dlp failed for direct media ${job.id}, trying OkHttp DirectDownloader: $msg")
                        directFallbackFile = runDirectHttpFallback(job, settings, workDir, isCancelled, onProgress)
                    }

                    else -> throw e
                }
            }

            if (isCancelled()) {
                throw InterruptedException("İndirme iptal edildi")
            }

            onProgress(
                lastEvent.copy(
                    status = JobStatus.EXPORTING,
                    progress = -1f,
                    phaseLabel = "Galeriye kaydediliyor…",
                    speedText = "",
                    etaText = ""
                )
            )

            val outputFiles = if (directFallbackFile != null && directFallbackFile.exists()) {
                listOf(directFallbackFile)
            } else {
                resolveOutputFiles(workDir, cookiesFile)
            }
            if (outputFiles.isEmpty()) {
                throw IOException("İndirme tamamlandı ancak çıktı dosyası bulunamadı")
            }

            val exported = mutableListOf<ExportedItemResult>()
            for ((index, file) in outputFiles.withIndex()) {
                val actualMediaType = SubtitleHelper.detectMediaType(file.name, job.request.mediaType)
                val desiredName = if (outputFiles.size == 1 && job.request.title.isNotBlank()) {
                    job.request.title
                } else {
                    file.nameWithoutExtension.replace(Regex("""\s*\[[^]]+]$"""), "").ifBlank {
                        "${job.request.title.ifBlank { "VDM_Media" }}_${index + 1}"
                    }
                }
                val saved = exporter.exportToPublicStorage(
                    sourceFile = file,
                    desiredTitle = desiredName,
                    mediaType = actualMediaType
                )
                exported.add(ExportedItemResult(media = saved, mediaType = actualMediaType))
            }

            // Persist any remaining sidecar subtitle files AFTER media export succeeds (no leak on failure)
            val savedSubtitles = SubtitleHelper.persistWorkDirSubtitles(context, job.id, workDir)

            val resolvedTitle = job.request.title.ifBlank {
                exported.first().media.displayName.substringBeforeLast('.')
            }
            DownloadExecutionResult(
                exportedFiles = exported,
                resolvedTitle = resolvedTitle,
                subtitles = savedSubtitles
            )
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    private fun runDirectHttpFallback(
        job: DownloadJob,
        settings: AppSettings,
        workDir: File,
        isCancelled: () -> Boolean,
        onProgress: (EngineProgressEvent) -> Unit
    ): File {
        onProgress(
            EngineProgressEvent(
                status = JobStatus.DOWNLOADING,
                progress = -1f,
                phaseLabel = "Doğrudan HTTP motoruna geçiliyor…",
                speedText = "",
                etaText = "",
                downloadedBytes = 0L,
                totalBytes = 0L
            )
        )
        return directDownloader.download(job, settings, workDir, isCancelled, onProgress)
    }

    private fun isPermanentFailure(msg: String): Boolean {
        return msg.contains("HTTP Error 401", ignoreCase = true) ||
            msg.contains("HTTP Error 403", ignoreCase = true) ||
            msg.contains("HTTP Error 404", ignoreCase = true) ||
            msg.contains("HTTP Error 410", ignoreCase = true) ||
            msg.contains("DRM", ignoreCase = true) ||
            msg.contains("Sign in", ignoreCase = true) ||
            msg.contains("Private video", ignoreCase = true)
    }

    private fun cleanWorkDirKeepingCookies(workDir: File, cookiesFile: File?) {
        workDir.listFiles()?.forEach { f ->
            if (cookiesFile == null || f.absolutePath != cookiesFile.absolutePath) {
                f.deleteRecursively()
            }
        }
    }

    private fun buildRequest(
        job: DownloadJob,
        settings: AppSettings,
        workDir: File,
        cookiesFile: File?,
        enableAria2c: Boolean,
        isRawMedia: Boolean,
        isHlsOrDash: Boolean,
        useFfmpegDownloader: Boolean
    ): YoutubeDLRequest {
        val req = job.request
        return YoutubeDLRequest(req.url).apply {
            addOption("-o", File(workDir, "%(title).100B [%(id)s].%(ext)s").absolutePath)
            addOption("--no-mtime")
            addOption("--newline")
            addOption("--progress")
            addOption("--progress-template", ProgressParser.PROGRESS_TEMPLATE)
            addOption("--socket-timeout", "25")
            addOption("--retries", "4")
            addOption("--fragment-retries", "8")

            if (isRawMedia) {
                // Prevent site extractors from mis-handling raw CDN .m3u8 / .mp4 URLs
                addOption("--force-generic-extractor")
            }

            if (isHlsOrDash) {
                addOption("-N", "4")
            }

            if (req.downloadPlaylist && !isRawMedia) {
                addOption("--yes-playlist")
            } else {
                addOption("--no-playlist")
            }

            if (req.mediaType == MediaType.AUDIO) {
                addOption("-x")
                addOption("--audio-format", req.audioFormat.key)
                addOption("--audio-quality", "0")
                if (req.embedMetadata && !isRawMedia) {
                    addOption("--add-metadata")
                    if (req.audioFormat != AudioFormat.OPUS) {
                        addOption("--embed-thumbnail")
                    }
                }
            } else if (isRawMedia) {
                // Clean, reliable format selection for sniffed HLS/DASH/MP4 streams (no failing thumbnail postprocessors)
                val maxH = req.videoQuality.maxHeight
                if (maxH != null) {
                    addOption("-S", "res:$maxH")
                }
                addOption("-f", "bv*+ba/b")
                addOption("--merge-output-format", req.videoContainer.key)
            } else {
                val maxH = req.videoQuality.maxHeight
                when (req.videoContainer) {
                    VideoContainer.MP4 -> {
                        if (maxH != null) {
                            addOption("-S", "res:$maxH,ext:mp4:m4a")
                            addOption("-f", "bestvideo[height<=$maxH]+bestaudio/best[height<=$maxH]/best")
                        } else {
                            addOption("-S", "ext:mp4:m4a")
                            addOption("-f", "bestvideo+bestaudio/best")
                        }
                        addOption("--merge-output-format", "mp4")
                    }
                    VideoContainer.MKV, VideoContainer.WEBM -> {
                        if (maxH != null) {
                            addOption("-f", "bestvideo[height<=$maxH]+bestaudio/best[height<=$maxH]/best")
                        } else {
                            addOption("-f", "bestvideo+bestaudio/best")
                        }
                        addOption("--merge-output-format", req.videoContainer.key)
                    }
                }

                if (req.embedSubtitles) {
                    addOption("--write-subs")
                    addOption("--write-auto-subs")
                    addOption("--sub-langs", "tr,en")
                    addOption("--embed-subs")
                }
                if (req.embedMetadata) {
                    addOption("--add-metadata")
                    if (req.videoContainer != VideoContainer.WEBM) {
                        addOption("--embed-thumbnail")
                    }
                }
            }

            if (req.referer.isNotBlank()) {
                val safeRef = MediaSniffer.sanitizeHeaderValue(req.referer)
                if (safeRef.isNotBlank()) addOption("--referer", safeRef)
            }
            if (req.origin.isNotBlank()) {
                val safeOrigin = MediaSniffer.sanitizeHeaderValue(req.origin)
                if (safeOrigin.isNotBlank()) addOption("--add-header", "Origin:$safeOrigin")
            }
            if (req.userAgent.isNotBlank()) {
                val safeUa = MediaSniffer.sanitizeHeaderValue(req.userAgent)
                if (safeUa.isNotBlank()) addOption("--user-agent", safeUa)
            }
            if (cookiesFile != null && cookiesFile.exists()) {
                addOption("--cookies", cookiesFile.absolutePath)
            } else if (req.cookieHeader.isNotBlank()) {
                val safeCookie = MediaSniffer.sanitizeHeaderValue(req.cookieHeader)
                if (safeCookie.isNotBlank()) addOption("--add-header", "Cookie:$safeCookie")
            }

            if (settings.speedLimitKbps > 0) {
                addOption("--limit-rate", "${settings.speedLimitKbps}K")
            }

            if (useFfmpegDownloader) {
                addOption("--downloader", "m3u8,dash:ffmpeg")
            } else if (enableAria2c) {
                addOption("--downloader", "libaria2c.so")
                addOption("--downloader", "m3u8:native")
                addOption(
                    "--downloader-args",
                    "aria2c:-x 4 -s 4 -k 1M --async-dns=false --summary-interval=1"
                )
            }
        }
    }

    private fun resolveOutputFiles(workDir: File, cookiesFile: File?): List<File> {
        val ignoredExts = setOf("part", "ytdl", "temp", "tmp", "aria2", "webp", "jpg", "jpeg", "png", "json", "txt") +
            SubtitleHelper.SUBTITLE_EXTS
        return workDir.listFiles()
            ?.filter {
                it.isFile &&
                    it.length() > 0L &&
                    it.extension.lowercase() !in ignoredExts &&
                    (cookiesFile == null || it.absolutePath != cookiesFile.absolutePath)
            }
            ?.sortedBy { it.lastModified() }
            .orEmpty()
    }

    fun cancel(jobId: String): Boolean {
        directDownloader.cancel(jobId)
        return runCatching {
            YoutubeDL.getInstance().destroyProcessById(jobId)
        }.onFailure {
            Log.w(TAG, "destroyProcessById($jobId) failed: ${it.message}")
        }.getOrDefault(false)
    }

    suspend fun updateYtDlp(): Pair<YtDlpUpdateOutcome, String?> = withContext(Dispatchers.IO) {
        ensureEngineReady()
        runCatching {
            val status = YoutubeDL.getInstance().updateYoutubeDL(
                context,
                YoutubeDL.UpdateChannel.NIGHTLY
            )
            val newVersion = runCatching {
                YoutubeDL.getInstance().version(context)
            }.getOrNull()
            when (status) {
                YoutubeDL.UpdateStatus.DONE -> YtDlpUpdateOutcome.UPDATED to newVersion
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> YtDlpUpdateOutcome.ALREADY_UP_TO_DATE to newVersion
                null -> YtDlpUpdateOutcome.FAILED to newVersion
            }
        }.getOrElse { e ->
            Log.e(TAG, "yt-dlp update failed: ${e.message}", e)
            YtDlpUpdateOutcome.FAILED to e.localizedMessage
        }
    }

    companion object {
        private const val TAG = "DownloadEngine"
    }
}

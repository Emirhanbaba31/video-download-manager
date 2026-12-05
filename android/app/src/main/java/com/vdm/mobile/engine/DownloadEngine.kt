package com.vdm.mobile.engine

import android.content.Context
import android.util.Log
import com.vdm.mobile.data.AppSettings
import com.vdm.mobile.data.AudioFormat
import com.vdm.mobile.data.DownloadJob
import com.vdm.mobile.data.JobStatus
import com.vdm.mobile.data.MediaType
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

data class DownloadExecutionResult(
    val exportedFiles: List<ExportedMedia>,
    val resolvedTitle: String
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

        val capturedPaths = mutableListOf<String>()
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

        // Disable aria2c for HLS/DASH streams (yt-dlp native segmented downloader + FFmpeg is more reliable)
        val useAria2c = job.request.useAria2c &&
            settings.useAria2c &&
            !MediaSniffer.isStreamUrl(job.request.url)

        try {
            val firstRequest = buildRequest(job, settings, workDir, enableAria2c = useAria2c)
            val callback: (Float, Long, String) -> Unit = { progressPct, etaSec, line ->
                val parsed = ProgressParser.parseLine(line, workDir.absolutePath)
                if (parsed?.finalFilePath != null) {
                    synchronized(capturedPaths) {
                        capturedPaths.add(parsed.finalFilePath)
                    }
                } else if (parsed != null) {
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

            try {
                YoutubeDL.getInstance().execute(firstRequest, job.id, callback)
            } catch (e: Throwable) {
                val msg = e.message.orEmpty()
                val shouldFallback = useAria2c &&
                    !isCancelled() &&
                    (msg.contains("aria2c", ignoreCase = true) ||
                        msg.contains("external downloader", ignoreCase = true) ||
                        msg.contains("exited with code", ignoreCase = true))

                if (shouldFallback) {
                    Log.w(TAG, "aria2c failed for ${job.id}, falling back to native yt-dlp downloader: $msg")
                    // Clean partial aria2 fragments before native fallback
                    workDir.listFiles()?.forEach { it.deleteRecursively() }
                    synchronized(capturedPaths) { capturedPaths.clear() }
                    onProgress(
                        lastEvent.copy(
                            status = JobStatus.DOWNLOADING,
                            progress = -1f,
                            phaseLabel = "Standart motora geçiliyor…",
                            speedText = "",
                            etaText = ""
                        )
                    )
                    if (isCancelled()) {
                        throw InterruptedException("İndirme iptal edildi")
                    }
                    val fallbackRequest = buildRequest(job, settings, workDir, enableAria2c = false)
                    YoutubeDL.getInstance().execute(fallbackRequest, job.id, callback)
                } else {
                    throw e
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

            val outputFiles = resolveOutputFiles(workDir, capturedPaths)
            if (outputFiles.isEmpty()) {
                throw IOException("İndirme tamamlandı ancak çıktı dosyası bulunamadı")
            }

            val exported = mutableListOf<ExportedMedia>()
            for ((index, file) in outputFiles.withIndex()) {
                val desiredName = if (outputFiles.size == 1 && job.request.title.isNotBlank()) {
                    job.request.title
                } else {
                    file.nameWithoutExtension.replace(Regex("""\s*\[[^]]+]$"""), "").ifBlank {
                        "${job.request.title.ifBlank { "VDM_Media" }}_${index + 1}"
                    }
                }
                exported.add(
                    exporter.exportToPublicStorage(
                        sourceFile = file,
                        desiredTitle = desiredName,
                        mediaType = job.request.mediaType
                    )
                )
            }

            val resolvedTitle = job.request.title.ifBlank {
                exported.first().displayName.substringBeforeLast('.')
            }
            DownloadExecutionResult(exportedFiles = exported, resolvedTitle = resolvedTitle)
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    private fun buildRequest(
        job: DownloadJob,
        settings: AppSettings,
        workDir: File,
        enableAria2c: Boolean
    ): YoutubeDLRequest {
        val req = job.request
        return YoutubeDLRequest(req.url).apply {
            addOption("-o", File(workDir, "%(title).100B [%(id)s].%(ext)s").absolutePath)
            addOption("--no-mtime")
            addOption("--newline")
            addOption("--progress")
            addOption("--progress-template", ProgressParser.PROGRESS_TEMPLATE)
            addOption("--socket-timeout", "25")
            addOption("--retries", "3")
            addOption("--fragment-retries", "5")

            if (req.downloadPlaylist) {
                addOption("--yes-playlist")
            } else {
                addOption("--no-playlist")
            }

            if (req.mediaType == MediaType.AUDIO) {
                addOption("-x")
                addOption("--audio-format", req.audioFormat.key)
                addOption("--audio-quality", "0")
                if (req.embedMetadata) {
                    addOption("--add-metadata")
                    // Do not embed thumbnails into OPUS (requires mutagen, not bundled)
                    if (req.audioFormat != AudioFormat.OPUS) {
                        addOption("--embed-thumbnail")
                    }
                }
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
                if (safeRef.isNotBlank()) {
                    addOption("--referer", safeRef)
                }
            }
            if (req.userAgent.isNotBlank()) {
                val safeUa = MediaSniffer.sanitizeHeaderValue(req.userAgent)
                if (safeUa.isNotBlank()) {
                    addOption("--user-agent", safeUa)
                }
            }
            if (req.cookieHeader.isNotBlank()) {
                val safeCookie = MediaSniffer.sanitizeHeaderValue(req.cookieHeader)
                if (safeCookie.isNotBlank()) {
                    addOption("--add-header", "Cookie:$safeCookie")
                }
            }

            if (settings.speedLimitKbps > 0) {
                addOption("--limit-rate", "${settings.speedLimitKbps}K")
            }

            if (enableAria2c) {
                addOption("--downloader", "libaria2c.so")
                addOption("--downloader", "m3u8:native")
                addOption(
                    "--downloader-args",
                    "aria2c:-x 4 -s 4 -k 1M --async-dns=false --summary-interval=1"
                )
            }
        }
    }

    private fun resolveOutputFiles(workDir: File, capturedPaths: List<String>): List<File> {
        val fromPrint = capturedPaths
            .map { File(it) }
            .filter { it.exists() && it.isFile && it.length() > 0L }
            .distinctBy { it.absolutePath }
        if (fromPrint.isNotEmpty()) return fromPrint

        val ignoredExts = setOf("part", "ytdl", "temp", "tmp", "aria2", "vtt", "srt", "ass", "webp", "jpg", "jpeg", "png", "json")
        return workDir.listFiles()
            ?.filter { it.isFile && it.length() > 0L && it.extension.lowercase() !in ignoredExts }
            ?.sortedBy { it.lastModified() }
            .orEmpty()
    }

    fun cancel(jobId: String): Boolean {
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

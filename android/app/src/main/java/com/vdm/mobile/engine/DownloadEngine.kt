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
    private val engineReadyDeferred: CompletableDeferred<Result<Unit>>,
    private val ffmpegRunner: FfmpegRunner = FfmpegRunner(context)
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
        val isHls = isHlsRequest(job)
        val isDash = !isHls && isDashRequest(job)
        val isHlsOrDash = isHls || isDash

        val useAria2c = job.request.useAria2c &&
            settings.useAria2c &&
            !isHlsOrDash

        val supportsExtensionPicky = if (isHls) ffmpegRunner.supportsExtensionPicky() else false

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

            // Tier 1: yt-dlp native (HLS/DASH -N 4 with hardened ffmpeg_i args & --hls-use-mpegts, or standard/aria2c)
            val tier1Request = buildRequest(
                job = job,
                settings = settings,
                workDir = workDir,
                cookiesFile = cookiesFile,
                enableAria2c = useAria2c,
                isRawMedia = isRawMedia,
                isHls = isHls,
                isDash = isDash,
                useFfmpegDownloader = false,
                concurrency = 4,
                supportsExtensionPicky = supportsExtensionPicky
            )

            var directFallbackFile: File? = null
            var salvagedFiles: List<File>? = null

            try {
                YoutubeDL.getInstance().execute(tier1Request, job.id, callback)
            } catch (e1: Throwable) {
                if (isCancelled()) throw InterruptedException("İndirme iptal edildi")
                val msg1 = e1.message.orEmpty()
                val kind1 = FfmpegArgs.classifyFailure(msg1)
                Log.w(TAG, "Tier 1 failed for ${job.id} ($kind1): ${FfmpegArgs.diagnosticTail(msg1)}")

                if (kind1 == FailureKind.PERMANENT) {
                    throw e1
                }

                // Salvage check BEFORE wiping workDir: ONLY on postprocess failures (Fixup/Merge),
                // never on network/audio failures (which could leave video-only or partial streams).
                val candidateFiles = resolveOutputFiles(workDir, cookiesFile)
                if (kind1 == FailureKind.POSTPROCESS && candidateFiles.isNotEmpty()) {
                    Log.i(
                        TAG,
                        "Salvaging ${candidateFiles.size} file(s) after Tier 1 POSTPROCESS failure"
                    )
                    salvagedFiles = salvageOrRemuxOutputs(
                        files = candidateFiles,
                        workDir = workDir,
                        job = job,
                        isCancelled = isCancelled,
                        onProgress = onProgress
                    )
                }

                if (salvagedFiles.isNullOrEmpty()) {
                    // Clean partial temp fragments (keep cookiesFile intact!)
                    cleanWorkDirKeepingCookies(workDir, cookiesFile)

                    when {
                        // Fallback A: aria2c explicitly failed -> retry with native yt-dlp
                        useAria2c && kind1 == FailureKind.ARIA2 -> {
                            Log.w(TAG, "aria2c failed for ${job.id}, falling back to native yt-dlp")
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
                                isHls = isHls,
                                isDash = isDash,
                                useFfmpegDownloader = false,
                                concurrency = 4,
                                supportsExtensionPicky = supportsExtensionPicky
                            )
                            try {
                                YoutubeDL.getInstance().execute(nativeReq, job.id, callback)
                            } catch (e2: Throwable) {
                                if (isCancelled()) throw InterruptedException("İndirme iptal edildi")
                                val kind2 = FfmpegArgs.classifyFailure(e2.message.orEmpty())
                                if (isRawMedia && !isHlsOrDash &&
                                    (job.request.mediaType == MediaType.VIDEO || job.request.streamKind == "Ses") &&
                                    kind2 != FailureKind.PERMANENT
                                ) {
                                    cleanWorkDirKeepingCookies(workDir, cookiesFile)
                                    directFallbackFile = runDirectHttpFallback(job, settings, workDir, isCancelled, onProgress)
                                } else {
                                    throw e2
                                }
                            }
                        }

                        // Fallback B (Tier 2 & Tier 3): HLS/DASH -> Hardened FFmpeg downloader -> Sequential yt-dlp (-N 1)
                        isHlsOrDash -> {
                            val tier2Tail = tryTier2AndTier3HlsDash(
                                job = job,
                                settings = settings,
                                workDir = workDir,
                                cookiesFile = cookiesFile,
                                isHls = isHls,
                                isDash = isDash,
                                supportsExtensionPicky = supportsExtensionPicky,
                                tier1Msg = msg1,
                                callback = callback,
                                lastEvent = lastEvent,
                                isCancelled = isCancelled,
                                onProgress = onProgress
                            )
                            if (tier2Tail != null) {
                                salvagedFiles = tier2Tail
                            }
                        }

                        // Fallback C (Tier 3): Direct progressive MP4/WEBM/MP3 -> OkHttp streaming
                        isRawMedia && (job.request.mediaType == MediaType.VIDEO || job.request.streamKind == "Ses") -> {
                            Log.w(TAG, "yt-dlp failed for direct media ${job.id}, trying OkHttp DirectDownloader")
                            directFallbackFile = runDirectHttpFallback(job, settings, workDir, isCancelled, onProgress)
                        }

                        else -> throw e1
                    }
                }
            }

            if (isCancelled()) {
                throw InterruptedException("İndirme iptal edildi")
            }

            val rawOutputs = when {
                directFallbackFile != null && directFallbackFile.exists() -> listOf(directFallbackFile)
                !salvagedFiles.isNullOrEmpty() -> salvagedFiles
                else -> resolveOutputFiles(workDir, cookiesFile)
            }
            if (rawOutputs.isEmpty()) {
                throw IOException("İndirme tamamlandı ancak çıktı dosyası bulunamadı")
            }

            // Ensure any raw MPEG-TS output (from --hls-use-mpegts or disguised segments) is cleanly remuxed
            // to MP4 -> MKV -> raw .ts before exporting to gallery.
            val finalOutputs = if (salvagedFiles != null || directFallbackFile != null) {
                rawOutputs
            } else {
                salvageOrRemuxOutputs(
                    files = rawOutputs,
                    workDir = workDir,
                    job = job,
                    isCancelled = isCancelled,
                    onProgress = onProgress
                ).ifEmpty { rawOutputs }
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

            val exported = mutableListOf<ExportedItemResult>()
            for ((index, file) in finalOutputs.withIndex()) {
                val actualMediaType = SubtitleHelper.detectMediaType(file.name, job.request.mediaType)
                val desiredName = if (finalOutputs.size == 1 && job.request.title.isNotBlank()) {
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

    /**
     * Runs Tier 2 (hardened FFmpeg HLS/DASH downloader) and, if needed, Tier 3 (sequential native
     * yt-dlp with `-N 1`, bypassing FFmpeg's HLS demuxer and CDN parallel-connection throttling).
     * Returns salvaged files if recovered locally, or null when normal output resolution should run.
     */
    private fun tryTier2AndTier3HlsDash(
        job: DownloadJob,
        settings: AppSettings,
        workDir: File,
        cookiesFile: File?,
        isHls: Boolean,
        isDash: Boolean,
        supportsExtensionPicky: Boolean,
        tier1Msg: String,
        callback: (Float, Long, String) -> Unit,
        lastEvent: EngineProgressEvent,
        isCancelled: () -> Boolean,
        onProgress: (EngineProgressEvent) -> Unit
    ): List<File>? {
        Log.w(TAG, "Tier 2: trying hardened FFmpeg downloader for ${job.id}")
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

        val tier2Req = buildRequest(
            job = job,
            settings = settings,
            workDir = workDir,
            cookiesFile = cookiesFile,
            enableAria2c = false,
            isRawMedia = true,
            isHls = isHls,
            isDash = isDash,
            useFfmpegDownloader = true,
            concurrency = 1,
            supportsExtensionPicky = supportsExtensionPicky
        )

        val tier2Error: Throwable = try {
            YoutubeDL.getInstance().execute(tier2Req, job.id, callback)
            return null
        } catch (e2: Throwable) {
            if (isCancelled()) throw InterruptedException("İndirme iptal edildi")
            e2
        }

        val msg2 = tier2Error.message.orEmpty()
        val kind2 = FfmpegArgs.classifyFailure(msg2)
        Log.w(TAG, "Tier 2 failed for ${job.id} ($kind2): ${FfmpegArgs.diagnosticTail(msg2)}")

        // Check if Tier 2 failed only in postprocess before wiping
        val t2Candidates = resolveOutputFiles(workDir, cookiesFile)
        if (kind2 == FailureKind.POSTPROCESS && t2Candidates.isNotEmpty()) {
            val recovered = salvageOrRemuxOutputs(t2Candidates, workDir, job, isCancelled, onProgress)
            if (recovered.isNotEmpty()) return recovered
        }

        if (kind2 == FailureKind.PERMANENT) {
            throw tier2Error
        }

        // Tier 3: sequential native yt-dlp (-N 1), avoiding FFmpeg HLS demuxer and CDN parallel throttling
        cleanWorkDirKeepingCookies(workDir, cookiesFile)
        Log.w(TAG, "Tier 3: trying sequential native yt-dlp (-N 1) for ${job.id}")
        onProgress(
            lastEvent.copy(
                status = JobStatus.DOWNLOADING,
                progress = -1f,
                phaseLabel = "Tek kanallı güvenli akışa geçiliyor…",
                speedText = "",
                etaText = ""
            )
        )
        if (isCancelled()) throw InterruptedException("İndirme iptal edildi")

        val tier3Req = buildRequest(
            job = job,
            settings = settings,
            workDir = workDir,
            cookiesFile = cookiesFile,
            enableAria2c = false,
            isRawMedia = true,
            isHls = isHls,
            isDash = isDash,
            useFfmpegDownloader = false,
            concurrency = 1,
            supportsExtensionPicky = supportsExtensionPicky
        )

        try {
            YoutubeDL.getInstance().execute(tier3Req, job.id, callback)
            return null
        } catch (e3: Throwable) {
            if (isCancelled()) throw InterruptedException("İndirme iptal edildi")
            val msg3 = e3.message.orEmpty()
            val kind3 = FfmpegArgs.classifyFailure(msg3)
            Log.w(TAG, "Tier 3 failed for ${job.id} ($kind3): ${FfmpegArgs.diagnosticTail(msg3)}")

            val t3Candidates = resolveOutputFiles(workDir, cookiesFile)
            if (kind3 == FailureKind.POSTPROCESS && t3Candidates.isNotEmpty()) {
                val recovered = salvageOrRemuxOutputs(t3Candidates, workDir, job, isCancelled, onProgress)
                if (recovered.isNotEmpty()) return recovered
            }

            // Preserve diagnostic tails from all tiers so the root cause is never lost
            val t1Tail = FfmpegArgs.diagnosticTail(tier1Msg, 140)
            val t2Tail = FfmpegArgs.diagnosticTail(msg2, 140)
            val t3Tail = FfmpegArgs.diagnosticTail(msg3, 140)
            val combined = buildList {
                if (t1Tail.isNotBlank()) add("T1: $t1Tail")
                if (t2Tail.isNotBlank() && t2Tail != t1Tail) add("T2: $t2Tail")
                if (t3Tail.isNotBlank() && t3Tail != t2Tail && t3Tail != t1Tail) add("T3: $t3Tail")
            }.joinToString("\n")
            throw IOException(combined.ifBlank { msg2.ifBlank { tier1Msg } }, e3)
        }
    }

    /**
     * Converts finished MPEG-TS files (including disguised PNG/JPEG-prefixed TS streams) or unmerged
     * video+audio pairs into MP4 -> MKV -> raw `.ts` without deleting the source until the output
     * is verified (> 0 bytes and >= 50% of source size).
     */
    private fun salvageOrRemuxOutputs(
        files: List<File>,
        workDir: File,
        job: DownloadJob,
        isCancelled: () -> Boolean,
        onProgress: (EngineProgressEvent) -> Unit
    ): List<File> {
        if (files.isEmpty()) return emptyList()
        if (job.request.mediaType == MediaType.AUDIO) return files

        // Case 1: Separate video + audio files left unmerged after a postprocess failure
        // (including YouTube pairs like .mp4 video + .webm opus audio where both look like VIDEO)
        if (files.size == 2) {
            val explicitVideo = files.firstOrNull { SubtitleHelper.detectMediaType(it.name, MediaType.VIDEO) == MediaType.VIDEO }
            val explicitAudio = files.firstOrNull { SubtitleHelper.detectMediaType(it.name, MediaType.VIDEO) == MediaType.AUDIO }
            val (videoFile, audioFile) = if (explicitVideo != null && explicitAudio != null && explicitVideo != explicitAudio) {
                explicitVideo to explicitAudio
            } else {
                val bySize = files.sortedByDescending { it.length() }
                bySize[0] to bySize[1]
            }
            val merged = tryMergePairLocally(videoFile, audioFile, workDir, job, isCancelled, onProgress)
            if (merged != null) return listOf(merged)
        }

        // Case 2: Inspect each file; remux if MPEG-TS (by bytes or .ts ext)
        val result = mutableListOf<File>()
        for (file in files) {
            if (isCancelled()) throw InterruptedException("İndirme iptal edildi")
            val isTs = file.extension.equals("ts", ignoreCase = true) || FfmpegArgs.isMpegTsFile(file)
            if (!isTs) {
                result.add(file)
                continue
            }

            onProgress(
                EngineProgressEvent(
                    status = JobStatus.MERGING,
                    progress = -1f,
                    phaseLabel = "Video paketi dönüştürülüyor…",
                    speedText = "",
                    etaText = "",
                    downloadedBytes = file.length(),
                    totalBytes = file.length()
                )
            )

            val converted = remuxTsWithFallbacks(file, workDir, job, isCancelled)
            result.add(converted)
        }
        return result
    }

    private fun tryMergePairLocally(
        videoFile: File,
        audioFile: File,
        workDir: File,
        job: DownloadJob,
        isCancelled: () -> Boolean,
        onProgress: (EngineProgressEvent) -> Unit
    ): File? {
        onProgress(
            EngineProgressEvent(
                status = JobStatus.MERGING,
                progress = -1f,
                phaseLabel = "Video ve ses birleştiriliyor…",
                speedText = "",
                etaText = "",
                downloadedBytes = videoFile.length() + audioFile.length(),
                totalBytes = videoFile.length() + audioFile.length()
            )
        )
        val isTsVideo = videoFile.extension.equals("ts", ignoreCase = true) || FfmpegArgs.isMpegTsFile(videoFile)
        val minExpectedBytes = ((videoFile.length() + audioFile.length()) * 0.50).toLong().coerceAtLeast(1L)
        val containers = preferredContainers(job.request.videoContainer)

        for (container in containers) {
            val outFile = File(workDir, "${videoFile.nameWithoutExtension}_merged.${container.key}")
            if (outFile.exists()) outFile.delete()
            val run = ffmpegRunner.mergeVideoAudio(
                jobId = job.id,
                videoFile = videoFile,
                audioFile = audioFile,
                output = outFile,
                container = container,
                forceMpegtsVideo = isTsVideo,
                isCancelled = isCancelled
            )
            if (run.isSuccess && outFile.exists() && outFile.length() >= minExpectedBytes) {
                videoFile.delete()
                audioFile.delete()
                return outFile
            }
            outFile.delete()
            Log.w(TAG, "Local merge to ${container.key} failed (code ${run.exitCode}): ${run.outputTail.takeLast(200)}")
        }
        return null
    }

    private fun remuxTsWithFallbacks(
        source: File,
        workDir: File,
        job: DownloadJob,
        isCancelled: () -> Boolean
    ): File {
        val minExpectedBytes = (source.length() * 0.50).toLong().coerceAtLeast(1L)
        val containers = preferredContainers(job.request.videoContainer)

        for (container in containers) {
            val outFile = File(workDir, "${source.nameWithoutExtension}_remux.${container.key}")
            if (outFile.exists()) outFile.delete()
            val run = ffmpegRunner.remux(
                jobId = job.id,
                input = source,
                output = outFile,
                container = container,
                forceMpegts = true,
                isCancelled = isCancelled
            )
            if (run.isSuccess && outFile.exists() && outFile.length() >= minExpectedBytes) {
                source.delete()
                return outFile
            }
            outFile.delete()
            Log.w(TAG, "Local TS->${container.key} remux failed (code ${run.exitCode}): ${run.outputTail.takeLast(200)}")
        }

        // Last resort: keep raw MPEG-TS intact so the user still gets a playable video!
        if (!source.extension.equals("ts", ignoreCase = true)) {
            val rawTs = File(workDir, "${source.nameWithoutExtension}.ts")
            if (source.renameTo(rawTs)) return rawTs
        }
        return source
    }

    private fun preferredContainers(requested: VideoContainer): List<VideoContainer> {
        return when (requested) {
            VideoContainer.MP4 -> listOf(VideoContainer.MP4, VideoContainer.MKV)
            VideoContainer.MKV -> listOf(VideoContainer.MKV, VideoContainer.MP4)
            VideoContainer.WEBM -> listOf(VideoContainer.MKV, VideoContainer.MP4)
        }
    }

    private fun isHlsRequest(job: DownloadJob): Boolean {
        if (job.request.streamKind.equals("HLS", ignoreCase = true)) return true
        val lower = job.request.url.lowercase()
        return lower.contains(".m3u8") ||
            lower.contains("format=m3u8") ||
            lower.contains("/master.txt") ||
            lower.contains("/playlist.txt")
    }

    private fun isDashRequest(job: DownloadJob): Boolean {
        if (job.request.streamKind.equals("DASH", ignoreCase = true)) return true
        return job.request.url.lowercase().contains(".mpd")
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
        isHls: Boolean,
        isDash: Boolean,
        useFfmpegDownloader: Boolean,
        concurrency: Int,
        supportsExtensionPicky: Boolean
    ): YoutubeDLRequest {
        val req = job.request
        val isHlsOrDash = isHls || isDash

        return YoutubeDLRequest(req.url).apply {
            addOption("-o", File(workDir, "%(title).100B [%(id)s].%(ext)s").absolutePath)
            addOption("--no-mtime")
            addOption("--newline")
            addOption("--progress")
            addOption("--progress-template", ProgressParser.PROGRESS_TEMPLATE)
            addOption("--socket-timeout", "25")
            addOption("--retries", "6")
            addOption("--fragment-retries", "10")

            if (isRawMedia) {
                // Prevent site extractors from mis-handling raw CDN .m3u8 / .mp4 URLs
                addOption("--force-generic-extractor")
            }

            if (isHls) {
                // Keep MPEG-TS container during download so we remux cleanly with -f mpegts ourselves
                addOption("--hls-use-mpegts")
                // Never abort the whole download on FixupM3u8 warnings — our local remuxer handles it
                addOption("--fixup", "warn")
                // Always harden FFmpeg input args even in Tier 1 (in case yt-dlp hands off HLS to ffmpeg)
                addOption("--downloader-args", "ffmpeg_i:${FfmpegArgs.hlsInputArgs(supportsExtensionPicky)}")
            } else if (isDash) {
                addOption("--fixup", "warn")
                addOption("--downloader-args", "ffmpeg_i:${FfmpegArgs.dashInputArgs()}")
            }

            if (isHlsOrDash && !useFfmpegDownloader && concurrency > 1) {
                addOption("-N", concurrency.toString())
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
                // Clean, reliable format selection for sniffed HLS/DASH/MP4 streams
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
                val lowerName = it.name.lowercase()
                it.isFile &&
                    it.length() > 0L &&
                    it.extension.lowercase() !in ignoredExts &&
                    !lowerName.contains(".part") &&
                    !lowerName.contains(".temp.") &&
                    (cookiesFile == null || it.absolutePath != cookiesFile.absolutePath)
            }
            ?.sortedBy { it.lastModified() }
            .orEmpty()
    }

    fun cancel(jobId: String): Boolean {
        directDownloader.cancel(jobId)
        ffmpegRunner.cancel(jobId)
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

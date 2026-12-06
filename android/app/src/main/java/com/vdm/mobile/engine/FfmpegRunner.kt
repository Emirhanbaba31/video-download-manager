package com.vdm.mobile.engine

import android.content.Context
import android.util.Log
import com.vdm.mobile.data.VideoContainer
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class FfmpegRunResult(
    val exitCode: Int,
    val outputTail: String
) {
    val isSuccess: Boolean get() = exitCode == 0
}

/**
 * Invokes the bundled youtubedl-android `libffmpeg.so` and `libaria2c.so` directly with the exact
 * `LD_LIBRARY_PATH` extracted by `YoutubeDL` / `FFmpeg` / `Aria2c`.
 */
class FfmpegRunner(private val context: Context) {

    private val activeProcesses = ConcurrentHashMap<String, Process>()

    @Volatile
    private var cachedExtensionPicky: Boolean? = null

    @Volatile
    private var cachedFfmpegVersion: String? = null

    @Volatile
    private var cachedAria2Version: String? = null

    private fun nativeBinary(libName: String): File =
        File(context.applicationInfo.nativeLibraryDir, libName)

    private fun buildLdLibraryPath(): String {
        val packagesDir = File(context.noBackupFilesDir, "youtubedl-android/packages")
        return listOf("python", "ffmpeg", "aria2c")
            .joinToString(":") { File(packagesDir, "$it/usr/lib").absolutePath }
    }

    private fun configureEnv(pb: ProcessBuilder) {
        val env = pb.environment()
        val existingLd = env["LD_LIBRARY_PATH"].orEmpty()
        val vdmLd = buildLdLibraryPath()
        env["LD_LIBRARY_PATH"] = if (existingLd.isNotBlank()) "$vdmLd:$existingLd" else vdmLd
        env["TMPDIR"] = context.cacheDir.absolutePath
        pb.redirectErrorStream(true)
    }

    fun cancel(jobId: String) {
        activeProcesses.remove(jobId)?.destroyForcibly()
    }

    fun ffmpegVersion(): String? {
        cachedFfmpegVersion?.let { return it }
        val bin = nativeBinary("libffmpeg.so")
        if (!bin.exists()) return null
        val line = runQuickCommand(listOf(bin.absolutePath, "-version"), timeoutSec = 8L)
            ?.lineSequence()
            ?.firstOrNull { it.isNotBlank() }
        return FfmpegArgs.parseBinaryVersion(line)?.also { cachedFfmpegVersion = it }
    }

    fun aria2Version(): String? {
        cachedAria2Version?.let { return it }
        val bin = nativeBinary("libaria2c.so")
        if (!bin.exists()) return null
        val line = runQuickCommand(listOf(bin.absolutePath, "--version"), timeoutSec = 8L)
            ?.lineSequence()
            ?.firstOrNull { it.isNotBlank() }
        return FfmpegArgs.parseBinaryVersion(line)?.also { cachedAria2Version = it }
    }

    /**
     * Checks once whether the bundled FFmpeg build supports `-extension_picky` on the HLS demuxer
     * (introduced in FFmpeg 7.1.1+ and defaults to enabled, rejecting disguised .jpg/.png/.txt segments).
     */
    fun supportsExtensionPicky(): Boolean {
        cachedExtensionPicky?.let { return it }
        val bin = nativeBinary("libffmpeg.so")
        if (!bin.exists()) return false
        val help = runQuickCommand(
            listOf(bin.absolutePath, "-hide_banner", "-h", "demuxer=hls"),
            timeoutSec = 10L
        ) ?: return false
        val supported = help.contains("extension_picky", ignoreCase = true)
        cachedExtensionPicky = supported
        Log.i(TAG, "Bundled FFmpeg supports -extension_picky: $supported")
        return supported
    }

    fun remux(
        jobId: String,
        input: File,
        output: File,
        container: VideoContainer,
        forceMpegts: Boolean,
        isCancelled: () -> Boolean
    ): FfmpegRunResult {
        val bin = nativeBinary("libffmpeg.so")
        if (!bin.exists()) {
            return FfmpegRunResult(-1, "libffmpeg.so bulunamadı")
        }
        val cmd = listOf(bin.absolutePath) + FfmpegArgs.remuxArgs(
            inputPath = input.absolutePath,
            outputPath = output.absolutePath,
            container = container,
            forceMpegts = forceMpegts
        )
        return runManaged(jobId, cmd, isCancelled)
    }

    fun mergeVideoAudio(
        jobId: String,
        videoFile: File,
        audioFile: File,
        output: File,
        container: VideoContainer,
        forceMpegtsVideo: Boolean,
        isCancelled: () -> Boolean
    ): FfmpegRunResult {
        val bin = nativeBinary("libffmpeg.so")
        if (!bin.exists()) {
            return FfmpegRunResult(-1, "libffmpeg.so bulunamadı")
        }
        val cmd = listOf(bin.absolutePath) + FfmpegArgs.mergeVideoAudioArgs(
            videoPath = videoFile.absolutePath,
            audioPath = audioFile.absolutePath,
            outputPath = output.absolutePath,
            container = container,
            forceMpegtsVideo = forceMpegtsVideo
        )
        return runManaged(jobId, cmd, isCancelled)
    }

    private fun runManaged(
        jobId: String,
        cmd: List<String>,
        isCancelled: () -> Boolean
    ): FfmpegRunResult {
        if (isCancelled()) throw InterruptedException("İndirme iptal edildi")
        val pb = ProcessBuilder(cmd)
        configureEnv(pb)
        val process = try {
            pb.start()
        } catch (e: Throwable) {
            return FfmpegRunResult(-1, e.localizedMessage ?: "FFmpeg başlatılamadı")
        }
        activeProcesses[jobId] = process
        if (isCancelled()) {
            activeProcesses.remove(jobId)
            process.destroyForcibly()
            throw InterruptedException("İndirme iptal edildi")
        }
        val tailLines = ArrayDeque<String>(24)
        return try {
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    if (isCancelled()) {
                        process.destroyForcibly()
                        throw InterruptedException("İndirme iptal edildi")
                    }
                    if (line.isNotBlank()) {
                        if (tailLines.size >= 20) tailLines.removeFirst()
                        tailLines.addLast(line.trim())
                    }
                    line = reader.readLine()
                }
            }
            val exitCode = process.waitFor()
            if (isCancelled()) throw InterruptedException("İndirme iptal edildi")
            FfmpegRunResult(
                exitCode = exitCode,
                outputTail = tailLines.joinToString("\n")
            )
        } finally {
            activeProcesses.remove(jobId)
            runCatching { process.destroyForcibly() }
        }
    }

    private fun runQuickCommand(cmd: List<String>, timeoutSec: Long): String? {
        return runCatching {
            val pb = ProcessBuilder(cmd)
            configureEnv(pb)
            val proc = pb.start()
            val out = StringBuilder()
            val readerThread = Thread {
                runCatching {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
                        var line = br.readLine()
                        while (line != null && out.length < 32_768) {
                            out.append(line).append('\n')
                            line = br.readLine()
                        }
                    }
                }
            }
            readerThread.start()
            val finished = proc.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
            }
            readerThread.join(1000L)
            out.toString()
        }.onFailure {
            Log.w(TAG, "Quick command failed (${cmd.firstOrNull()}): ${it.message}")
        }.getOrNull()
    }

    companion object {
        private const val TAG = "FfmpegRunner"
    }
}

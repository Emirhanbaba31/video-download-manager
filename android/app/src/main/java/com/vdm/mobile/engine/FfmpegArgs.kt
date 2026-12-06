package com.vdm.mobile.engine

import com.vdm.mobile.data.VideoContainer
import java.io.File

enum class FailureKind {
    PERMANENT,
    POSTPROCESS,
    ARIA2,
    INVALID_DATA,
    NETWORK,
    OTHER
}

/**
 * Pure, Android-free helpers for hardened FFmpeg argument building, MPEG-TS byte sniffing,
 * error classification, and diagnostic stderr extraction.
 */
object FfmpegArgs {

    private const val TS_PACKET_SIZE = 188
    private const val TS_SYNC_BYTE: Byte = 0x47
    private const val TS_REQUIRED_PACKETS = 5
    private const val MAX_SNIFF_BYTES = 64 * 1024

    /**
     * Hardened input arguments passed via yt-dlp `--downloader-args ffmpeg_i:...` for HLS streams.
     * Allows disguised segment extensions (.jpg/.png/.txt/.html), handles FFmpeg 7.1.1+ extension_picky,
     * enables HTTP reconnection & timeouts, and tolerates minor corrupt packets.
     */
    fun hlsInputArgs(supportsExtensionPicky: Boolean): String {
        val parts = mutableListOf(
            "-allowed_extensions", "ALL"
        )
        if (supportsExtensionPicky) {
            parts.add("-extension_picky")
            parts.add("0")
        }
        parts.addAll(
            listOf(
                "-reconnect", "1",
                "-reconnect_streamed", "1",
                "-reconnect_on_network_error", "1",
                "-reconnect_delay_max", "30",
                "-rw_timeout", "30000000",
                "-fflags", "+genpts+discardcorrupt",
                "-err_detect", "ignore_err"
            )
        )
        return parts.joinToString(" ")
    }

    /**
     * Hardened input arguments for DASH streams (no HLS-only demuxer options).
     */
    fun dashInputArgs(): String {
        return listOf(
            "-reconnect", "1",
            "-reconnect_streamed", "1",
            "-reconnect_on_network_error", "1",
            "-reconnect_delay_max", "30",
            "-rw_timeout", "30000000",
            "-fflags", "+genpts+discardcorrupt",
            "-err_detect", "ignore_err"
        ).joinToString(" ")
    }

    /**
     * Builds local remux argument list (excluding the ffmpeg executable itself).
     * Drops incompatible data/timed_id3/subtitle streams before remuxing into MP4/MKV.
     */
    fun remuxArgs(
        inputPath: String,
        outputPath: String,
        container: VideoContainer,
        forceMpegts: Boolean
    ): List<String> {
        val args = mutableListOf(
            "-y",
            "-hide_banner",
            "-loglevel", "warning",
            "-fflags", "+genpts+discardcorrupt",
            "-err_detect", "ignore_err"
        )
        if (forceMpegts) {
            args.add("-f")
            args.add("mpegts")
        }
        args.addAll(
            listOf(
                "-i", inputPath,
                "-map", "0:v?",
                "-map", "0:a?",
                "-dn",
                "-sn",
                "-c", "copy"
            )
        )
        if (container == VideoContainer.MP4) {
            args.add("-movflags")
            args.add("+faststart")
        }
        args.add(outputPath)
        return args
    }

    /**
     * Builds local merge argument list for separate video + audio files.
     */
    fun mergeVideoAudioArgs(
        videoPath: String,
        audioPath: String,
        outputPath: String,
        container: VideoContainer,
        forceMpegtsVideo: Boolean = false
    ): List<String> {
        val args = mutableListOf(
            "-y",
            "-hide_banner",
            "-loglevel", "warning",
            "-fflags", "+genpts+discardcorrupt",
            "-err_detect", "ignore_err"
        )
        if (forceMpegtsVideo) {
            args.add("-f")
            args.add("mpegts")
        }
        args.addAll(
            listOf(
                "-i", videoPath,
                "-i", audioPath,
                "-map", "0:v:0",
                "-map", "1:a:0",
                "-dn",
                "-sn",
                "-c", "copy"
            )
        )
        if (container == VideoContainer.MP4) {
            args.add("-movflags")
            args.add("+faststart")
        }
        args.add(outputPath)
        return args
    }

    /**
     * Classifies a yt-dlp / FFmpeg error message so fallback routing never mis-routes FFmpeg
     * failures into aria2c fallback or wipes salvageable postprocess outputs.
     */
    fun classifyFailure(rawMessage: String): FailureKind {
        val msg = rawMessage.trim()
        if (msg.isEmpty()) return FailureKind.OTHER

        if (msg.contains("HTTP Error 401", ignoreCase = true) ||
            msg.contains("HTTP Error 403", ignoreCase = true) ||
            msg.contains("HTTP Error 404", ignoreCase = true) ||
            msg.contains("HTTP Error 410", ignoreCase = true) ||
            msg.contains("DRM", ignoreCase = true) ||
            msg.contains("Sign in", ignoreCase = true) ||
            msg.contains("Private video", ignoreCase = true)
        ) {
            return FailureKind.PERMANENT
        }

        if (msg.contains("Postprocessing:", ignoreCase = true) ||
            msg.contains("FixupM3u8", ignoreCase = true) ||
            msg.contains("Fixup", ignoreCase = true) ||
            msg.contains("Conversion failed", ignoreCase = true) ||
            msg.contains("Error opening output", ignoreCase = true)
        ) {
            return FailureKind.POSTPROCESS
        }

        // Only classify as ARIA2 when aria2c itself is explicitly referenced
        if (msg.contains("aria2c", ignoreCase = true)) {
            return FailureKind.ARIA2
        }

        if (msg.contains("exited with code 183", ignoreCase = true) ||
            msg.contains("Invalid data found when processing input", ignoreCase = true) ||
            msg.contains("allowed_extensions", ignoreCase = true) ||
            msg.contains("extension_picky", ignoreCase = true)
        ) {
            return FailureKind.INVALID_DATA
        }

        if (msg.contains("timed out", ignoreCase = true) ||
            msg.contains("Connection reset", ignoreCase = true) ||
            msg.contains("Unable to resolve host", ignoreCase = true) ||
            msg.contains("Temporary failure", ignoreCase = true) ||
            msg.contains("HTTP Error 429", ignoreCase = true) ||
            msg.contains("HTTP Error 5", ignoreCase = true) ||
            msg.contains("Remote end closed", ignoreCase = true)
        ) {
            return FailureKind.NETWORK
        }

        return FailureKind.OTHER
    }

    /**
     * Extracts the most informative FFmpeg / yt-dlp error lines (including `[hls @ ...]` and
     * `Invalid data found...`), rather than losing everything after the first `ERROR:` line.
     */
    fun diagnosticTail(rawMessage: String, maxChars: Int = 280): String {
        val lines = rawMessage
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (lines.isEmpty()) return ""

        val interesting = lines.filter { line ->
            line.contains("ERROR:", ignoreCase = true) ||
                line.contains("[hls @", ignoreCase = true) ||
                line.contains("[mpegts @", ignoreCase = true) ||
                line.contains("[mp4 @", ignoreCase = true) ||
                line.contains("[mov,mp4", ignoreCase = true) ||
                line.contains("[https @", ignoreCase = true) ||
                line.contains("Invalid data", ignoreCase = true) ||
                line.contains("not in allowed_extensions", ignoreCase = true) ||
                line.contains("Conversion failed", ignoreCase = true) ||
                line.contains("ffmpeg exited", ignoreCase = true) ||
                line.contains("HTTP Error", ignoreCase = true)
        }

        val picked = (if (interesting.isNotEmpty()) interesting.takeLast(4) else lines.takeLast(3))
            .distinct()
            .joinToString(" | ")

        return if (picked.length <= maxChars) picked else picked.takeLast(maxChars)
    }

    /**
     * Sniffs whether a byte buffer contains MPEG-TS packets (sync byte 0x47 repeating across 5
     * consecutive 188-byte strides), even when disguised behind a prepended PNG/JPEG/GIF/junk header
     * up to 64 KB. Rejects ISO BMFF (`ftyp` / `styp` MP4/fMP4) and Matroska/WebM EBML containers.
     */
    fun isMpegTsBytes(bytes: ByteArray, length: Int = bytes.size): Boolean {
        val len = length.coerceAtMost(bytes.size)
        val requiredSpan = TS_PACKET_SIZE * (TS_REQUIRED_PACKETS - 1)
        if (len < requiredSpan + 1) return false

        // Reject valid ISO BMFF (MP4 / fMP4: bytes 4..7 == "ftyp" or "styp")
        if (len >= 8 &&
            (bytes[4] == 'f'.code.toByte() || bytes[4] == 's'.code.toByte()) &&
            bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() &&
            bytes[7] == 'p'.code.toByte()
        ) {
            return false
        }

        // Reject Matroska / WebM EBML header (0x1A 0x45 0xDF 0xA3)
        if (len >= 4 &&
            bytes[0] == 0x1A.toByte() &&
            bytes[1] == 0x45.toByte() &&
            bytes[2] == 0xDF.toByte() &&
            bytes[3] == 0xA3.toByte()
        ) {
            return false
        }

        val maxStart = (len - requiredSpan - 1).coerceAtMost(MAX_SNIFF_BYTES)
        for (i in 0..maxStart) {
            if (bytes[i] != TS_SYNC_BYTE) continue
            var matched = true
            for (p in 1 until TS_REQUIRED_PACKETS) {
                if (bytes[i + TS_PACKET_SIZE * p] != TS_SYNC_BYTE) {
                    matched = false
                    break
                }
            }
            if (matched) return true
        }
        return false
    }

    /**
     * Reads up to 64 KB from [file] and returns true if it contains MPEG-TS stream packets.
     */
    fun isMpegTsFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < TS_PACKET_SIZE * TS_REQUIRED_PACKETS) return false
        return runCatching {
            val buf = ByteArray(MAX_SNIFF_BYTES)
            val read = file.inputStream().use { input ->
                var total = 0
                while (total < buf.size) {
                    val n = input.read(buf, total, buf.size - total)
                    if (n <= 0) break
                    total += n
                }
                total
            }
            isMpegTsBytes(buf, read)
        }.getOrDefault(false)
    }

    /**
     * Parses a short version string from `ffmpeg -version` or `aria2c --version` first line.
     */
    fun parseBinaryVersion(firstLine: String?): String? {
        if (firstLine.isNullOrBlank()) return null
        val trimmed = firstLine.trim()
        // e.g. "ffmpeg version 7.1.1 Copyright ..." -> "7.1.1"
        val ffmpegMatch = Regex("""ffmpeg\s+version\s+(\S+)""", RegexOption.IGNORE_CASE).find(trimmed)
        if (ffmpegMatch != null) return ffmpegMatch.groupValues[1]
        // e.g. "aria2 version 1.37.0" -> "1.37.0"
        val ariaMatch = Regex("""aria2\s+version\s+(\S+)""", RegexOption.IGNORE_CASE).find(trimmed)
        if (ariaMatch != null) return ariaMatch.groupValues[1]
        return trimmed.take(32)
    }
}

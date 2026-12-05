package com.vdm.mobile.engine

import com.vdm.mobile.data.JobStatus
import java.util.Locale
import kotlin.math.roundToInt

data class ParsedProgress(
    val status: JobStatus? = null,
    val progress: Float? = null, // 0f..1f, or -1f for indeterminate
    val phaseLabel: String? = null,
    val speedText: String? = null,
    val etaText: String? = null,
    val downloadedBytes: Long? = null,
    val totalBytes: Long? = null,
    val finalFilePath: String? = null
)

object ProgressParser {

    const val TEMPLATE_PREFIX = "VDM|"
    const val PROGRESS_TEMPLATE =
        "download:VDM|%(progress.downloaded_bytes)s|%(progress.total_bytes)s|%(progress.total_bytes_estimate)s|%(progress.speed)s|%(progress.eta)s"

    private val URL_REGEX = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val ARIA2_REGEX = Regex(
        """\[#[0-9a-fA-F]+\s+[^\]]*?\((\d{1,3})%\)(?:[^\]]*?DL:([^\s\]]+))?(?:[^\]]*?ETA:([^\s\]]+))?[^\]]*]"""
    )
    private val YTDLP_PCT_REGEX = Regex(
        """\[download]\s+(\d+(?:\.\d+)?)%(?:.*?at\s+([^\s]+/s))?(?:.*?ETA\s+([0-9:]+))?"""
    )
    private val PLAYLIST_ITEM_REGEX = Regex(
        """Downloading\s+item\s+(\d+)\s+of\s+(\d+)""",
        RegexOption.IGNORE_CASE
    )

    fun extractFirstUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val match = URL_REGEX.find(raw) ?: return null
        return match.value.trimEnd('.', ',', ')', ']', ';', '!', '?')
    }

    fun parseLine(line: String, expectedWorkDir: String? = null): ParsedProgress? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null

        // 1. Custom VDM progress template: VDM|downloaded|total|estimate|speed|eta
        if (trimmed.startsWith(TEMPLATE_PREFIX)) {
            val parts = trimmed.split('|')
            if (parts.size >= 6) {
                val downloaded = parseLongOrNull(parts[1]) ?: 0L
                val total = parseLongOrNull(parts[2]) ?: parseLongOrNull(parts[3]) ?: 0L
                val speedBps = parseDoubleOrNull(parts[4])
                val etaSec = parseLongOrNull(parts[5])
                val ratio = if (total > 0L) {
                    (downloaded.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)
                } else {
                    -1f
                }
                return ParsedProgress(
                    status = JobStatus.DOWNLOADING,
                    progress = ratio,
                    phaseLabel = "İndiriliyor",
                    speedText = speedBps?.let { formatSpeed(it) } ?: "",
                    etaText = etaSec?.let { formatEta(it) } ?: "",
                    downloadedBytes = downloaded,
                    totalBytes = total
                )
            }
        }

        // 2. aria2c output: [#1a2b3c 12MiB/100MiB(12%) CN:4 DL:5.4MiB ETA:15s]
        val ariaMatch = ARIA2_REGEX.find(trimmed)
        if (ariaMatch != null) {
            val pct = ariaMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 100) ?: 0
            val dlSpeed = ariaMatch.groupValues.getOrNull(2).orEmpty()
            val eta = ariaMatch.groupValues.getOrNull(3).orEmpty()
            return ParsedProgress(
                status = JobStatus.DOWNLOADING,
                progress = pct / 100f,
                phaseLabel = "İndiriliyor (aria2c)",
                speedText = if (dlSpeed.isNotBlank()) "$dlSpeed/s" else "",
                etaText = eta
            )
        }

        // 3. Playlist item counter
        val plMatch = PLAYLIST_ITEM_REGEX.find(trimmed)
        if (plMatch != null) {
            val cur = plMatch.groupValues[1]
            val tot = plMatch.groupValues[2]
            return ParsedProgress(
                status = JobStatus.DOWNLOADING,
                phaseLabel = "Liste $cur/$tot indiriliyor"
            )
        }

        // 4. Merging / FFmpeg post-processing stages
        if (trimmed.startsWith("[Merger]") ||
            trimmed.startsWith("[ExtractAudio]") ||
            trimmed.startsWith("[EmbedThumbnail]") ||
            trimmed.startsWith("[Metadata]") ||
            trimmed.startsWith("[EmbedSubtitle]") ||
            trimmed.startsWith("[Fixup")
        ) {
            val label = when {
                trimmed.startsWith("[ExtractAudio]") -> "Ses dönüştürülüyor"
                trimmed.startsWith("[EmbedThumbnail]") -> "Kapak gömülüyor"
                trimmed.startsWith("[EmbedSubtitle]") -> "Altyazı gömülüyor"
                trimmed.startsWith("[Metadata]") -> "Metadata yazılıyor"
                else -> "Video ve ses birleştiriliyor"
            }
            return ParsedProgress(
                status = JobStatus.MERGING,
                progress = -1f,
                phaseLabel = label,
                speedText = "",
                etaText = ""
            )
        }

        // 5. Standard yt-dlp fallback percentage line
        val stdMatch = YTDLP_PCT_REGEX.find(trimmed)
        if (stdMatch != null) {
            val pct = stdMatch.groupValues[1].toFloatOrNull()?.coerceIn(0f, 100f) ?: 0f
            val spd = stdMatch.groupValues.getOrNull(2).orEmpty()
            val eta = stdMatch.groupValues.getOrNull(3).orEmpty()
            return ParsedProgress(
                status = JobStatus.DOWNLOADING,
                progress = pct / 100f,
                phaseLabel = "İndiriliyor",
                speedText = spd,
                etaText = eta
            )
        }

        // 6. --print after_move:filepath line
        if (!expectedWorkDir.isNullOrBlank() && trimmed.startsWith(expectedWorkDir)) {
            return ParsedProgress(finalFilePath = trimmed)
        }

        return null
    }

    private fun parseLongOrNull(raw: String): Long? {
        val cleaned = raw.trim()
        if (cleaned.isEmpty() || cleaned.equals("NA", true) || cleaned.equals("None", true)) {
            return null
        }
        return cleaned.toLongOrNull() ?: cleaned.toDoubleOrNull()?.toLong()
    }

    private fun parseDoubleOrNull(raw: String): Double? {
        val cleaned = raw.trim()
        if (cleaned.isEmpty() || cleaned.equals("NA", true) || cleaned.equals("None", true)) {
            return null
        }
        return cleaned.toDoubleOrNull()
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        if (kb < 1.0) return "$bytes B"
        val mb = kb / 1024.0
        if (mb < 1.0) return String.format(Locale.US, "%.1f KB", kb)
        val gb = mb / 1024.0
        if (gb < 1.0) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatSpeed(bytesPerSec: Double): String {
        if (bytesPerSec <= 0.0) return ""
        val kb = bytesPerSec / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB/s", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.1f MB/s", mb)
    }

    fun formatEta(seconds: Long): String {
        if (seconds < 0L) return ""
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return when {
            h > 0 -> String.format(Locale.US, "%d:%02d:%02d", h, m, s)
            else -> String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    fun formatDuration(seconds: Long): String {
        if (seconds <= 0L) return ""
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%d:%02d", m, s)
        }
    }

    fun sanitizeFileName(name: String, maxLen: Int = 110): String {
        val cleaned = name
            .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('.')
        val safe = if (cleaned.isEmpty()) "VDM_Media" else cleaned
        return if (safe.length > maxLen) safe.take(maxLen).trim() else safe
    }

    fun percentInt(progress: Float): Int = (progress.coerceIn(0f, 1f) * 100f).roundToInt()
}

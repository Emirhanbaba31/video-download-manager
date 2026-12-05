package com.vdm.mobile.engine

import android.content.Context
import android.net.Uri
import com.vdm.mobile.data.MediaType
import com.vdm.mobile.data.SubtitleTrack
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Handles sidecar subtitle detection/persistence (.vtt, .srt, .ass, .ttml)
 * and accurate audio-vs-video classification for exported media files.
 */
object SubtitleHelper {

    val SUBTITLE_EXTS = setOf("vtt", "srt", "ass", "ssa", "ttml")
    val AUDIO_ONLY_EXTS = setOf("mp3", "m4a", "opus", "ogg", "oga", "aac", "flac", "wav", "weba")
    val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "m4v", "avi", "3gp")

    private val LANGUAGE_NAMES = mapOf(
        "tr" to "Türkçe",
        "en" to "İngilizce",
        "de" to "Almanca",
        "fr" to "Fransızca",
        "es" to "İspanyolca",
        "it" to "İtalyanca",
        "ar" to "Arapça",
        "ru" to "Rusça",
        "ja" to "Japonca",
        "ko" to "Korece",
        "zh" to "Çince",
        "pt" to "Portekizce",
        "nl" to "Felemenkçe",
        "az" to "Azerbaycanca"
    )

    fun subtitleMimeTypeFor(fileNameOrExt: String): String {
        val ext = fileNameOrExt.substringAfterLast('.', fileNameOrExt).lowercase(Locale.US)
        return when (ext) {
            "vtt" -> "text/vtt"
            "srt" -> "application/x-subrip"
            "ass", "ssa" -> "text/x-ssa"
            "ttml", "xml" -> "application/ttml+xml"
            else -> "text/vtt"
        }
    }

    fun detectMediaType(fileName: String, fallback: MediaType): MediaType {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return when {
            ext in AUDIO_ONLY_EXTS -> MediaType.AUDIO
            ext in VIDEO_EXTS -> MediaType.VIDEO
            else -> fallback
        }
    }

    /**
     * Extracts human-readable label and BCP-47 language tag from yt-dlp subtitle filenames
     * such as "Movie Title [abc123].tr.vtt" or "clip.en-orig.srt".
     */
    fun parseSubtitleMeta(fileName: String): Pair<String, String> {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        val withoutExt = fileName.substringBeforeLast('.', fileName)
        val candidateTag = withoutExt.substringAfterLast('.', "")
            .trim()
            .lowercase(Locale.US)

        val baseLang = candidateTag.substringBefore('-').substringBefore('_')
        val isLangTag = baseLang.length in 2..3 && baseLang.all { it in 'a'..'z' }

        if (isLangTag) {
            val niceName = LANGUAGE_NAMES[baseLang] ?: baseLang.uppercase(Locale.US)
            val suffix = if (candidateTag.contains("orig")) " (Orijinal)" else ""
            return "$niceName$suffix • ${ext.uppercase(Locale.US)}" to baseLang
        }

        val cleanBase = withoutExt.takeLast(28).ifBlank { "Altyazı" }
        return "$cleanBase (${ext.uppercase(Locale.US)})" to ""
    }

    /**
     * Copies any sidecar subtitle files produced inside workDir into app-private storage
     * so they survive workDir cleanup and remain attachable in Media3 ExoPlayer.
     */
    fun persistWorkDirSubtitles(
        context: Context,
        jobId: String,
        workDir: File
    ): List<SubtitleTrack> {
        val subFiles = workDir.listFiles()
            ?.filter { it.isFile && it.length() > 0L && it.extension.lowercase(Locale.US) in SUBTITLE_EXTS }
            ?.sortedBy { it.name }
            .orEmpty()
        if (subFiles.isEmpty()) return emptyList()

        val destDir = File(context.noBackupFilesDir, "subtitles/$jobId").apply { mkdirs() }
        return subFiles.mapNotNull { src ->
            runCatching {
                val safeName = ProgressParser.sanitizeFileName(src.nameWithoutExtension, maxLen = 80) +
                    "." + src.extension.lowercase(Locale.US)
                val dest = File(destDir, safeName)
                src.copyTo(dest, overwrite = true)
                val (label, lang) = parseSubtitleMeta(src.name)
                SubtitleTrack(
                    id = UUID.randomUUID().toString().take(10),
                    label = label,
                    language = lang,
                    mimeType = subtitleMimeTypeFor(src.extension),
                    uri = Uri.fromFile(dest).toString(),
                    isManagedInternal = true
                )
            }.getOrNull()
        }
    }

    fun deleteManagedSubtitles(tracks: List<SubtitleTrack>) {
        tracks.filter { it.isManagedInternal }.forEach { track ->
            runCatching {
                val uri = Uri.parse(track.uri)
                if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                    val f = File(uri.path!!)
                    f.delete()
                    f.parentFile?.takeIf { it.isDirectory && it.listFiles().isNullOrEmpty() }?.delete()
                }
            }
        }
    }
}

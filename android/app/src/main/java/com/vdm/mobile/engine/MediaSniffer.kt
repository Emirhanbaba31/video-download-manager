package com.vdm.mobile.engine

import com.vdm.mobile.data.DetectedMedia
import java.net.URI

/**
 * Passive media stream detector ported from VDM's desktop Chrome extension (extension/background.js).
 * Observes standard media URLs (.m3u8, .mpd, .mp4, .webm, .mp3, .m4a, CDN HLS/MP4 endpoints)
 * loaded by a visible WebView while filtering out short segments (.ts, .m4s) and ad/tracker requests.
 */
object MediaSniffer {

    private val VIDEO_EXTS = setOf("mp4", "webm", "mov", "mkv", "m4v")
    private val AUDIO_EXTS = setOf("mp3", "m4a", "opus", "flac", "ogg", "wav")
    private val IGNORED_EXTS = setOf(
        "ts", "m4s", "m4f", "aac", "vtt", "srt", "key",
        "jpg", "jpeg", "png", "webp", "gif", "svg",
        "css", "js", "woff", "woff2", "ico", "json", "html", "htm"
    )

    private val AD_HOST_MARKERS = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googletagmanager.com",
        "google-analytics.com",
        "adservice.",
        "adsystem.",
        "popads.",
        "exoclick.",
        "trafficjunky.",
        "juicyads.",
        "propellerads.",
        "mc.yandex.ru"
    )

    private val SEGMENT_PATH_MARKERS = listOf(
        "/seg-",
        "/segment",
        "/chunk",
        "/fragment",
        "-frag",
        "init.mp4",
        "preview.mp4",
        "thumb.mp4",
        "sprite"
    )

    private val MASTER_HINTS = listOf("master", "index", "playlist", "manifest", "hls", "auto")

    fun inspectUrl(
        rawUrl: String,
        contentType: String? = null,
        pageTitle: String = "",
        referer: String = "",
        userAgent: String = "",
        cookieHeader: String = ""
    ): DetectedMedia? {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }

        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val host = uri.host?.lowercase().orEmpty()
        if (host.isEmpty()) return null
        if (AD_HOST_MARKERS.any { host.contains(it) }) return null

        val path = uri.rawPath?.lowercase().orEmpty()
        val query = uri.rawQuery?.lowercase().orEmpty()
        val ext = extractExtension(path)

        if (ext in IGNORED_EXTS) return null
        if (SEGMENT_PATH_MARKERS.any { path.contains(it) }) return null

        // Ignore DASH/YouTube small sequence chunks (sq=) or explicit small byte-range segments
        if (query.contains("sq=")) return null

        val mime = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        val kind = classify(ext, mime, host, path, query) ?: return null

        // For progressive MP4/WEBM/M4A fetched with bytestart/byteend (e.g. Instagram/Facebook CDN),
        // strip byte-range query parameters so yt-dlp/downloader fetches the complete file.
        val normalizedUrl = if (kind == "Video" || kind == "Ses") {
            stripByteRangeParams(trimmed)
        } else {
            trimmed
        }

        val fileName = path.substringAfterLast('/').takeIf { it.isNotBlank() } ?: "$kind akışı"
        val isMaster = (kind == "HLS" || kind == "DASH") &&
            MASTER_HINTS.any { fileName.contains(it, ignoreCase = true) }

        return DetectedMedia(
            url = normalizedUrl,
            kind = kind,
            pageTitle = pageTitle.trim(),
            host = host,
            displayName = fileName.take(64),
            referer = referer,
            userAgent = userAgent,
            cookieHeader = cookieHeader,
            isMasterPlaylist = isMaster
        )
    }

    fun isStreamUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains(".m3u8") ||
            lower.contains(".mpd") ||
            lower.contains("format=m3u8") ||
            lower.contains("/master.txt") ||
            lower.contains("/playlist.txt")
    }

    fun sanitizeHeaderValue(value: String): String {
        return value.substringBefore('\r').substringBefore('\n').trim()
    }

    internal fun stripByteRangeParams(url: String): String {
        val qIdx = url.indexOf('?')
        if (qIdx < 0) return url
        val base = url.substring(0, qIdx)
        val query = url.substring(qIdx + 1)
        val filtered = query.split('&').filter { part ->
            val key = part.substringBefore('=').lowercase()
            key != "bytestart" && key != "byteend" && key != "range"
        }
        return if (filtered.isEmpty()) base else "$base?${filtered.joinToString("&")}"
    }

    private fun extractExtension(pathLower: String): String {
        val seg = pathLower.substringAfterLast('/')
        val dot = seg.lastIndexOf('.')
        if (dot <= 0 || dot == seg.lastIndex) return ""
        return seg.substring(dot + 1)
    }

    private fun classify(
        ext: String,
        mime: String,
        hostLower: String,
        pathLower: String,
        queryLower: String
    ): String? {
        val isHls = ext == "m3u8" ||
            mime == "application/vnd.apple.mpegurl" ||
            mime == "application/x-mpegurl" ||
            queryLower.contains(".m3u8") ||
            queryLower.contains("format=m3u8") ||
            (ext == "txt" && (pathLower.contains("master") || pathLower.contains("playlist") || pathLower.contains("hls")))
        if (isHls) return "HLS"

        val isDash = ext == "mpd" ||
            mime == "application/dash+xml" ||
            queryLower.contains(".mpd")
        if (isDash) return "DASH"

        val isAudio = ext in AUDIO_EXTS || mime.startsWith("audio/")
        if (isAudio) return "Ses"

        val isVideo = ext in VIDEO_EXTS ||
            mime.startsWith("video/") ||
            queryLower.contains("mime_type=video_") ||
            (hostLower.contains("tiktok") && pathLower.contains("/video/tos/"))
        if (isVideo) return "Video"

        if ((pathLower.contains("/hls/") || pathLower.contains("m3u8")) &&
            (pathLower.endsWith("/master") || pathLower.endsWith("/index") || pathLower.endsWith("/playlist"))
        ) {
            return "HLS"
        }

        return null
    }
}

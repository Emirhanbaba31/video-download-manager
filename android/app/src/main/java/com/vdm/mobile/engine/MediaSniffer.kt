package com.vdm.mobile.engine

import com.vdm.mobile.data.DetectedMedia
import java.net.URI

/**
 * Passive media stream detector ported from VDM's desktop Chrome extension and enhanced for
 * multi-frame WebView sniffing (Content-Type, manifest text signatures, Range headers, DRM flags).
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
        "popcash.",
        "exoclick.",
        "trafficjunky.",
        "juicyads.",
        "propellerads.",
        "adsterra.",
        "hilltopads.",
        "clickadu.",
        "monetag.",
        "mc.yandex.ru",
        "bet365",
        "1xbet"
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
    private val HLS_RESOLUTION_REGEX = Regex("""RESOLUTION=\d+x(\d+)""", RegexOption.IGNORE_CASE)

    fun isAdUrl(rawUrl: String): Boolean {
        val host = runCatching { URI(rawUrl).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isEmpty()) return false
        return AD_HOST_MARKERS.any { host.contains(it) }
    }

    fun inspectUrl(
        rawUrl: String,
        contentType: String? = null,
        bodyPrefix: String? = null,
        hasRangeHeader: Boolean = false,
        contentLengthBytes: Long = 0L,
        resolutionHint: String = "",
        pageTitle: String = "",
        referer: String = "",
        origin: String = "",
        userAgent: String = "",
        cookieHeader: String = "",
        isDrmHint: Boolean = false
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
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        val manifestInfo = inspectManifestPrefix(bodyPrefix)

        // Never treat stream segments (.ts, .m4s, video/mp2t, video/iso.segment) as standalone videos
        if (ext in IGNORED_EXTS && manifestInfo == null) return null
        if (mime == "video/mp2t" || mime == "video/iso.segment" || mime == "audio/iso.segment") return null
        if (SEGMENT_PATH_MARKERS.any { path.contains(it) }) return null
        if (query.contains("sq=")) return null

        val kind = manifestInfo?.kind
            ?: classify(ext, mime, host, path, query, hasRangeHeader)
            ?: return null

        // Ignore tiny non-manifest files (e.g. 2KB placeholder MP4 icons) when size is explicitly known
        if ((kind == "Video" || kind == "Ses") && contentLengthBytes in 1L until 65_536L) {
            return null
        }

        val normalizedUrl = if (kind == "Video" || kind == "Ses") {
            stripByteRangeParams(trimmed)
        } else {
            trimmed
        }

        val fileName = path.substringAfterLast('/').takeIf { it.isNotBlank() } ?: "$kind akışı"
        val isMaster = manifestInfo?.isMaster
            ?: ((kind == "HLS" || kind == "DASH") &&
                MASTER_HINTS.any { fileName.contains(it, ignoreCase = true) })

        val resolvedResolution = manifestInfo?.maxResolutionLabel?.ifBlank { resolutionHint }
            ?: resolutionHint
        val isDrm = isDrmHint || (manifestInfo?.isDrm == true)

        return DetectedMedia(
            url = normalizedUrl,
            kind = kind,
            pageTitle = pageTitle.trim(),
            host = host,
            displayName = fileName.take(64),
            referer = referer,
            origin = origin,
            userAgent = userAgent,
            cookieHeader = cookieHeader,
            resolutionLabel = resolvedResolution,
            contentLengthBytes = contentLengthBytes,
            isMasterPlaylist = isMaster,
            isDrmProtected = isDrm
        )
    }

    internal data class ManifestAnalysis(
        val kind: String,
        val isMaster: Boolean,
        val maxResolutionLabel: String,
        val isDrm: Boolean
    )

    internal fun inspectManifestPrefix(bodyPrefix: String?): ManifestAnalysis? {
        if (bodyPrefix.isNullOrBlank()) return null
        val head = bodyPrefix.trimStart()

        if (head.startsWith("#EXTM3U", ignoreCase = true)) {
            val isMaster = head.contains("#EXT-X-STREAM-INF", ignoreCase = true)
            val maxHeight = HLS_RESOLUTION_REGEX.findAll(head)
                .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }
                .maxOrNull()
            val resLabel = maxHeight?.let { "${it}p" }.orEmpty()
            // Standard AES-128 HLS is decryptable by FFmpeg/yt-dlp; SAMPLE-AES / Widevine / FairPlay is DRM
            val isDrm = head.contains("METHOD=SAMPLE-AES", ignoreCase = true) ||
                head.contains("com.widevine.alpha", ignoreCase = true) ||
                head.contains("com.apple.streamingkeydelivery", ignoreCase = true) ||
                head.contains("urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed", ignoreCase = true)
            return ManifestAnalysis(
                kind = "HLS",
                isMaster = isMaster,
                maxResolutionLabel = resLabel,
                isDrm = isDrm
            )
        }

        if (head.contains("<MPD", ignoreCase = true)) {
            val isDrm = head.contains("<ContentProtection", ignoreCase = true) &&
                (head.contains("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed", ignoreCase = true) ||
                    head.contains("9a04f079-9840-4286-ab92-e65be0885f95", ignoreCase = true) ||
                    head.contains("cenc", ignoreCase = true))
            return ManifestAnalysis(
                kind = "DASH",
                isMaster = true,
                maxResolutionLabel = "",
                isDrm = isDrm
            )
        }

        return null
    }

    /**
     * Merges a newly detected media item into the existing list, updating metadata if already present,
     * keeping master playlists prioritized over variant playlists from the same directory.
     */
    fun mergeDetected(existing: List<DetectedMedia>, incoming: DetectedMedia): List<DetectedMedia> {
        val byUrl = existing.associateBy { it.url }.toMutableMap()
        val prev = byUrl[incoming.url]
        val merged = if (prev != null) {
            prev.copy(
                pageTitle = incoming.pageTitle.ifBlank { prev.pageTitle },
                referer = incoming.referer.ifBlank { prev.referer },
                origin = incoming.origin.ifBlank { prev.origin },
                userAgent = incoming.userAgent.ifBlank { prev.userAgent },
                cookieHeader = incoming.cookieHeader.ifBlank { prev.cookieHeader },
                resolutionLabel = incoming.resolutionLabel.ifBlank { prev.resolutionLabel },
                contentLengthBytes = maxOf(incoming.contentLengthBytes, prev.contentLengthBytes),
                isMasterPlaylist = incoming.isMasterPlaylist || prev.isMasterPlaylist,
                isDrmProtected = incoming.isDrmProtected || prev.isDrmProtected
            )
        } else {
            incoming
        }
        byUrl[merged.url] = merged

        // Hide low-level non-master HLS variants when a master playlist exists in the same host+dir
        val all = byUrl.values.toList()
        val masterDirs = all
            .filter { it.kind == "HLS" && it.isMasterPlaylist }
            .map { urlDirKey(it.url) }
            .toSet()

        val filtered = all.filter { item ->
            !(item.kind == "HLS" && !item.isMasterPlaylist && urlDirKey(item.url) in masterDirs)
        }

        return filtered
            .sortedWith(
                compareBy<DetectedMedia> { it.isDrmProtected }
                    .thenByDescending { it.isMasterPlaylist }
                    .thenByDescending { it.kind == "HLS" || it.kind == "DASH" }
                    .thenByDescending { it.resolutionLabel.removeSuffix("p").toIntOrNull() ?: 0 }
                    .thenByDescending { it.contentLengthBytes }
                    .thenByDescending { it.detectedAtMs }
            )
            .take(25)
    }

    fun isStreamUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains(".m3u8") ||
            lower.contains(".mpd") ||
            lower.contains("format=m3u8") ||
            lower.contains("/master.txt") ||
            lower.contains("/playlist.txt")
    }

    fun isRawDirectMediaUrl(url: String): Boolean {
        val path = runCatching { URI(url).rawPath?.lowercase().orEmpty() }.getOrDefault("")
        val ext = extractExtension(path)
        return ext in VIDEO_EXTS || ext in AUDIO_EXTS || isStreamUrl(url)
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

    private fun urlDirKey(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        val dir = uri.rawPath?.substringBeforeLast('/', "").orEmpty()
        return "${uri.host?.lowercase().orEmpty()}$dir"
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
        queryLower: String,
        hasRangeHeader: Boolean
    ): String? {
        val isHls = ext == "m3u8" ||
            mime == "application/vnd.apple.mpegurl" ||
            mime == "application/x-mpegurl" ||
            mime == "audio/mpegurl" ||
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

        // Extensionless progressive media requested with Range: bytes= by <video> element
        if (hasRangeHeader && ext.isEmpty() && !pathLower.endsWith("/")) {
            return "Video"
        }

        return null
    }
}

package com.vdm.mobile.data

import kotlinx.serialization.Serializable

@Serializable
enum class SurfaceMood(val key: String, val label: String) {
    OBSIDIAN("obsidian", "Obsidyen"),
    PORCELAIN("porcelain", "Porselen"),
    MIDNIGHT("midnight", "Derin Gece");

    companion object {
        fun fromKey(key: String?): SurfaceMood =
            entries.firstOrNull { it.key == key } ?: OBSIDIAN
    }
}

@Serializable
enum class AccentTheme(val key: String, val label: String) {
    MERCURY("mercury", "Sıvı Gümüş"),
    COBALT("cobalt", "Safir Cam"),
    ROSE("rose", "Kuvars Gül"),
    SOLAR("solar", "Şampanya"),
    JADE("jade", "Silika Yeşim"),
    IRIS("iris", "Ametist");

    companion object {
        fun fromKey(key: String?): AccentTheme =
            entries.firstOrNull { it.key == key } ?: MERCURY
    }
}

@Serializable
enum class MediaType(val label: String) {
    VIDEO("Video"),
    AUDIO("Ses")
}

@Serializable
enum class VideoQuality(val key: String, val label: String, val maxHeight: Int?) {
    BEST("best", "En İyi", null),
    UHD_2160("2160", "2160p 4K", 2160),
    QHD_1440("1440", "1440p 2K", 1440),
    FHD_1080("1080", "1080p", 1080),
    HD_720("720", "720p", 720),
    SD_480("480", "480p", 480);

    companion object {
        fun fromKey(key: String?): VideoQuality =
            entries.firstOrNull { it.key == key } ?: FHD_1080
    }
}

@Serializable
enum class VideoContainer(val key: String, val label: String) {
    MP4("mp4", "MP4"),
    MKV("mkv", "MKV"),
    WEBM("webm", "WEBM");

    companion object {
        fun fromKey(key: String?): VideoContainer =
            entries.firstOrNull { it.key == key } ?: MP4
    }
}

@Serializable
enum class AudioFormat(val key: String, val label: String) {
    MP3("mp3", "MP3"),
    M4A("m4a", "M4A"),
    OPUS("opus", "OPUS");

    companion object {
        fun fromKey(key: String?): AudioFormat =
            entries.firstOrNull { it.key == key } ?: MP3
    }
}

@Serializable
enum class JobStatus {
    QUEUED,
    ANALYZING,
    DOWNLOADING,
    MERGING,
    EXPORTING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED;

    val isActive: Boolean
        get() = this == QUEUED || this == ANALYZING || this == DOWNLOADING || this == MERGING || this == EXPORTING

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED
}

@Serializable
data class DownloadRequest(
    val url: String,
    val title: String = "",
    val thumbnailUrl: String = "",
    val uploader: String = "",
    val durationSec: Long = 0L,
    val mediaType: MediaType = MediaType.VIDEO,
    val videoQuality: VideoQuality = VideoQuality.FHD_1080,
    val videoContainer: VideoContainer = VideoContainer.MP4,
    val audioFormat: AudioFormat = AudioFormat.MP3,
    val embedSubtitles: Boolean = false,
    val embedMetadata: Boolean = true,
    val useAria2c: Boolean = true,
    val downloadPlaylist: Boolean = false,
    val referer: String = "",
    val origin: String = "",
    val userAgent: String = "",
    val cookieHeader: String = "",
    val isSniffedStream: Boolean = false,
    val streamKind: String = "" // "HLS", "DASH", "Video", "Ses", ""
)

@Serializable
data class DownloadJob(
    val id: String,
    val request: DownloadRequest,
    val status: JobStatus = JobStatus.QUEUED,
    val progress: Float = 0f, // 0f..1f, or -1f for indeterminate
    val phaseLabel: String = "Sırada bekliyor",
    val speedText: String = "",
    val etaText: String = "",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val errorMessage: String? = null,
    val outputUri: String? = null,
    val outputFileName: String? = null,
    val fileSizeBytes: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis(),
    val completedAtMs: Long? = null
)

@Serializable
data class SubtitleTrack(
    val id: String,
    val label: String,
    val language: String = "",
    val mimeType: String,
    val uri: String,
    val isManagedInternal: Boolean = true
)

@Serializable
data class MediaItem(
    val id: String,
    val title: String,
    val uploader: String = "",
    val sourceUrl: String = "",
    val thumbnailUrl: String = "",
    val mediaType: MediaType,
    val extension: String,
    val contentUri: String,
    val relativePath: String = "",
    val fileSizeBytes: Long = 0L,
    val durationSec: Long = 0L,
    val addedAtMs: Long = System.currentTimeMillis(),
    val subtitles: List<SubtitleTrack> = emptyList(),
    val companionAudioCount: Int = 0
)

data class VideoPreview(
    val url: String,
    val title: String,
    val uploader: String,
    val durationSec: Long,
    val thumbnailUrl: String,
    val extractor: String,
    val isPlaylist: Boolean = false,
    val playlistCount: Int = 0,
    val availableHeights: List<Int> = emptyList()
)

data class AppSettings(
    val surfaceMood: SurfaceMood = SurfaceMood.OBSIDIAN,
    val accentTheme: AccentTheme = AccentTheme.MERCURY,
    val defaultMediaType: MediaType = MediaType.VIDEO,
    val defaultVideoQuality: VideoQuality = VideoQuality.FHD_1080,
    val defaultVideoContainer: VideoContainer = VideoContainer.MP4,
    val defaultAudioFormat: AudioFormat = AudioFormat.MP3,
    val embedSubtitles: Boolean = false,
    val embedMetadata: Boolean = true,
    val useAria2c: Boolean = true,
    val wifiOnly: Boolean = false,
    val speedLimitKbps: Int = 0, // 0 = sınırsız
    val ytDlpVersion: String = "",
    val lastUpdateCheckMs: Long = 0L,
    val latestMobileTag: String = ""
)

enum class LibraryFilter(val label: String) {
    ALL("Tümü"),
    VIDEO("Video"),
    AUDIO("Ses")
}

data class DetectedMedia(
    val url: String,
    val kind: String, // "HLS", "DASH", "Video", "Ses"
    val pageTitle: String,
    val host: String,
    val displayName: String,
    val referer: String = "",
    val origin: String = "",
    val userAgent: String = "",
    val cookieHeader: String = "",
    val resolutionLabel: String = "", // e.g. "1080p", "720p"
    val contentLengthBytes: Long = 0L,
    val isMasterPlaylist: Boolean = false,
    val isDrmProtected: Boolean = false,
    val detectedAtMs: Long = System.currentTimeMillis()
)

enum class VdmTab(val label: String) {
    DOWNLOAD("İndir"),
    BROWSER("Tarayıcı"),
    QUEUE("Kuyruk"),
    LIBRARY("Kitaplık"),
    SETTINGS("Ayarlar")
}

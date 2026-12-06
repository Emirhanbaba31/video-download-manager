package com.vdm.mobile.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.vdmDataStore: DataStore<Preferences> by preferencesDataStore(name = "vdm_aether_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val SURFACE_MOOD = stringPreferencesKey("surface_mood")
        val ACCENT_THEME = stringPreferencesKey("accent_theme")
        val DEFAULT_MEDIA_TYPE = stringPreferencesKey("default_media_type")
        val DEFAULT_VIDEO_QUALITY = stringPreferencesKey("default_video_quality")
        val DEFAULT_VIDEO_CONTAINER = stringPreferencesKey("default_video_container")
        val DEFAULT_AUDIO_FORMAT = stringPreferencesKey("default_audio_format")
        val EMBED_SUBTITLES = booleanPreferencesKey("embed_subtitles")
        val EMBED_METADATA = booleanPreferencesKey("embed_metadata")
        val USE_ARIA2C = booleanPreferencesKey("use_aria2c")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val SPEED_LIMIT_KBPS = intPreferencesKey("speed_limit_kbps")
        val YTDLP_VERSION = stringPreferencesKey("ytdlp_version")
        val LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
        val LATEST_MOBILE_TAG = stringPreferencesKey("latest_mobile_tag")
    }

    val settingsFlow: Flow<AppSettings> = context.vdmDataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs ->
            AppSettings(
                surfaceMood = SurfaceMood.fromKey(prefs[Keys.SURFACE_MOOD]),
                accentTheme = AccentTheme.fromKey(prefs[Keys.ACCENT_THEME]),
                defaultMediaType = if (prefs[Keys.DEFAULT_MEDIA_TYPE] == MediaType.AUDIO.name) {
                    MediaType.AUDIO
                } else {
                    MediaType.VIDEO
                },
                defaultVideoQuality = VideoQuality.fromKey(prefs[Keys.DEFAULT_VIDEO_QUALITY]),
                defaultVideoContainer = VideoContainer.fromKey(prefs[Keys.DEFAULT_VIDEO_CONTAINER]),
                defaultAudioFormat = AudioFormat.fromKey(prefs[Keys.DEFAULT_AUDIO_FORMAT]),
                embedSubtitles = prefs[Keys.EMBED_SUBTITLES] ?: false,
                embedMetadata = prefs[Keys.EMBED_METADATA] ?: true,
                useAria2c = prefs[Keys.USE_ARIA2C] ?: true,
                wifiOnly = prefs[Keys.WIFI_ONLY] ?: false,
                speedLimitKbps = prefs[Keys.SPEED_LIMIT_KBPS] ?: 0,
                ytDlpVersion = prefs[Keys.YTDLP_VERSION] ?: "",
                lastUpdateCheckMs = prefs[Keys.LAST_UPDATE_CHECK_MS] ?: 0L,
                latestMobileTag = prefs[Keys.LATEST_MOBILE_TAG] ?: ""
            )
        }

    suspend fun current(): AppSettings = settingsFlow.first()

    suspend fun setSurfaceMood(mood: SurfaceMood) {
        context.vdmDataStore.edit { it[Keys.SURFACE_MOOD] = mood.key }
    }

    suspend fun setAccentTheme(accent: AccentTheme) {
        context.vdmDataStore.edit { it[Keys.ACCENT_THEME] = accent.key }
    }

    suspend fun setDefaultMediaType(type: MediaType) {
        context.vdmDataStore.edit { it[Keys.DEFAULT_MEDIA_TYPE] = type.name }
    }

    suspend fun setDefaultVideoQuality(quality: VideoQuality) {
        context.vdmDataStore.edit { it[Keys.DEFAULT_VIDEO_QUALITY] = quality.key }
    }

    suspend fun setDefaultVideoContainer(container: VideoContainer) {
        context.vdmDataStore.edit { it[Keys.DEFAULT_VIDEO_CONTAINER] = container.key }
    }

    suspend fun setDefaultAudioFormat(format: AudioFormat) {
        context.vdmDataStore.edit { it[Keys.DEFAULT_AUDIO_FORMAT] = format.key }
    }

    suspend fun setEmbedSubtitles(enabled: Boolean) {
        context.vdmDataStore.edit { it[Keys.EMBED_SUBTITLES] = enabled }
    }

    suspend fun setEmbedMetadata(enabled: Boolean) {
        context.vdmDataStore.edit { it[Keys.EMBED_METADATA] = enabled }
    }

    suspend fun setUseAria2c(enabled: Boolean) {
        context.vdmDataStore.edit { it[Keys.USE_ARIA2C] = enabled }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        context.vdmDataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setSpeedLimitKbps(kbps: Int) {
        context.vdmDataStore.edit { it[Keys.SPEED_LIMIT_KBPS] = kbps.coerceAtLeast(0) }
    }

    suspend fun setYtDlpVersion(version: String) {
        context.vdmDataStore.edit { it[Keys.YTDLP_VERSION] = version }
    }

    suspend fun setUpdateCheckMeta(checkedAtMs: Long, latestTag: String) {
        context.vdmDataStore.edit {
            it[Keys.LAST_UPDATE_CHECK_MS] = checkedAtMs
            it[Keys.LATEST_MOBILE_TAG] = latestTag
        }
    }
}

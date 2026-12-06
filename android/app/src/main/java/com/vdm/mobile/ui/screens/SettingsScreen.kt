package com.vdm.mobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vdm.mobile.BuildConfig
import com.vdm.mobile.data.AccentTheme
import com.vdm.mobile.data.AppSettings
import com.vdm.mobile.data.AudioFormat
import com.vdm.mobile.data.SurfaceMood
import com.vdm.mobile.data.VideoContainer
import com.vdm.mobile.data.VideoQuality
import com.vdm.mobile.engine.ProgressParser
import com.vdm.mobile.service.BundledEngineVersions
import com.vdm.mobile.service.UpdateCenterUiState
import com.vdm.mobile.ui.components.AetherGlassCard
import com.vdm.mobile.ui.components.AetherPillChip
import com.vdm.mobile.ui.components.AetherPrimaryButton
import com.vdm.mobile.ui.theme.LocalAetherColors
import com.vdm.mobile.ui.theme.accentPaletteFor

private val SPEED_LIMIT_OPTIONS = listOf(
    0 to "Sınırsız",
    1024 to "1 MB/s",
    3072 to "3 MB/s",
    5120 to "5 MB/s",
    10240 to "10 MB/s"
)

@Composable
fun SettingsScreen(
    settings: AppSettings,
    hasActiveDownloads: Boolean,
    updateState: UpdateCenterUiState,
    availableAppVersion: String?,
    bundledVersions: BundledEngineVersions,
    onSurfaceMoodChange: (SurfaceMood) -> Unit,
    onAccentThemeChange: (AccentTheme) -> Unit,
    onDefaultQualityChange: (VideoQuality) -> Unit,
    onDefaultContainerChange: (VideoContainer) -> Unit,
    onDefaultAudioFormatChange: (AudioFormat) -> Unit,
    onDefaultEmbedSubtitlesChange: (Boolean) -> Unit,
    onDefaultEmbedMetadataChange: (Boolean) -> Unit,
    onDefaultUseAria2cChange: (Boolean) -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onSpeedLimitChange: (Int) -> Unit,
    onOneTapUpdateClick: () -> Unit
) {
    val c = LocalAetherColors.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 124.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Görünüm & Ayarlar",
                    style = MaterialTheme.typography.headlineMedium,
                    color = c.textPrimary
                )
                Text(
                    text = "VDM Aether Mobile yüzeyleri, varsayılanlar ve çekirdek motor",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary
                )
            }
        }

        // Gallery Surfaces
        item {
            AetherGlassCard(cornerRadius = 22.dp) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        text = "Galeri Yüzeyi",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SurfaceMood.entries.forEach { mood ->
                            val selected = settings.surfaceMood == mood
                            val swatchBg = when (mood) {
                                SurfaceMood.OBSIDIAN -> Color(0xFF07080C)
                                SurfaceMood.PORCELAIN -> Color(0xFFF4F5F8)
                                SurfaceMood.MIDNIGHT -> Color(0xFF050915)
                            }
                            val swatchFg = if (mood == SurfaceMood.PORCELAIN) Color(0xFF0D111C) else Color(0xFFF4F7FD)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(swatchBg)
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) c.accent else c.glassBorder,
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                    .clickable { onSurfaceMoodChange(mood) }
                                    .padding(vertical = 14.dp, horizontal = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = mood.label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = swatchFg
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(2.dp))

                    Text(
                        text = "Optik Cam Vurgusu",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AccentTheme.entries.forEach { accent ->
                            val selected = settings.accentTheme == accent
                            val ap = accentPaletteFor(accent)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onAccentThemeChange(accent) }
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(ap.neon)
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) c.textPrimary else c.glassBorder,
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = ap.onPrimary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    text = accent.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) c.textPrimary else c.textMuted
                                )
                            }
                        }
                    }
                }
            }
        }

        // Download Defaults
        item {
            AetherGlassCard(cornerRadius = 22.dp) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Varsayılan İndirme Ayarları",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary
                    )

                    Text("Video Kalitesi", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VideoQuality.entries.forEach { q ->
                            AetherPillChip(
                                label = q.label,
                                selected = settings.defaultVideoQuality == q,
                                onClick = { onDefaultQualityChange(q) }
                            )
                        }
                    }

                    Text("Video Biçimi", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VideoContainer.entries.forEach { container ->
                            AetherPillChip(
                                label = container.label,
                                selected = settings.defaultVideoContainer == container,
                                onClick = { onDefaultContainerChange(container) }
                            )
                        }
                    }

                    Text("Ses Biçimi", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AudioFormat.entries.forEach { fmt ->
                            AetherPillChip(
                                label = fmt.label,
                                selected = settings.defaultAudioFormat == fmt,
                                onClick = { onDefaultAudioFormatChange(fmt) }
                            )
                        }
                    }
                }
            }
        }

        // Network & Engine Options
        item {
            AetherGlassCard(cornerRadius = 22.dp) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Ağ & Motor",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary
                    )

                    OptionSwitchRow(
                        title = "Yalnızca Wi-Fi üzerinden indir",
                        subtitle = "Mobil veri kullanımını engeller",
                        checked = settings.wifiOnly,
                        onCheckedChange = onWifiOnlyChange
                    )
                    OptionSwitchRow(
                        title = "aria2c hızlandırması (varsayılan)",
                        subtitle = "Paralel parçalı indirme; hata olursa otomatik standart motora geçer",
                        checked = settings.useAria2c,
                        onCheckedChange = onDefaultUseAria2cChange
                    )
                    OptionSwitchRow(
                        title = "Kapak & metadata göm",
                        subtitle = "İndirilen dosyalara başlık ve kapak ekler",
                        checked = settings.embedMetadata,
                        onCheckedChange = onDefaultEmbedMetadataChange
                    )
                    OptionSwitchRow(
                        title = "Altyazıları otomatik göm",
                        subtitle = "Video indirmelerinde Türkçe ve İngilizce altyazı ekler",
                        checked = settings.embedSubtitles,
                        onCheckedChange = onDefaultEmbedSubtitlesChange
                    )

                    Spacer(Modifier.height(4.dp))
                    Text("İndirme Hız Sınırı", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SPEED_LIMIT_OPTIONS.forEach { (kbps, label) ->
                            AetherPillChip(
                                label = label,
                                selected = settings.speedLimitKbps == kbps,
                                onClick = { onSpeedLimitChange(kbps) }
                            )
                        }
                    }
                }
            }
        }

        // Unified One-Tap Update Center
        item {
            AetherGlassCard(cornerRadius = 22.dp) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Güncelleme Merkezi",
                                style = MaterialTheme.typography.titleMedium,
                                color = c.textPrimary
                            )
                            Text(
                                text = "Uygulama ve tüm gömülü motorlar tek dokunuşla güncel tutulur",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary
                            )
                        }
                        if (availableAppVersion != null) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(c.warning.copy(alpha = 0.16f))
                                    .border(1.dp, c.warning.copy(alpha = 0.45f), CircleShape)
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "v$availableAppVersion",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = c.warning
                                )
                            }
                        }
                    }

                    // Component version status rows
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        UpdateComponentRow(
                            label = "VDM Mobile Uygulaması",
                            value = if (availableAppVersion != null) {
                                "v${BuildConfig.VERSION_NAME} → v$availableAppVersion"
                            } else {
                                "v${BuildConfig.VERSION_NAME}"
                            },
                            highlight = availableAppVersion != null
                        )
                        UpdateComponentRow(
                            label = "yt-dlp Çekirdeği",
                            value = "${settings.ytDlpVersion.ifBlank { "Gömülü" }} • Nightly",
                            highlight = false
                        )
                        UpdateComponentRow(
                            label = "FFmpeg & aria2c",
                            value = buildString {
                                val ff = bundledVersions.ffmpegVersion.ifBlank { "Gömülü" }
                                val ar = bundledVersions.aria2Version.ifBlank { "Gömülü" }
                                append("FFmpeg $ff · aria2 $ar (APK ile güncellenir)")
                            },
                            highlight = false
                        )
                    }

                    when (updateState) {
                        is UpdateCenterUiState.UpdatingCore -> {
                            UpdateBusyRow("yt-dlp Nightly çekirdeği güncelleniyor…")
                        }
                        is UpdateCenterUiState.CheckingApp -> {
                            UpdateBusyRow("GitHub üzerinden yeni VDM sürümü kontrol ediliyor…")
                        }
                        is UpdateCenterUiState.DownloadingApk -> {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                val pctText = if (updateState.fraction >= 0f) {
                                    "%${(updateState.fraction * 100f).toInt()}"
                                } else {
                                    "…"
                                }
                                val sizeText = if (updateState.totalBytes > 0L) {
                                    "${ProgressParser.formatBytes(updateState.downloadedBytes)} / ${ProgressParser.formatBytes(updateState.totalBytes)}"
                                } else {
                                    ProgressParser.formatBytes(updateState.downloadedBytes)
                                }
                                Text(
                                    text = "VDM v${updateState.versionName} indiriliyor ($pctText • $sizeText)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.accent
                                )
                                if (updateState.fraction >= 0f) {
                                    LinearProgressIndicator(
                                        progress = { updateState.fraction },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(CircleShape),
                                        color = c.accent,
                                        trackColor = c.glassBorder
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(CircleShape),
                                        color = c.accent,
                                        trackColor = c.glassBorder
                                    )
                                }
                            }
                        }
                        is UpdateCenterUiState.VerifyingApk -> {
                            UpdateBusyRow("VDM v${updateState.versionName} SHA-256 ve imza doğrulanıyor…")
                        }
                        is UpdateCenterUiState.NeedsInstallPermission -> {
                            Text(
                                text = "VDM v${updateState.versionName} doğrulandı. Kurulumu tamamlamak için 'Bilinmeyen uygulamaları yükle' iznini açın; geri döndüğünüzde kurulum otomatik başlar.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.warning
                            )
                        }
                        is UpdateCenterUiState.ReadyToInstall -> {
                            Text(
                                text = "VDM v${updateState.versionName} indirildi ve SHA-256 doğrulandı. Kurulumu başlatmak için dokunun.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.success
                            )
                        }
                        is UpdateCenterUiState.Message -> {
                            Text(
                                text = updateState.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (updateState.isError) c.danger else c.success
                            )
                        }
                        UpdateCenterUiState.Idle -> Unit
                    }

                    if (!updateState.isBusy) {
                        val buttonText = when {
                            hasActiveDownloads -> "Aktif indirme varken güncellenemez"
                            updateState is UpdateCenterUiState.NeedsInstallPermission -> "Kurulum İznini Aç"
                            updateState is UpdateCenterUiState.ReadyToInstall -> "v${updateState.versionName} Kurulumunu Başlat"
                            availableAppVersion != null -> "Tek Tıkla Güncelle (v$availableAppVersion + Motor)"
                            else -> "Tek Tıkla Hepsini Güncelle"
                        }
                        AetherPrimaryButton(
                            text = buttonText,
                            icon = Icons.Rounded.SystemUpdate,
                            enabled = !hasActiveDownloads,
                            onClick = onOneTapUpdateClick
                        )
                    }
                }
            }
        }

        item {
            Text(
                text = "VDM Mobile v${BuildConfig.VERSION_NAME} • %100 Bağımsız Yerel Motor",
                style = MaterialTheme.typography.labelSmall,
                color = c.textMuted,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun UpdateComponentRow(
    label: String,
    value: String,
    highlight: Boolean
) {
    val c = LocalAetherColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.glassFill)
            .border(1.dp, if (highlight) c.warning.copy(alpha = 0.4f) else c.glassBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = c.textPrimary
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlight) c.warning else c.textMuted
        )
    }
}

@Composable
private fun UpdateBusyRow(label: String) {
    val c = LocalAetherColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 6.dp)
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = c.accent
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = c.accent
        )
    }
}

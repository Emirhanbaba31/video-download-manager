package com.vdm.mobile.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.vdm.mobile.data.AudioFormat
import com.vdm.mobile.data.MediaType
import com.vdm.mobile.data.VideoContainer
import com.vdm.mobile.data.VideoPreview
import com.vdm.mobile.data.VideoQuality
import com.vdm.mobile.engine.ProgressParser
import com.vdm.mobile.ui.components.AetherGlassCard
import com.vdm.mobile.ui.components.AetherPillChip
import com.vdm.mobile.ui.components.AetherPrimaryButton
import com.vdm.mobile.ui.theme.LocalAetherColors
import com.vdm.mobile.viewmodel.PreviewUiState

@Composable
fun DownloadScreen(
    urlInput: String,
    clipboardUrl: String?,
    previewState: PreviewUiState,
    mediaType: MediaType,
    videoQuality: VideoQuality,
    videoContainer: VideoContainer,
    audioFormat: AudioFormat,
    embedSubtitles: Boolean,
    embedMetadata: Boolean,
    useAria2c: Boolean,
    downloadPlaylist: Boolean,
    onUrlChange: (String) -> Unit,
    onPasteClick: () -> Unit,
    onApplyClipboard: () -> Unit,
    onAnalyzeClick: () -> Unit,
    onMediaTypeChange: (MediaType) -> Unit,
    onVideoQualityChange: (VideoQuality) -> Unit,
    onVideoContainerChange: (VideoContainer) -> Unit,
    onAudioFormatChange: (AudioFormat) -> Unit,
    onEmbedSubtitlesChange: (Boolean) -> Unit,
    onEmbedMetadataChange: (Boolean) -> Unit,
    onUseAria2cChange: (Boolean) -> Unit,
    onDownloadPlaylistChange: (Boolean) -> Unit,
    onStartDownload: () -> Unit,
    onOpenInBrowser: () -> Unit
) {
    val c = LocalAetherColors.current
    val focusManager = LocalFocusManager.current
    var showAdvanced by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 124.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Airy spatial hero headline
        item {
            Column(modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)) {
                Text(
                    text = "Bağlantıyı yapıştır,\nanında indir.",
                    style = MaterialTheme.typography.headlineMedium,
                    color = c.textPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "YouTube, Instagram, TikTok, X ve 1000+ site — tamamen cihazında.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary
                )
            }
        }

        // Clipboard detection whisper banner
        item {
            AnimatedVisibility(
                visible = clipboardUrl != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                clipboardUrl?.let { clip ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(c.accent.copy(alpha = if (c.isDark) 0.14f else 0.10f))
                            .border(1.dp, c.accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                            .clickable(onClick = onApplyClipboard)
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            tint = c.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Panoda bağlantı algılandı",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = c.accent
                            )
                            Text(
                                text = clip,
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Yapıştır",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = c.accent
                        )
                    }
                }
            }
        }

        // Floating Liquid-Glass Omnibar
        item {
            AetherGlassCard(cornerRadius = 22.dp, strong = true) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = urlInput,
                        onValueChange = onUrlChange,
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.textPrimary),
                        cursorBrush = SolidColor(c.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                onAnalyzeClick()
                            }
                        ),
                        decorationBox = { inner ->
                            Box(modifier = Modifier.padding(vertical = 8.dp)) {
                                if (urlInput.isEmpty()) {
                                    Text(
                                        text = "Video veya müzik bağlantısı yapıştır…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = c.textMuted
                                    )
                                }
                                inner()
                            }
                        }
                    )

                    if (urlInput.isNotEmpty()) {
                        IconButton(onClick = { onUrlChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Temizle",
                                tint = c.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                focusManager.clearFocus()
                                onAnalyzeClick()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Analiz Et",
                                tint = c.accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(c.accent.copy(alpha = if (c.isDark) 0.16f else 0.10f))
                                .clickable(onClick = onPasteClick)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = "Yapıştır",
                                tint = c.accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "Yapıştır",
                                style = MaterialTheme.typography.labelMedium,
                                color = c.accent
                            )
                        }
                    }
                }
            }
        }

        // Preview card (Loading / Loaded / Error)
        item {
            when (previewState) {
                is PreviewUiState.Idle -> Unit
                is PreviewUiState.Loading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = c.accent
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Medya bilgileri çözümleniyor…",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textSecondary
                        )
                    }
                }
                is PreviewUiState.Error -> {
                    AetherGlassCard(cornerRadius = 18.dp) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = previewState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (previewState.suggestBrowser) c.textPrimary else c.danger
                            )
                            if (previewState.suggestBrowser) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(c.accent.copy(alpha = if (c.isDark) 0.18f else 0.12f))
                                        .border(1.dp, c.accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                        .clickable(onClick = onOpenInBrowser)
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Language,
                                        contentDescription = null,
                                        tint = c.accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Dahili Tarayıcıda Aç & Videoyu Algıla",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = c.accent
                                    )
                                }
                            }
                        }
                    }
                }
                is PreviewUiState.Loaded -> {
                    PreviewCard(preview = previewState.preview)
                }
            }
        }

        // Video / Ses segmented switch
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(c.glassFill)
                    .border(1.dp, c.glassBorder, RoundedCornerShape(18.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                MediaType.entries.forEach { type ->
                    val selected = mediaType == type
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) c.accent else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { onMediaTypeChange(type) }
                            .padding(vertical = 11.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (type == MediaType.VIDEO) Icons.Rounded.Videocam else Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = if (selected) c.onAccent else c.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (type == MediaType.VIDEO) "Video" else "Sadece Ses",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (selected) c.onAccent else c.textSecondary
                        )
                    }
                }
            }
        }

        // Quality & container chips
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (mediaType == MediaType.VIDEO) {
                    Text(
                        text = "Çözünürlük",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textSecondary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VideoQuality.entries.forEach { q ->
                            AetherPillChip(
                                label = q.label,
                                selected = videoQuality == q,
                                onClick = { onVideoQualityChange(q) }
                            )
                        }
                    }

                    Text(
                        text = "Biçim",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VideoContainer.entries.forEach { container ->
                            AetherPillChip(
                                label = container.label,
                                selected = videoContainer == container,
                                onClick = { onVideoContainerChange(container) }
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Ses Biçimi",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AudioFormat.entries.forEach { fmt ->
                            AetherPillChip(
                                label = fmt.label,
                                selected = audioFormat == fmt,
                                onClick = { onAudioFormatChange(fmt) }
                            )
                        }
                    }
                }
            }
        }

        // Expandable Advanced Options drawer
        item {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { showAdvanced = !showAdvanced }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = c.textSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Gelişmiş Seçenekler",
                            style = MaterialTheme.typography.titleMedium,
                            color = c.textPrimary
                        )
                    }
                    Icon(
                        imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = c.textSecondary
                    )
                }

                AnimatedVisibility(visible = showAdvanced) {
                    AetherGlassCard(
                        modifier = Modifier.padding(top = 6.dp),
                        cornerRadius = 20.dp
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (mediaType == MediaType.VIDEO) {
                                OptionSwitchRow(
                                    title = "Altyazıları göm (TR / EN)",
                                    subtitle = "Mevcut veya otomatik altyazıları videoya ekler",
                                    checked = embedSubtitles,
                                    onCheckedChange = onEmbedSubtitlesChange
                                )
                            }
                            OptionSwitchRow(
                                title = "Kapak ve metadata göm",
                                subtitle = "Sanatçı, başlık ve küçük resim bilgilerini yazar",
                                checked = embedMetadata,
                                onCheckedChange = onEmbedMetadataChange
                            )
                            OptionSwitchRow(
                                title = "aria2c çoklu hızlandırma",
                                subtitle = "Paralel bağlantılarla indirmeyi hızlandırır",
                                checked = useAria2c,
                                onCheckedChange = onUseAria2cChange
                            )
                            OptionSwitchRow(
                                title = "Oynatma listesini indir",
                                subtitle = "Bağlantı liste içeriyorsa tüm öğeleri sıraya alır",
                                checked = downloadPlaylist,
                                onCheckedChange = onDownloadPlaylistChange
                            )
                        }
                    }
                }
            }
        }

        // Primary CTA button
        item {
            AetherPrimaryButton(
                text = if (mediaType == MediaType.VIDEO) {
                    "İndirmeyi Başlat (${videoQuality.label} ${videoContainer.label})"
                } else {
                    "Sesi İndir (${audioFormat.label})"
                },
                icon = Icons.Rounded.Download,
                enabled = urlInput.isNotBlank(),
                onClick = {
                    focusManager.clearFocus()
                    onStartDownload()
                }
            )
        }
    }
}

@Composable
private fun PreviewCard(preview: VideoPreview) {
    val c = LocalAetherColors.current
    AetherGlassCard(cornerRadius = 22.dp) {
        if (preview.thumbnailUrl.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .background(c.surfaceElevated)
            ) {
                AsyncImage(
                    model = preview.thumbnailUrl,
                    contentDescription = preview.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                val dur = ProgressParser.formatDuration(preview.durationSec)
                if (dur.isNotBlank()) {
                    Text(
                        text = dur,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = androidx.compose.ui.graphics.Color.White,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(androidx.compose.ui.graphics.Color(0xB8000000))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = preview.title,
                style = MaterialTheme.typography.titleMedium,
                color = c.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (preview.uploader.isNotBlank()) {
                    Text(
                        text = preview.uploader,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                if (preview.availableHeights.isNotEmpty()) {
                    val topH = preview.availableHeights.first()
                    Text(
                        text = "• ${topH}p'ye kadar",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.accent
                    )
                }
            }
        }
    }
}

@Composable
internal fun OptionSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val c = LocalAetherColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = c.textPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = c.textMuted
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = c.onAccent,
                checkedTrackColor = c.accent,
                uncheckedThumbColor = c.textSecondary,
                uncheckedTrackColor = c.surfaceElevated
            )
        )
    }
}

package com.vdm.mobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.vdm.mobile.data.LibraryFilter
import com.vdm.mobile.data.MediaItem
import com.vdm.mobile.data.MediaType
import com.vdm.mobile.engine.ProgressParser
import com.vdm.mobile.ui.components.AetherGlassCard
import com.vdm.mobile.ui.components.AetherPillChip
import com.vdm.mobile.ui.theme.LocalAetherColors

@Composable
fun LibraryScreen(
    items: List<MediaItem>,
    filter: LibraryFilter,
    onFilterChange: (LibraryFilter) -> Unit,
    onPlayItem: (MediaItem) -> Unit,
    onShareItem: (MediaItem) -> Unit,
    onDeleteItem: (MediaItem) -> Unit
) {
    val c = LocalAetherColors.current
    var pendingDelete by remember { mutableStateOf<MediaItem?>(null) }

    val filtered = remember(items, filter) {
        when (filter) {
            LibraryFilter.ALL -> items
            LibraryFilter.VIDEO -> items.filter { it.mediaType == MediaType.VIDEO }
            LibraryFilter.AUDIO -> items.filter { it.mediaType == MediaType.AUDIO }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 124.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Prism Deck Kitaplığı",
                    style = MaterialTheme.typography.headlineMedium,
                    color = c.textPrimary
                )
                Text(
                    text = "Movies/VDM ve Music/VDM klasörlerine kaydedilen ${items.size} dosya",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary
                )
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LibraryFilter.entries.forEach { f ->
                    AetherPillChip(
                        label = f.label,
                        selected = filter == f,
                        onClick = { onFilterChange(f) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 72.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VideoLibrary,
                        contentDescription = null,
                        tint = c.textMuted.copy(alpha = 0.55f),
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Henüz medya yok",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "İndirdiğin video ve sesler burada görünür, dahili oynatıcıyla açılır.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                }
            }
        } else {
            items(filtered, key = { it.id }) { item ->
                LibraryItemCard(
                    item = item,
                    onPlay = { onPlayItem(item) },
                    onShare = { onShareItem(item) },
                    onDelete = { pendingDelete = item }
                )
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = c.surfaceElevated,
            titleContentColor = c.textPrimary,
            textContentColor = c.textSecondary,
            title = { Text("Dosyayı sil?") },
            text = { Text("“${target.title}” cihaz depolamasından ve kitaplıktan kalıcı olarak kaldırılacak.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteItem(target)
                        pendingDelete = null
                    }
                ) {
                    Text("Sil", color = c.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Vazgeç", color = c.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun LibraryItemCard(
    item: MediaItem,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val c = LocalAetherColors.current

    AetherGlassCard(
        modifier = Modifier.clickable(onClick = onPlay),
        cornerRadius = 20.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 90.dp, height = 60.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.surfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                if (item.thumbnailUrl.isNotBlank()) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = if (item.mediaType == MediaType.VIDEO) {
                            Icons.Rounded.Videocam
                        } else {
                            Icons.Rounded.MusicNote
                        },
                        contentDescription = null,
                        tint = c.accent,
                        modifier = Modifier.size(26.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color(0x99000000)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Oynat",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }

                val dur = ProgressParser.formatDuration(item.durationSec)
                if (dur.isNotBlank()) {
                    Text(
                        text = dur,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color(0xB8000000))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = c.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                val meta = buildList {
                    add(item.extension.uppercase())
                    if (item.fileSizeBytes > 0) add(ProgressParser.formatBytes(item.fileSizeBytes))
                    if (item.uploader.isNotBlank()) add(item.uploader)
                }.joinToString(" • ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (item.subtitles.isNotEmpty() || item.companionAudioCount > 0) {
                    Spacer(Modifier.height(5.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (item.subtitles.isNotEmpty()) {
                            Text(
                                text = "CC ${item.subtitles.size} Altyazı",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = c.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(c.accent.copy(alpha = 0.14f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        if (item.companionAudioCount > 0) {
                            Text(
                                text = "+ ${item.companionAudioCount} Ses",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = c.success,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(c.success.copy(alpha = 0.14f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            IconButton(onClick = onShare) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = "Paylaş",
                    tint = c.textSecondary,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Sil",
                    tint = c.textMuted,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

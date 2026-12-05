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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.vdm.mobile.data.DownloadJob
import com.vdm.mobile.data.JobStatus
import com.vdm.mobile.data.MediaType
import com.vdm.mobile.engine.ProgressParser
import com.vdm.mobile.ui.components.AetherGlassCard
import com.vdm.mobile.ui.theme.LocalAetherColors

@Composable
fun QueueScreen(
    jobs: List<DownloadJob>,
    onCancelJob: (String) -> Unit,
    onRetryJob: (String) -> Unit,
    onRemoveJob: (String) -> Unit,
    onOpenCompleted: (DownloadJob) -> Unit,
    onClearFinished: () -> Unit
) {
    val c = LocalAetherColors.current
    val hasFinished = jobs.any { it.status.isTerminal }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 124.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "İndirme Kuyruğu",
                        style = MaterialTheme.typography.headlineMedium,
                        color = c.textPrimary
                    )
                    Text(
                        text = "${jobs.count { it.status.isActive }} aktif • ${jobs.size} toplam",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary
                    )
                }

                if (hasFinished) {
                    Text(
                        text = "Temizle",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = c.accent,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onClearFinished)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }

        if (jobs.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 72.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Queue,
                        contentDescription = null,
                        tint = c.textMuted.copy(alpha = 0.55f),
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Kuyruk şimdilik boş",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "İndir sekmesinden veya Paylaş → VDM ile yeni görev ekleyin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                }
            }
        } else {
            items(jobs, key = { it.id }) { job ->
                QueueJobCard(
                    job = job,
                    onCancel = { onCancelJob(job.id) },
                    onRetry = { onRetryJob(job.id) },
                    onRemove = { onRemoveJob(job.id) },
                    onOpen = { onOpenCompleted(job) }
                )
            }
        }
    }
}

@Composable
private fun QueueJobCard(
    job: DownloadJob,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    onOpen: () -> Unit
) {
    val c = LocalAetherColors.current
    val title = job.request.title.ifBlank { job.outputFileName ?: job.request.url }
    val formatTag = if (job.request.mediaType == MediaType.VIDEO) {
        "${job.request.videoQuality.label} • ${job.request.videoContainer.label}"
    } else {
        "Ses • ${job.request.audioFormat.label}"
    }

    AetherGlassCard(cornerRadius = 20.dp) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 64.dp, height = 46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surfaceElevated),
                    contentAlignment = Alignment.Center
                ) {
                    if (job.request.thumbnailUrl.isNotBlank()) {
                        AsyncImage(
                            model = job.request.thumbnailUrl,
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = if (job.request.mediaType == MediaType.VIDEO) {
                                Icons.Rounded.Videocam
                            } else {
                                Icons.Rounded.MusicNote
                            },
                            contentDescription = null,
                            tint = c.textMuted,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = formatTag,
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted
                    )
                }

                when (job.status) {
                    JobStatus.QUEUED, JobStatus.ANALYZING, JobStatus.DOWNLOADING,
                    JobStatus.MERGING, JobStatus.EXPORTING -> {
                        IconButton(onClick = onCancel) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "İptal Et",
                                tint = c.textSecondary
                            )
                        }
                    }
                    JobStatus.COMPLETED -> {
                        IconButton(onClick = onOpen) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Oynat",
                                tint = c.accent
                            )
                        }
                    }
                    JobStatus.FAILED, JobStatus.CANCELLED, JobStatus.PAUSED -> {
                        IconButton(onClick = onRetry) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Tekrar Dene",
                                tint = c.accent
                            )
                        }
                        IconButton(onClick = onRemove) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Sil",
                                tint = c.textMuted
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Progress bar for active jobs
            if (job.status.isActive) {
                if (job.progress >= 0f) {
                    LinearProgressIndicator(
                        progress = { job.progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                        color = c.accent,
                        trackColor = c.surfaceElevated
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                        color = c.accent,
                        trackColor = c.surfaceElevated
                    )
                }
                Spacer(Modifier.height(7.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    when (job.status) {
                        JobStatus.COMPLETED -> {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = c.success,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                        }
                        JobStatus.FAILED -> {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = c.danger,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                        }
                        else -> Unit
                    }

                    val statusLine = when (job.status) {
                        JobStatus.COMPLETED -> {
                            val sizeStr = if (job.fileSizeBytes > 0) " • ${ProgressParser.formatBytes(job.fileSizeBytes)}" else ""
                            "${job.phaseLabel}$sizeStr"
                        }
                        JobStatus.FAILED -> job.errorMessage ?: job.phaseLabel
                        else -> buildList {
                            add(job.phaseLabel)
                            if (job.speedText.isNotBlank()) add(job.speedText)
                            if (job.etaText.isNotBlank()) add("Kalan ${job.etaText}")
                        }.joinToString(" • ")
                    }

                    Text(
                        text = statusLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = when (job.status) {
                            JobStatus.COMPLETED -> c.success
                            JobStatus.FAILED -> c.danger
                            else -> c.textSecondary
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (job.status == JobStatus.DOWNLOADING && job.progress >= 0f) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "%${ProgressParser.percentInt(job.progress)}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = c.accent
                    )
                }
            }
        }
    }
}

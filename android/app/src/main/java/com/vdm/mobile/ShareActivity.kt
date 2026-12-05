package com.vdm.mobile

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.vdm.mobile.data.AppSettings
import com.vdm.mobile.data.AudioFormat
import com.vdm.mobile.data.DownloadRequest
import com.vdm.mobile.data.MediaType
import com.vdm.mobile.data.VideoContainer
import com.vdm.mobile.data.VideoPreview
import com.vdm.mobile.data.VideoQuality
import com.vdm.mobile.engine.ProgressParser
import com.vdm.mobile.ui.components.AetherGlassCard
import com.vdm.mobile.ui.components.AetherPillChip
import com.vdm.mobile.ui.components.AetherPrimaryButton
import com.vdm.mobile.ui.theme.LocalAetherColors
import com.vdm.mobile.ui.theme.VdmAetherTheme

class ShareActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val sharedUrl = extractSharedUrl(intent)
        if (sharedUrl == null) {
            Toast.makeText(this, "Paylaşılan metinde geçerli URL bulunamadı", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val app = application as VdmApplication

        setContent {
            val settings by app.settingsRepository.settingsFlow.collectAsStateWithLifecycle(
                initialValue = AppSettings()
            )
            var mediaType by remember(settings.defaultMediaType) { mutableStateOf(settings.defaultMediaType) }
            var videoQuality by remember(settings.defaultVideoQuality) { mutableStateOf(settings.defaultVideoQuality) }
            var videoContainer by remember(settings.defaultVideoContainer) { mutableStateOf(settings.defaultVideoContainer) }
            var audioFormat by remember(settings.defaultAudioFormat) { mutableStateOf(settings.defaultAudioFormat) }

            var preview by remember { mutableStateOf<VideoPreview?>(null) }
            var loadingPreview by remember { mutableStateOf(true) }

            LaunchedEffect(sharedUrl) {
                loadingPreview = true
                preview = runCatching { app.downloadEngine.fetchInfo(sharedUrl) }.getOrNull()
                loadingPreview = false
            }

            val enqueueAndClose: () -> Unit = {
                val request = DownloadRequest(
                    url = sharedUrl,
                    title = preview?.title.orEmpty(),
                    thumbnailUrl = preview?.thumbnailUrl.orEmpty(),
                    uploader = preview?.uploader.orEmpty(),
                    durationSec = preview?.durationSec ?: 0L,
                    mediaType = mediaType,
                    videoQuality = videoQuality,
                    videoContainer = videoContainer,
                    audioFormat = audioFormat,
                    embedSubtitles = settings.embedSubtitles,
                    embedMetadata = settings.embedMetadata,
                    useAria2c = settings.useAria2c,
                    downloadPlaylist = false
                )
                // Start foreground service via DownloadManager BEFORE calling finish()
                app.downloadManager.enqueue(request)
                Toast.makeText(this, "VDM indirme başlatıldı", Toast.LENGTH_SHORT).show()
                finish()
            }

            val notifLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) {
                enqueueAndClose()
            }

            val legacyStorageLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) {
                    enqueueAndClose()
                } else {
                    Toast.makeText(this, "Depolama izni gerekli", Toast.LENGTH_SHORT).show()
                }
            }

            val triggerDownload: () -> Unit = {
                when {
                    Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.WRITE_EXTERNAL_STORAGE
                        ) != PackageManager.PERMISSION_GRANTED -> {
                        legacyStorageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    }
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED -> {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    else -> enqueueAndClose()
                }
            }

            VdmAetherTheme(
                surfaceMood = settings.surfaceMood,
                accentTheme = settings.accentTheme
            ) {
                val c = LocalAetherColors.current
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { finish() },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    AetherGlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {},
                        cornerRadius = 28.dp,
                        strong = true
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "VDM Hızlı İndirme",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = c.textPrimary
                                )
                                IconButton(onClick = { finish() }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Kapat",
                                        tint = c.textSecondary
                                    )
                                }
                            }

                            // Compact preview or URL
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (preview?.thumbnailUrl?.isNotBlank() == true) {
                                    AsyncImage(
                                        model = preview?.thumbnailUrl,
                                        contentDescription = preview?.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(width = 76.dp, height = 52.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(c.surfaceElevated)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                } else if (loadingPreview) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = c.accent
                                    )
                                    Spacer(Modifier.width(12.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = preview?.title?.ifBlank { sharedUrl } ?: sharedUrl,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = c.textPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sub = buildList {
                                        preview?.uploader?.takeIf { it.isNotBlank() }?.let { add(it) }
                                        val dur = ProgressParser.formatDuration(preview?.durationSec ?: 0L)
                                        if (dur.isNotBlank()) add(dur)
                                    }.joinToString(" • ")
                                    if (sub.isNotBlank()) {
                                        Text(
                                            text = sub,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = c.textMuted
                                        )
                                    }
                                }
                            }

                            // Video / Ses switch
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MediaType.entries.forEach { type ->
                                    val selected = mediaType == type
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (selected) c.accent else c.surfaceElevated)
                                            .clickable { mediaType = type }
                                            .padding(vertical = 10.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = if (type == MediaType.VIDEO) Icons.Rounded.Videocam else Icons.Rounded.MusicNote,
                                            contentDescription = null,
                                            tint = if (selected) c.onAccent else c.textSecondary,
                                            modifier = Modifier.size(17.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (type == MediaType.VIDEO) "Video" else "Ses",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (selected) c.onAccent else c.textSecondary
                                        )
                                    }
                                }
                            }

                            if (mediaType == MediaType.VIDEO) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    VideoQuality.entries.forEach { q ->
                                        AetherPillChip(
                                            label = q.label,
                                            selected = videoQuality == q,
                                            onClick = { videoQuality = q }
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    VideoContainer.entries.forEach { container ->
                                        AetherPillChip(
                                            label = container.label,
                                            selected = videoContainer == container,
                                            onClick = { videoContainer = container }
                                        )
                                    }
                                }
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AudioFormat.entries.forEach { fmt ->
                                        AetherPillChip(
                                            label = fmt.label,
                                            selected = audioFormat == fmt,
                                            onClick = { audioFormat = fmt }
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(2.dp))

                            AetherPrimaryButton(
                                text = if (mediaType == MediaType.VIDEO) {
                                    "İndir (${videoQuality.label} ${videoContainer.label})"
                                } else {
                                    "Sesi İndir (${audioFormat.label})"
                                },
                                icon = Icons.Rounded.Download,
                                onClick = triggerDownload
                            )
                        }
                    }
                }
            }
        }
    }

    private fun extractSharedUrl(intent: Intent?): String? {
        if (intent == null) return null
        val extraText = intent.getStringExtra(Intent.EXTRA_TEXT)
        ProgressParser.extractFirstUrl(extraText)?.let { return it }

        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                val text = clip.getItemAt(i).coerceToText(this)?.toString()
                ProgressParser.extractFirstUrl(text)?.let { return it }
            }
        }
        return null
    }
}

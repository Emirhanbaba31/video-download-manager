package com.vdm.mobile.ui.player

import android.app.Activity
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.vdm.mobile.data.MediaItem
import com.vdm.mobile.data.MediaType
import com.vdm.mobile.engine.ProgressParser
import com.vdm.mobile.service.VdmPlaybackService
import com.vdm.mobile.ui.theme.LocalAetherColors
import kotlinx.coroutines.delay

private val PLAYBACK_SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

@OptIn(UnstableApi::class)
@Composable
fun PrismPlayerScreen(
    item: MediaItem,
    onClose: () -> Unit,
    onShare: (MediaItem) -> Unit,
    onDelete: (MediaItem) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val c = LocalAetherColors.current

    var controller by remember { mutableStateOf<MediaController?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf((item.durationSec * 1000L).coerceAtLeast(0L)) }
    var speedIndex by remember { mutableStateOf(PLAYBACK_SPEEDS.indexOf(1.0f)) }
    var isLandscape by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableFloatStateOf(0f) }

    // Connect to background MediaSessionService (VdmPlaybackService) for seamless background audio
    DisposableEffect(item.contentUri) {
        val token = SessionToken(context, ComponentName(context, VdmPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        var activeController: MediaController? = null
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val dur = activeController?.duration ?: 0L
                if (dur > 0L) durationMs = dur
            }
        }

        future.addListener(
            {
                runCatching {
                    val mc = future.get()
                    activeController = mc
                    controller = mc
                    mc.addListener(listener)

                    val media3Item = Media3Item.Builder()
                        .setUri(Uri.parse(item.contentUri))
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(item.title)
                                .setArtist(item.uploader.ifBlank { "VDM Prism Deck" })
                                .build()
                        )
                        .build()

                    mc.setMediaItem(media3Item)
                    mc.playbackParameters = PlaybackParameters(PLAYBACK_SPEEDS[speedIndex])
                    mc.prepare()
                    mc.play()
                    isPlaying = mc.isPlaying
                }
            },
            ContextCompat.getMainExecutor(context)
        )

        onDispose {
            activeController?.removeListener(listener)
            // Keep audio playing in background if user closes while playing audio; pause video on exit
            if (item.mediaType == MediaType.VIDEO) {
                activeController?.pause()
            }
            MediaController.releaseFuture(future)
            controller = null
            activity?.let { act ->
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                setSystemBarsVisible(act, true)
            }
        }
    }

    // Poll playback position smoothly
    LaunchedEffect(controller, isScrubbing) {
        while (true) {
            val mc = controller
            if (mc != null && !isScrubbing) {
                positionMs = mc.currentPosition.coerceAtLeast(0L)
                val dur = mc.duration
                if (dur > 0L) durationMs = dur
                isPlaying = mc.isPlaying
            }
            delay(250L)
        }
    }

    // Fullscreen orientation & immersive bar handling
    LaunchedEffect(isLandscape) {
        activity?.let { act ->
            act.requestedOrientation = if (isLandscape) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            setSystemBarsVisible(act, !isLandscape)
        }
    }

    BackHandler {
        if (isLandscape) {
            isLandscape = false
        } else {
            onClose()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF040508))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { showControls = !showControls }
    ) {
        if (item.mediaType == MediaType.VIDEO) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { view ->
                    if (view.player !== controller) {
                        view.player = controller
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Audio Prism Deck ambient artwork stage
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                c.accent.copy(alpha = 0.22f),
                                Color(0xFF07080C),
                                Color(0xFF040508)
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 32.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.68f)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(28.dp))
                            .background(Color(0xFF141824)),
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
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = c.accent,
                                modifier = Modifier.size(64.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(22.dp))
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.uploader.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = item.uploader,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFB4C0D6)
                        )
                    }
                }
            }
        }

        // Prism Deck Glass Overlay HUD
        AnimatedVisibility(
            visible = showControls || item.mediaType == MediaType.AUDIO,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xCC000000), Color.Transparent)
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClose) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Geri",
                            tint = Color.White
                        )
                    }
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Prism Deck • ${item.extension.uppercase()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFB8C4DB)
                        )
                    }
                    IconButton(onClick = { onShare(item) }) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Paylaş",
                            tint = Color.White
                        )
                    }
                    IconButton(onClick = {
                        controller?.stop()
                        onDelete(item)
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Sil",
                            tint = Color(0xFFF87171)
                        )
                    }
                }

                // Bottom playback controls
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0xE0000000))
                            )
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 18.dp)
                ) {
                    val safeDuration = durationMs.coerceAtLeast(1L)
                    val currentFraction = if (isScrubbing) {
                        scrubValue
                    } else {
                        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                    }

                    Slider(
                        value = currentFraction,
                        onValueChange = {
                            isScrubbing = true
                            scrubValue = it
                        },
                        onValueChangeFinished = {
                            val targetMs = (scrubValue * safeDuration).toLong()
                            controller?.seekTo(targetMs)
                            positionMs = targetMs
                            isScrubbing = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = c.accent,
                            activeTrackColor = c.accent,
                            inactiveTrackColor = Color(0x44FFFFFF)
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val shownMs = if (isScrubbing) (scrubValue * safeDuration).toLong() else positionMs
                        Text(
                            text = ProgressParser.formatDuration(shownMs / 1000L).ifBlank { "0:00" },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFD6DFEF)
                        )
                        Text(
                            text = ProgressParser.formatDuration(durationMs / 1000L).ifBlank { "0:00" },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFD6DFEF)
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Speed toggle pill (0.5x – 2.0x)
                        val speed = PLAYBACK_SPEEDS[speedIndex]
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color(0x28FFFFFF))
                                .clickable {
                                    speedIndex = (speedIndex + 1) % PLAYBACK_SPEEDS.size
                                    controller?.playbackParameters =
                                        PlaybackParameters(PLAYBACK_SPEEDS[speedIndex])
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = "${speed}x",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White
                            )
                        }

                        // Transport controls: -10s / Play-Pause / +10s
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            IconButton(onClick = {
                                val mc = controller ?: return@IconButton
                                mc.seekTo((mc.currentPosition - 10_000L).coerceAtLeast(0L))
                            }) {
                                Icon(
                                    imageVector = Icons.Rounded.Replay10,
                                    contentDescription = "10 saniye geri",
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(CircleShape)
                                    .background(c.accent)
                                    .clickable {
                                        val mc = controller ?: return@clickable
                                        if (mc.isPlaying) mc.pause() else mc.play()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlaying) "Duraklat" else "Oynat",
                                    tint = c.onAccent,
                                    modifier = Modifier.size(32.dp)
                                )
                            }

                            IconButton(onClick = {
                                val mc = controller ?: return@IconButton
                                val maxDur = mc.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                                mc.seekTo((mc.currentPosition + 10_000L).coerceAtMost(maxDur))
                            }) {
                                Icon(
                                    imageVector = Icons.Rounded.Forward10,
                                    contentDescription = "10 saniye ileri",
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }

                        // Fullscreen / landscape toggle (video only)
                        if (item.mediaType == MediaType.VIDEO) {
                            IconButton(onClick = { isLandscape = !isLandscape }) {
                                Icon(
                                    imageVector = if (isLandscape) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                    contentDescription = "Tam Ekran",
                                    tint = Color.White
                                )
                            }
                        } else {
                            Spacer(Modifier.width(44.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun setSystemBarsVisible(activity: Activity, visible: Boolean) {
    val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
    controller.systemBarsBehavior =
        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    if (visible) {
        controller.show(WindowInsetsCompat.Type.systemBars())
    } else {
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}

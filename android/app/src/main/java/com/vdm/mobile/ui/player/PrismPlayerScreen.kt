package com.vdm.mobile.ui.player

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.provider.OpenableColumns
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.vdm.mobile.data.MediaItem
import com.vdm.mobile.data.MediaType
import com.vdm.mobile.data.SubtitleTrack
import com.vdm.mobile.engine.ProgressParser
import com.vdm.mobile.engine.SubtitleHelper
import com.vdm.mobile.service.VdmPlaybackService
import com.vdm.mobile.ui.theme.LocalAetherColors
import kotlinx.coroutines.delay
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

private val PLAYBACK_SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

private enum class ResizeOption(val mode: Int, val label: String) {
    FIT(AspectRatioFrameLayout.RESIZE_MODE_FIT, "Sığdır"),
    ZOOM(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, "Doldur"),
    FILL(AspectRatioFrameLayout.RESIZE_MODE_FILL, "Genişlet")
}

private enum class OverlayPanel {
    NONE,
    SUBTITLES,
    AUDIO,
    INFO
}

private data class SelectableTrack(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val detail: String,
    val isSelected: Boolean,
    val group: Tracks.Group
)

private data class TechnicalInfo(
    val resolution: String = "",
    val videoCodec: String = "",
    val audioCodec: String = "",
    val audioChannels: String = "",
    val subtitleCount: Int = 0,
    val audioTrackCount: Int = 0
)

@OptIn(UnstableApi::class)
@Composable
fun PrismPlayerScreen(
    item: MediaItem,
    onClose: () -> Unit,
    onShare: (MediaItem) -> Unit,
    onDelete: (MediaItem) -> Unit,
    onAttachSubtitle: (MediaItem, SubtitleTrack) -> Unit,
    onClearSubtitles: (MediaItem) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val configuration = LocalConfiguration.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val c = LocalAetherColors.current

    var controller by remember { mutableStateOf<MediaController?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var retriedWithoutSubs by remember(item.id) { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf((item.durationSec * 1000L).coerceAtLeast(0L)) }
    var speedIndex by remember { mutableIntStateOf(PLAYBACK_SPEEDS.indexOf(1.0f)) }
    var resizeIndex by remember { mutableIntStateOf(0) }
    var isLandscapeRequested by remember { mutableStateOf(false) }
    var isLocked by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }
    var interactionNonce by remember { mutableIntStateOf(0) }
    var activePanel by remember { mutableStateOf(OverlayPanel.NONE) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableFloatStateOf(0f) }

    var subtitleTracks by remember { mutableStateOf<List<SelectableTrack>>(emptyList()) }
    var subtitlesDisabled by remember { mutableStateOf(false) }
    var audioTracks by remember { mutableStateOf<List<SelectableTrack>>(emptyList()) }
    var techInfo by remember { mutableStateOf(TechnicalInfo()) }

    // Transient HUD pill feedback (seek ±10s, brightness, volume, resize mode)
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var gestureHudIcon by remember { mutableStateOf<String>("") }
    var gestureHudNonce by remember { mutableIntStateOf(0) }

    val showTransientFeedback: (String, String) -> Unit = { icon, text ->
        gestureHudIcon = icon
        gestureHudText = text
        gestureHudNonce++
    }

    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var brightnessState by remember {
        mutableFloatStateOf(
            activity?.window?.attributes?.screenBrightness?.takeIf { it in 0f..1f } ?: 0.5f
        )
    }

    // Helper to extract audio/subtitle tracks & technical specs from MediaController's currentTracks
    val refreshTracks: (Player) -> Unit = { player ->
        val tracks = player.currentTracks
        val textDisabled = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        subtitlesDisabled = textDisabled

        val subs = mutableListOf<SelectableTrack>()
        val audios = mutableListOf<SelectableTrack>()
        var resolution = ""
        var vCodec = ""
        var aCodec = ""
        var aChannels = ""

        tracks.groups.forEachIndexed { gIdx, group ->
            when (group.type) {
                C.TRACK_TYPE_VIDEO -> {
                    for (tIdx in 0 until group.length) {
                        if (group.isTrackSelected(tIdx) || resolution.isEmpty()) {
                            val fmt = group.getTrackFormat(tIdx)
                            if (fmt.width > 0 && fmt.height > 0) {
                                resolution = "${fmt.width}×${fmt.height}"
                            }
                            vCodec = fmt.codecs?.substringBefore('.')?.uppercase(Locale.US)
                                ?: fmt.sampleMimeType?.substringAfter('/')?.uppercase(Locale.US)
                                ?: ""
                        }
                    }
                }
                C.TRACK_TYPE_AUDIO -> {
                    for (tIdx in 0 until group.length) {
                        if (!group.isTrackSupported(tIdx)) continue
                        val fmt = group.getTrackFormat(tIdx)
                        val selected = group.isTrackSelected(tIdx)
                        val langName = formatLangLabel(fmt.language)
                        val label = fmt.label?.takeIf { it.isNotBlank() }
                            ?: langName.ifBlank { "Ses Kanalı ${audios.size + 1}" }
                        val chText = when (fmt.channelCount) {
                            1 -> "Mono"
                            2 -> "Stereo"
                            6 -> "5.1"
                            8 -> "7.1"
                            in 3..99 -> "${fmt.channelCount}ch"
                            else -> ""
                        }
                        val codecName = fmt.codecs?.substringBefore('.')?.uppercase(Locale.US)
                            ?: fmt.sampleMimeType?.substringAfter('/')?.uppercase(Locale.US)
                            ?: ""
                        val detail = listOf(codecName, chText).filter { it.isNotBlank() }.joinToString(" • ")
                        if (selected || aCodec.isEmpty()) {
                            aCodec = codecName
                            aChannels = chText
                        }
                        audios.add(
                            SelectableTrack(
                                groupIndex = gIdx,
                                trackIndex = tIdx,
                                label = label,
                                detail = detail,
                                isSelected = selected,
                                group = group
                            )
                        )
                    }
                }
                C.TRACK_TYPE_TEXT -> {
                    for (tIdx in 0 until group.length) {
                        if (!group.isTrackSupported(tIdx)) continue
                        val fmt = group.getTrackFormat(tIdx)
                        val selected = !textDisabled && group.isTrackSelected(tIdx)
                        val langName = formatLangLabel(fmt.language)
                        val label = fmt.label?.takeIf { it.isNotBlank() }
                            ?: langName.ifBlank { "Altyazı ${subs.size + 1}" }
                        // Media3 may set sampleMimeType to application/x-media3-cues and store real MIME in codecs
                        val rawFmt = (fmt.codecs?.takeIf { it.isNotBlank() } ?: fmt.sampleMimeType.orEmpty())
                            .substringAfter('/')
                            .replace("x-subrip", "SRT")
                            .replace("x-ssa", "ASS")
                            .uppercase(Locale.US)
                        subs.add(
                            SelectableTrack(
                                groupIndex = gIdx,
                                trackIndex = tIdx,
                                label = label,
                                detail = rawFmt,
                                isSelected = selected,
                                group = group
                            )
                        )
                    }
                }
            }
        }

        subtitleTracks = subs
        audioTracks = audios
        techInfo = TechnicalInfo(
            resolution = resolution,
            videoCodec = vCodec,
            audioCodec = aCodec,
            audioChannels = aChannels,
            subtitleCount = subs.size,
            audioTrackCount = audios.size
        )
    }

    // External subtitle file picker (.srt / .vtt / .ass / .ttml — rejects non-subtitle files)
    val subtitlePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val displayName = queryDisplayName(context, uri) ?: ""
            val ext = displayName.substringAfterLast('.', "").lowercase(Locale.US)
            if (ext !in SubtitleHelper.SUBTITLE_EXTS) {
                showTransientFeedback("CC", "Desteklenen: .srt, .vtt, .ass, .ttml")
                return@rememberLauncherForActivityResult
            }
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val (label, lang) = SubtitleHelper.parseSubtitleMeta(displayName)
            val newTrack = SubtitleTrack(
                id = UUID.randomUUID().toString().take(10),
                label = label,
                language = lang,
                mimeType = SubtitleHelper.subtitleMimeTypeFor(displayName),
                uri = uri.toString(),
                isManagedInternal = false
            )
            retriedWithoutSubs = false
            onAttachSubtitle(item, newTrack)
            showTransientFeedback("CC", "Altyazı eklendi")
        }
    }

    // Pause video playback when user presses Home or locks the screen (audio keeps playing in background)
    DisposableEffect(lifecycleOwner, item.mediaType, controller) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && item.mediaType == MediaType.VIDEO) {
                controller?.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Connect to VdmPlaybackService via MediaController
    DisposableEffect(item.id) {
        val token = SessionToken(context, ComponentName(context, VdmPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        var activeController: MediaController? = null

        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                val dur = activeController?.duration ?: 0L
                if (dur > 0L) durationMs = dur
                if (playbackState == Player.STATE_READY) {
                    playerError = null
                    activeController?.let(refreshTracks)
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                activeController?.let(refreshTracks)
            }

            override fun onPlayerError(error: PlaybackException) {
                val mc = activeController
                // If an external subtitle file is unreadable/corrupt, auto-recover without sidecars
                if (mc != null && item.subtitles.isNotEmpty() && !retriedWithoutSubs) {
                    retriedWithoutSubs = true
                    val resumePos = mc.currentPosition.coerceAtLeast(0L)
                    mc.setMediaItem(buildMedia3Item(item, includeSubtitles = false), resumePos)
                    mc.prepare()
                    mc.play()
                    showTransientFeedback("CC", "Harici altyazı okunamadı — altyazısız oynatılıyor")
                    return
                }
                isBuffering = false
                playerError = "Oynatma hatası: ${error.localizedMessage ?: error.errorCodeName}"
            }
        }

        future.addListener(
            {
                runCatching {
                    val mc = future.get()
                    activeController = mc
                    controller = mc
                    mc.addListener(listener)

                    val alreadyLoadedSame = mc.currentMediaItem?.mediaId == item.id &&
                        mc.playbackState != Player.STATE_IDLE
                    if (!alreadyLoadedSame) {
                        // Clear sticky track overrides from any previously played file
                        mc.trackSelectionParameters = mc.trackSelectionParameters.buildUpon()
                            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .build()

                        mc.setMediaItem(buildMedia3Item(item))
                        mc.playbackParameters = PlaybackParameters(PLAYBACK_SPEEDS[speedIndex])
                        mc.prepare()
                        mc.play()
                    } else {
                        isPlaying = mc.isPlaying
                        isBuffering = mc.playbackState == Player.STATE_BUFFERING
                        if (mc.duration > 0L) durationMs = mc.duration
                        positionMs = mc.currentPosition.coerceAtLeast(0L)
                        refreshTracks(mc)
                    }
                }
            },
            ContextCompat.getMainExecutor(context)
        )

        onDispose {
            activeController?.removeListener(listener)
            // Videos stop & clear cleanly so no stale media notification remains; audio keeps playing in background
            if (item.mediaType == MediaType.VIDEO) {
                activeController?.stop()
                activeController?.clearMediaItems()
            }
            MediaController.releaseFuture(future)
            controller = null
            activity?.let { act ->
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                val lp = act.window.attributes
                lp.screenBrightness = -1f // Restore system brightness
                act.window.attributes = lp
                setSystemBarsVisible(act, true)
            }
        }
    }

    // If user attaches a new external subtitle while playing, reload MediaItem preserving exact position
    var loadedSubtitleCount by remember(item.id) { mutableIntStateOf(item.subtitles.size) }
    LaunchedEffect(item.subtitles) {
        val mc = controller ?: return@LaunchedEffect
        if (item.subtitles.size != loadedSubtitleCount) {
            loadedSubtitleCount = item.subtitles.size
            val resumePos = mc.currentPosition.coerceAtLeast(0L)
            val wasPlaying = mc.isPlaying
            mc.setMediaItem(buildMedia3Item(item), resumePos)
            mc.trackSelectionParameters = mc.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .build()
            mc.prepare()
            mc.playWhenReady = wasPlaying
        }
    }

    // Smooth timeline polling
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

    // Auto-hide HUD after 3.5s during active video playback (also hides Unlock button while locked)
    LaunchedEffect(showControls, isPlaying, isScrubbing, activePanel, isLocked, interactionNonce) {
        if (item.mediaType == MediaType.VIDEO &&
            showControls &&
            !isScrubbing &&
            activePanel == OverlayPanel.NONE &&
            (isPlaying || isLocked)
        ) {
            delay(if (isLocked) 2500L else 3500L)
            showControls = false
        }
    }

    // Auto-hide gesture feedback pill
    LaunchedEffect(gestureHudNonce) {
        if (gestureHudText != null) {
            delay(950L)
            gestureHudText = null
        }
    }

    // Fullscreen & physical landscape rotation immersive bar sync
    val isCurrentlyLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE || isLandscapeRequested
    LaunchedEffect(isLandscapeRequested) {
        activity?.let { act ->
            act.requestedOrientation = if (isLandscapeRequested) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
    LaunchedEffect(isCurrentlyLandscape) {
        activity?.let { act ->
            setSystemBarsVisible(act, !isCurrentlyLandscape)
        }
    }

    BackHandler {
        when {
            activePanel != OverlayPanel.NONE -> activePanel = OverlayPanel.NONE
            isLocked -> {
                showControls = true
                interactionNonce++
            }
            isLandscapeRequested -> isLandscapeRequested = false
            else -> onClose()
        }
    }

    val currentResize = ResizeOption.entries[resizeIndex]

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF040508))
            .pointerInput(isLocked, item.mediaType) {
                detectTapGestures(
                    onTap = {
                        if (activePanel != OverlayPanel.NONE) {
                            activePanel = OverlayPanel.NONE
                        } else {
                            showControls = !showControls
                            interactionNonce++
                        }
                    },
                    onDoubleTap = { offset ->
                        if (isLocked || item.mediaType != MediaType.VIDEO) return@detectTapGestures
                        val mc = controller ?: return@detectTapGestures
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val relX = offset.x / width
                        when {
                            relX < 0.38f -> {
                                mc.seekTo((mc.currentPosition - 10_000L).coerceAtLeast(0L))
                                showTransientFeedback("BACK", "« 10 sn")
                            }
                            relX > 0.62f -> {
                                val maxDur = mc.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                                mc.seekTo((mc.currentPosition + 10_000L).coerceAtMost(maxDur))
                                showTransientFeedback("FWD", "10 sn »")
                            }
                            else -> {
                                val wasPlaying = mc.isPlaying
                                Util.handlePlayPauseButtonAction(mc)
                                showTransientFeedback(
                                    if (wasPlaying) "PAUSE" else "PLAY",
                                    if (wasPlaying) "Duraklatıldı" else "Oynatılıyor"
                                )
                            }
                        }
                    }
                )
            }
            .pointerInput(isLocked, item.mediaType) {
                if (isLocked || item.mediaType != MediaType.VIDEO) return@pointerInput
                var isLeftSide = true
                var volAccum = 0f
                detectVerticalDragGestures(
                    onDragStart = { startOffset ->
                        isLeftSide = startOffset.x < size.width / 2f
                        volAccum = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        val height = size.height.toFloat().coerceAtLeast(1f)
                        val deltaRatio = -dragAmount / (height * 0.72f)
                        if (isLeftSide && activity != null) {
                            val next = (brightnessState + deltaRatio).coerceIn(0.03f, 1f)
                            brightnessState = next
                            val lp = activity.window.attributes
                            lp.screenBrightness = next
                            activity.window.attributes = lp
                            showTransientFeedback("BRIGHT", "Parlaklık %${(next * 100f).roundToInt()}")
                        } else {
                            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            volAccum = (volAccum + deltaRatio * maxVol).coerceIn(0f, maxVol.toFloat())
                            val targetInt = volAccum.roundToInt()
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetInt, 0)
                            val pct = ((targetInt.toFloat() / maxVol.toFloat()) * 100f).roundToInt()
                            showTransientFeedback("VOL", "Ses %$pct")
                        }
                    }
                )
            }
    ) {
        // Video surface OR Audio Prism Deck stage
        if (item.mediaType == MediaType.VIDEO) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        subtitleView?.apply {
                            setStyle(
                                CaptionStyleCompat(
                                    android.graphics.Color.WHITE,
                                    android.graphics.Color.argb(175, 7, 8, 12),
                                    android.graphics.Color.TRANSPARENT,
                                    CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                                    android.graphics.Color.BLACK,
                                    Typeface.SANS_SERIF
                                )
                            )
                            setBottomPaddingFraction(0.10f)
                        }
                    }
                },
                update = { view ->
                    if (view.player !== controller) {
                        view.player = controller
                    }
                    view.resizeMode = currentResize.mode
                    // Keep screen awake whenever video is actively playing
                    view.keepScreenOn = isPlaying
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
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
                            .fillMaxWidth(0.65f)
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
                    Spacer(Modifier.height(20.dp))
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

        // Buffering indicator
        if (isBuffering && playerError == null) {
            CircularProgressIndicator(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(44.dp),
                color = c.accent,
                strokeWidth = 3.dp
            )
        }

        // Error overlay with retry
        playerError?.let { err ->
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 28.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xE00F1219))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(22.dp))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = Color(0xFFF87171),
                    modifier = Modifier.size(36.dp)
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White
                )
                Spacer(Modifier.height(14.dp))
                Surface(
                    onClick = {
                        playerError = null
                        isBuffering = true
                        controller?.apply {
                            setMediaItem(buildMedia3Item(item))
                            prepare()
                            play()
                        }
                    },
                    shape = CircleShape,
                    color = c.accent
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = c.onAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Tekrar Dene",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = c.onAccent
                        )
                    }
                }
            }
        }

        // Gesture / Quick-Feedback Glass Pill (center-top)
        AnimatedVisibility(
            visible = gestureHudText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 68.dp)
        ) {
            gestureHudText?.let { txt ->
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color(0xCC0F1219))
                        .border(1.dp, Color(0x30FFFFFF), CircleShape)
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val iconVec = when (gestureHudIcon) {
                        "BRIGHT" -> Icons.Rounded.Brightness6
                        "VOL" -> Icons.AutoMirrored.Rounded.VolumeUp
                        "BACK" -> Icons.Rounded.Replay10
                        "FWD" -> Icons.Rounded.Forward10
                        "FIT" -> Icons.Rounded.AspectRatio
                        "CC" -> Icons.Rounded.ClosedCaption
                        else -> null
                    }
                    if (iconVec != null) {
                        Icon(
                            imageVector = iconVec,
                            contentDescription = null,
                            tint = c.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                    }
                    Text(
                        text = txt,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White
                    )
                }
            }
        }

        // Screen-locked minimal unlock button
        if (isLocked) {
            AnimatedVisibility(
                visible = showControls,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 20.dp)
            ) {
                Surface(
                    onClick = {
                        isLocked = false
                        showControls = true
                        interactionNonce++
                    },
                    shape = CircleShape,
                    color = Color(0xCC111520)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LockOpen,
                            contentDescription = "Kilidi Aç",
                            tint = c.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Kilidi Aç",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                    }
                }
            }
        }

        // Main Prism Deck Glass HUD Overlay
        AnimatedVisibility(
            visible = !isLocked && (showControls || item.mediaType == MediaType.AUDIO),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(listOf(Color(0xD6000000), Color.Transparent))
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClose) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Geri",
                            tint = Color.White
                        )
                    }
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subLine = buildList {
                            add("Prism Deck")
                            if (techInfo.resolution.isNotBlank()) add(techInfo.resolution)
                            else add(item.extension.uppercase())
                            if (subtitleTracks.isNotEmpty()) add("${subtitleTracks.size} altyazı")
                        }.joinToString(" • ")
                        Text(
                            text = subLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFB8C4DB),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (item.mediaType == MediaType.VIDEO) {
                        IconButton(onClick = {
                            isLocked = true
                            showControls = false
                        }) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Ekranı Kilitle",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    IconButton(onClick = {
                        activePanel = if (activePanel == OverlayPanel.INFO) OverlayPanel.NONE else OverlayPanel.INFO
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "Teknik Künye",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(onClick = { onShare(item) }) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Paylaş",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(onClick = {
                        controller?.stop()
                        controller?.clearMediaItems()
                        onDelete(item)
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Sil",
                            tint = Color(0xFFF87171),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Bottom Controls Dock
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color(0xEB000000)))
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 14.dp)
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
                            interactionNonce++
                        },
                        onValueChangeFinished = {
                            val targetMs = (scrubValue * safeDuration).toLong()
                            controller?.seekTo(targetMs)
                            positionMs = targetMs
                            isScrubbing = false
                            interactionNonce++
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

                    Spacer(Modifier.height(8.dp))

                    // Primary transport row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val speed = PLAYBACK_SPEEDS[speedIndex]
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color(0x28FFFFFF))
                                .clickable {
                                    speedIndex = (speedIndex + 1) % PLAYBACK_SPEEDS.size
                                    controller?.playbackParameters =
                                        PlaybackParameters(PLAYBACK_SPEEDS[speedIndex])
                                    interactionNonce++
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = "${speed}x",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            IconButton(onClick = {
                                val mc = controller ?: return@IconButton
                                mc.seekTo((mc.currentPosition - 10_000L).coerceAtLeast(0L))
                                interactionNonce++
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
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(c.accent)
                                    .clickable {
                                        val mc = controller ?: return@clickable
                                        Util.handlePlayPauseButtonAction(mc)
                                        interactionNonce++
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
                                interactionNonce++
                            }) {
                                Icon(
                                    imageVector = Icons.Rounded.Forward10,
                                    contentDescription = "10 saniye ileri",
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }

                        if (item.mediaType == MediaType.VIDEO) {
                            IconButton(onClick = {
                                isLandscapeRequested = !isLandscapeRequested
                                interactionNonce++
                            }) {
                                Icon(
                                    imageVector = if (isLandscapeRequested) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                    contentDescription = "Tam Ekran",
                                    tint = Color.White
                                )
                            }
                        } else {
                            Spacer(Modifier.width(44.dp))
                        }
                    }

                    // Pro track & aspect ratio pills (Subtitles, Audio Tracks, Aspect Ratio)
                    if (item.mediaType == MediaType.VIDEO) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PlayerHudPill(
                                icon = Icons.Rounded.ClosedCaption,
                                label = if (subtitleTracks.isNotEmpty()) "Altyazı (${subtitleTracks.size})" else "Altyazı",
                                highlighted = !subtitlesDisabled && subtitleTracks.any { it.isSelected },
                                accent = c.accent,
                                onClick = {
                                    activePanel = OverlayPanel.SUBTITLES
                                    interactionNonce++
                                }
                            )
                            PlayerHudPill(
                                icon = Icons.Rounded.Audiotrack,
                                label = if (audioTracks.size > 1) "Ses (${audioTracks.size})" else "Ses Kanalı",
                                highlighted = audioTracks.size > 1,
                                accent = c.accent,
                                onClick = {
                                    activePanel = OverlayPanel.AUDIO
                                    interactionNonce++
                                }
                            )
                            PlayerHudPill(
                                icon = Icons.Rounded.AspectRatio,
                                label = currentResize.label,
                                highlighted = resizeIndex != 0,
                                accent = c.accent,
                                onClick = {
                                    resizeIndex = (resizeIndex + 1) % ResizeOption.entries.size
                                    showTransientFeedback("FIT", ResizeOption.entries[resizeIndex].label)
                                    interactionNonce++
                                }
                            )
                        }
                    }
                }
            }
        }

        // In-place Glass Overlay Panel (keeps fullscreen immersive mode intact — no ModalBottomSheet window!)
        if (activePanel != OverlayPanel.NONE) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x99000000))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { activePanel = OverlayPanel.NONE },
                contentAlignment = Alignment.BottomCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(14.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color(0xF210141F))
                        .border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(24.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                        .padding(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when (activePanel) {
                                OverlayPanel.SUBTITLES -> "Altyazılar"
                                OverlayPanel.AUDIO -> "Ses Kanalları"
                                OverlayPanel.INFO -> "Teknik Künye"
                                OverlayPanel.NONE -> ""
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White
                        )
                        IconButton(onClick = { activePanel = OverlayPanel.NONE }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Kapat",
                                tint = Color(0xFF9CA8BF)
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    when (activePanel) {
                        OverlayPanel.SUBTITLES -> {
                            LazyColumn(
                                modifier = Modifier.heightIn(max = 260.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                item {
                                    TrackRowItem(
                                        title = "Kapalı",
                                        subtitle = "Altyazıları gizle",
                                        selected = subtitlesDisabled || subtitleTracks.none { it.isSelected },
                                        accent = c.accent,
                                        onClick = {
                                            controller?.let { mc ->
                                                mc.trackSelectionParameters = mc.trackSelectionParameters.buildUpon()
                                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                                    .build()
                                                refreshTracks(mc)
                                            }
                                            activePanel = OverlayPanel.NONE
                                        }
                                    )
                                }
                                items(subtitleTracks) { track ->
                                    TrackRowItem(
                                        title = track.label,
                                        subtitle = track.detail.ifBlank { "Gömülü / Harici" },
                                        selected = track.isSelected,
                                        accent = c.accent,
                                        onClick = {
                                            controller?.let { mc ->
                                                mc.trackSelectionParameters = mc.trackSelectionParameters.buildUpon()
                                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                                    .setOverrideForType(
                                                        TrackSelectionOverride(
                                                            track.group.mediaTrackGroup,
                                                            listOf(track.trackIndex)
                                                        )
                                                    )
                                                    .build()
                                                refreshTracks(mc)
                                            }
                                            activePanel = OverlayPanel.NONE
                                        }
                                    )
                                }
                            }

                            Spacer(Modifier.height(12.dp))

                            Surface(
                                onClick = {
                                    subtitlePickerLauncher.launch(arrayOf("*/*"))
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = c.accent.copy(alpha = 0.18f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        tint = c.accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(7.dp))
                                    Text(
                                        text = "Cihazdan Altyazı Ekle (.srt / .vtt / .ass)",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = c.accent
                                    )
                                }
                            }

                            if (item.subtitles.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Surface(
                                    onClick = {
                                        onClearSubtitles(item)
                                        activePanel = OverlayPanel.NONE
                                        showTransientFeedback("CC", "Harici altyazılar kaldırıldı")
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = Color(0x1FF87171),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Harici Altyazıları Kaldır",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color(0xFFF87171),
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }

                        OverlayPanel.AUDIO -> {
                            if (audioTracks.isEmpty()) {
                                Text(
                                    text = "Bu dosyada seçilebilir ek ses kanalı bulunamadı.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF9CA8BF)
                                )
                            } else {
                                LazyColumn(
                                    modifier = Modifier.heightIn(max = 260.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(audioTracks) { track ->
                                        TrackRowItem(
                                            title = track.label,
                                            subtitle = track.detail.ifBlank { "Ses Akışı" },
                                            selected = track.isSelected,
                                            accent = c.accent,
                                            onClick = {
                                                controller?.let { mc ->
                                                    mc.trackSelectionParameters = mc.trackSelectionParameters.buildUpon()
                                                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                                        .setOverrideForType(
                                                            TrackSelectionOverride(
                                                                track.group.mediaTrackGroup,
                                                                listOf(track.trackIndex)
                                                            )
                                                        )
                                                        .build()
                                                    refreshTracks(mc)
                                                }
                                                activePanel = OverlayPanel.NONE
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        OverlayPanel.INFO -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                InfoSpecRow("Dosya", item.title)
                                InfoSpecRow("Biçim", item.extension.uppercase())
                                if (techInfo.resolution.isNotBlank()) InfoSpecRow("Çözünürlük", techInfo.resolution)
                                if (techInfo.videoCodec.isNotBlank()) InfoSpecRow("Video Kodek", techInfo.videoCodec)
                                if (techInfo.audioCodec.isNotBlank()) {
                                    InfoSpecRow(
                                        "Ses Kodek",
                                        listOf(techInfo.audioCodec, techInfo.audioChannels)
                                            .filter { it.isNotBlank() }
                                            .joinToString(" • ")
                                    )
                                }
                                InfoSpecRow("Ses Kanalı", "${techInfo.audioTrackCount}")
                                InfoSpecRow("Altyazı Kanalı", "${techInfo.subtitleCount}")
                                if (item.fileSizeBytes > 0L) {
                                    InfoSpecRow("Boyut", ProgressParser.formatBytes(item.fileSizeBytes))
                                }
                                if (item.relativePath.isNotBlank()) {
                                    InfoSpecRow("Konum", item.relativePath)
                                }
                            }
                        }

                        OverlayPanel.NONE -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerHudPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlighted: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (highlighted) accent.copy(alpha = 0.24f) else Color(0x26FFFFFF))
            .border(
                1.dp,
                if (highlighted) accent.copy(alpha = 0.65f) else Color(0x26FFFFFF),
                CircleShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (highlighted) accent else Color.White,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = if (highlighted) accent else Color.White,
            maxLines = 1
        )
    }
}

@Composable
private fun TrackRowItem(
    title: String,
    subtitle: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) accent.copy(alpha = 0.16f) else Color(0x14FFFFFF))
            .border(
                1.dp,
                if (selected) accent.copy(alpha = 0.55f) else Color(0x18FFFFFF),
                RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (selected) accent else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF9CA8BF)
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun InfoSpecRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFF8C98B0),
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun buildMedia3Item(item: MediaItem, includeSubtitles: Boolean = true): Media3Item {
    val subConfigs = if (includeSubtitles) {
        item.subtitles.map { sub ->
            Media3Item.SubtitleConfiguration.Builder(Uri.parse(sub.uri))
                .setMimeType(sub.mimeType)
                .setLabel(sub.label)
                .apply {
                    if (sub.language.isNotBlank()) setLanguage(sub.language)
                }
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
        }
    } else {
        emptyList()
    }
    return Media3Item.Builder()
        .setMediaId(item.id)
        .setUri(Uri.parse(item.contentUri))
        .setSubtitleConfigurations(subConfigs)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(item.title)
                .setArtist(item.uploader.ifBlank { "VDM Prism Deck" })
                .build()
        )
        .build()
}

private fun formatLangLabel(langCode: String?): String {
    if (langCode.isNullOrBlank() || langCode.equals("und", ignoreCase = true)) return ""
    val trLocale = Locale.forLanguageTag("tr")
    val locale = Locale.forLanguageTag(langCode)
    return locale.getDisplayLanguage(trLocale).replaceFirstChar { it.uppercase(trLocale) }
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment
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

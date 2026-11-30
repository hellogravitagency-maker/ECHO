package com.spotify.clone.ui.player

import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.spotify.clone.core.data.canvas.CanvasProvider
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.model.Track

/**
 * Looping Canvas video background rendered behind Now Playing album art,
 * with a dark scrim only while the video is actually rendering.
 */
@OptIn(UnstableApi::class)
@Composable
fun CanvasVideoPlayer(
    track: Track,
    isPlaying: Boolean,
    dominantColor: Color,
    modifier: Modifier = Modifier,
    allowOnCellular: Boolean = false,
    onCellularToggle: ((Boolean) -> Unit)? = null,
    onVideoActiveChange: ((Boolean) -> Unit)? = null,
    content: @Composable () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var canvasUrl by remember(track.id) { mutableStateOf<String?>(null) }
    var isVideoReady by remember(track.id) { mutableStateOf(false) }
    val isCellular = remember(context, allowOnCellular) {
        CanvasProvider.isCellularConnection(context)
    }
    val shouldPlayVideo = !isCellular || allowOnCellular
    val isVideoActive = isVideoReady && !canvasUrl.isNullOrBlank() && shouldPlayVideo

    LaunchedEffect(isVideoActive) {
        onVideoActiveChange?.invoke(isVideoActive)
    }

    LaunchedEffect(track.id, shouldPlayVideo) {
        isVideoReady = false
        canvasUrl = if (shouldPlayVideo) CanvasProvider.getCanvasUrl(track) else null
    }

    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
            volume = 0f
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .build()
        }
    }

    LaunchedEffect(canvasUrl) {
        val url = canvasUrl
        isVideoReady = false
        if (!url.isNullOrBlank()) {
            exoPlayer.setMediaItem(MediaItem.fromUri(url))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = isPlaying
        } else {
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        }
    }

    LaunchedEffect(isPlaying, canvasUrl) {
        if (!canvasUrl.isNullOrBlank()) {
            exoPlayer.playWhenReady = isPlaying
            if (isPlaying) exoPlayer.play() else exoPlayer.pause()
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                isVideoReady = true
            }

            override fun onPlayerError(error: PlaybackException) {
                isVideoReady = false
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            onVideoActiveChange?.invoke(false)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> exoPlayer.pause()
                Lifecycle.Event.ON_RESUME -> if (isPlaying && !canvasUrl.isNullOrBlank()) exoPlayer.play()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val videoAlpha by animateFloatAsState(
        targetValue = if (isVideoActive) 1f else 0f,
        animationSpec = tween(durationMillis = FADE_IN_MS),
        label = "canvas_video_alpha"
    )

    Box(modifier = modifier) {
        if (!canvasUrl.isNullOrBlank() && shouldPlayVideo) {
            AndroidView(
                factory = { ctx ->
                    (android.view.LayoutInflater.from(ctx).inflate(com.spotify.clone.R.layout.view_splash_player, null, false) as PlayerView).apply {
                        useController = false
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        player = exoPlayer
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(videoAlpha)
                    .blur(CanvasBlur)
            )
        }

        // The scrim only exists while a Canvas video is on screen; the static backdrop is untouched otherwise.
        if (isVideoActive) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                dominantColor.copy(alpha = SCRIM_TOP_ALPHA),
                                Color.Black.copy(alpha = SCRIM_MID_ALPHA),
                                Color.Black.copy(alpha = SCRIM_BOTTOM_ALPHA),
                            )
                        )
                    )
            )
        }

        content()

        if (onCellularToggle != null && isCellular && !canvasUrl.isNullOrBlank()) {
            CanvasCellularToggleChip(
                allowOnCellular = allowOnCellular,
                onToggle = { onCellularToggle(!allowOnCellular) },
                modifier = Modifier.align(Alignment.TopEnd).padding(Echo.spacing.s3)
            )
        }
    }
}

private const val FADE_IN_MS = 320
private const val SCRIM_TOP_ALPHA = 0.45f
private const val SCRIM_MID_ALPHA = 0.55f
private const val SCRIM_BOTTOM_ALPHA = 0.9f
private val CanvasBlur = Echo.spacing.s3

/** Cellular opt-in for the Canvas video: on means it also plays over mobile data. */
@Composable
fun CanvasCellularToggleChip(
    allowOnCellular: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    EchoChip(
        text = if (allowOnCellular) "Canvas on over cellular" else "Canvas paused on cellular",
        selected = allowOnCellular,
        onClick = onToggle,
        modifier = modifier,
    )
}

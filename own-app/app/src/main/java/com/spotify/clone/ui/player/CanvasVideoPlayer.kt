package com.spotify.clone.ui.player

import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.spotify.clone.core.model.Track

/**
 * Looping Canvas video background rendered behind Now Playing album art,
 * with a gradient blur scrim ONLY when video is actively rendering (preserving Light Mode clarity).
 */
@OptIn(UnstableApi::class)
@Composable
fun CanvasVideoPlayer(
    track: Track,
    isPlaying: Boolean,
    dominantColor: Color,
    modifier: Modifier = Modifier,
    isDarkMode: Boolean = true,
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
        animationSpec = tween(durationMillis = 320),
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
                    .blur(12.dp)
            )
        }

        // Only draw dark video scrim when Canvas video is actually rendering (or in dark mode with video).
        // In Light Mode without active video, leave the background untouched so dark text maintains >7:1 contrast!
        if (isVideoActive) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                dominantColor.copy(alpha = 0.45f),
                                Color.Black.copy(alpha = 0.55f),
                                Color(0xE60B0B10)
                            )
                        )
                    )
            )
        } else if (isDarkMode && !canvasUrl.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                dominantColor.copy(alpha = 0.28f),
                                Color.Transparent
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
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
            )
        }
    }
}

@Composable
fun CanvasCellularToggleChip(
    allowOnCellular: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = if (allowOnCellular) Icons.Rounded.MotionPhotosOn else Icons.Rounded.SignalCellularAlt,
            contentDescription = "Canvas cellular toggle",
            tint = Color.White,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = if (allowOnCellular) "Canvas On (Cellular)" else "Canvas Paused (Cellular)",
            color = Color.White,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        )
    }
}

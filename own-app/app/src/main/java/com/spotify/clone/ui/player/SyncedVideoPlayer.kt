package com.spotify.clone.ui.player

import android.os.SystemClock
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.spotify.clone.R
import com.spotify.clone.core.data.video.MusicVideoResolver
import com.spotify.clone.core.data.video.MusicVideoResult
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

private enum class SeekOverlaySide { REWIND, FORWARD }

/**
 * Plays a resolved music video synchronized to the audio player's position
 * with interactive overlay controls, Fit/Fill framing, sync offset adjustment,
 * candidate switching, and fullscreen playback.
 */
@OptIn(UnstableApi::class)
@Composable
fun SyncedVideoPlayer(
    track: Track,
    currentPositionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    playbackSpeed: Float = 1.0f,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipPrevious: (() -> Unit)? = null,
    onSkipNext: (() -> Unit)? = null,
    onVideoAspectRatioChange: ((Float) -> Unit)? = null,
    onCloseVideo: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onVideoUnavailable: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var candidates by remember(track.id) { mutableStateOf<List<MusicVideoResult>>(emptyList()) }
    var selectedIdx by remember(track.id) { mutableIntStateOf(0) }
    val videoResult = candidates.getOrNull(selectedIdx)
    var isLoading by remember(track.id) { mutableStateOf(true) }
    var isReady by remember(track.id) { mutableStateOf(false) }
    var isBuffering by remember(track.id) { mutableStateOf(false) }
    var lastHardSeekElapsedMs by remember(track.id) { mutableLongStateOf(0L) }
    var lastObservedAudioPosMs by remember(track.id) { mutableLongStateOf(-1L) }
    var hasPerformedInitialSeek by remember(track.id, selectedIdx) { mutableStateOf(false) }

    val latestPositionMs by rememberUpdatedState(currentPositionMs)
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestCandidates by rememberUpdatedState(candidates)
    val latestSelectedIdx by rememberUpdatedState(selectedIdx)

    // Video adjustment & UI controls state
    var isZoomFill by remember { mutableStateOf(false) }
    var manualOffsetMs by remember(track.id) { mutableLongStateOf(0L) }
    var showSyncAdjustBar by remember { mutableStateOf(false) }
    var showCandidateDialog by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var doubleTapSide by remember { mutableStateOf<SeekOverlaySide?>(null) }
    var doubleTapJob by remember { mutableStateOf<Job?>(null) }
    var videoDurationMs by remember(track.id) { mutableLongStateOf(0L) }

    LaunchedEffect(track.id) {
        isLoading = true
        isReady = false
        selectedIdx = 0
        manualOffsetMs = 0L
        val resolved = MusicVideoResolver.resolveMusicVideoCandidates(track)
        candidates = resolved
        isLoading = false
        if (resolved.isEmpty()) {
            onVideoUnavailable?.invoke()
        }
    }

    // Auto-hide controls after 3.5s while playing (keep visible while paused or adjusting sync)
    LaunchedEffect(controlsVisible, isPlaying, showSyncAdjustBar, isFullscreen) {
        if (!isFullscreen && controlsVisible && isPlaying && !showSyncAdjustBar) {
            delay(3500L)
            controlsVisible = false
        }
    }

    val httpDataSourceFactory = remember {
        DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
    }

    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpDataSourceFactory))
            .build()
            .apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_OFF
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    .build()
            }
    }

    fun isShortPreviewClip(clipDurationMs: Long): Boolean {
        if (clipDurationMs <= 0L || clipDurationMs == C.TIME_UNSET) return false
        return clipDurationMs <= 60_000L &&
            (track.durationMs <= 0L || track.durationMs > clipDurationMs + 15_000L)
    }

    fun computeTargetVideoPositionMs(result: MusicVideoResult, audioPosMs: Long = latestPositionMs): Long {
        val clipDur = exoPlayer.duration
        if (isShortPreviewClip(clipDur)) {
            return ((audioPosMs + manualOffsetMs).coerceAtLeast(0L) % clipDur)
        }
        val raw = (audioPosMs + result.audioOffsetMs + manualOffsetMs).coerceAtLeast(0L)
        return if (clipDur > 0L && clipDur != C.TIME_UNSET) {
            raw.coerceAtMost(clipDur)
        } else {
            raw
        }
    }

    LaunchedEffect(videoResult) {
        val result = videoResult
        isReady = false
        hasPerformedInitialSeek = false
        lastObservedAudioPosMs = -1L
        if (result != null) {
            val userAgent = result.httpHeaders["User-Agent"]
                ?: result.httpHeaders["user-agent"]
            httpDataSourceFactory.setUserAgent(userAgent)
            val extraHeaders = result.httpHeaders.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
            httpDataSourceFactory.setDefaultRequestProperties(extraHeaders)

            val mediaItemBuilder = MediaItem.Builder().setUri(result.videoUrl)
            if (result.videoUrl.contains(".m3u8", ignoreCase = true)) {
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            }
            exoPlayer.repeatMode = Player.REPEAT_MODE_OFF
            exoPlayer.setMediaItem(mediaItemBuilder.build())
            exoPlayer.prepare()
            exoPlayer.playWhenReady = isPlaying
        } else {
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        }
    }

    LaunchedEffect(isPlaying, playbackSpeed, videoResult) {
        if (videoResult != null) {
            exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed.coerceIn(0.5f, 2.0f))
            exoPlayer.playWhenReady = isPlaying
            if (isPlaying) exoPlayer.play() else exoPlayer.pause()
        }
    }

    // Re-seek immediately when user adjusts manual sync offset
    LaunchedEffect(manualOffsetMs) {
        val result = videoResult ?: return@LaunchedEffect
        if (!isReady) return@LaunchedEffect
        val targetMs = computeTargetVideoPositionMs(result)
        lastHardSeekElapsedMs = SystemClock.elapsedRealtime()
        exoPlayer.seekTo(targetMs)
    }

    // Audio-envelope drift correction
    LaunchedEffect(currentPositionMs, videoResult, isReady) {
        val result = videoResult ?: return@LaunchedEffect
        if (!isReady) return@LaunchedEffect
        val clipDur = exoPlayer.duration
        if (clipDur > 0L && clipDur != C.TIME_UNSET && videoDurationMs != clipDur) {
            videoDurationMs = clipDur
        }
        val previewClip = isShortPreviewClip(clipDur)
        val desiredRepeatMode = if (previewClip) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
        if (exoPlayer.repeatMode != desiredRepeatMode) {
            exoPlayer.repeatMode = desiredRepeatMode
        }

        val targetMs = computeTargetVideoPositionMs(result)
        val currentVideoMs = exoPlayer.currentPosition.coerceAtLeast(0L)
        val signedDriftMs = if (previewClip && clipDur > 0L) {
            var d = currentVideoMs - targetMs
            if (d > clipDur / 2L) d -= clipDur
            if (d < -clipDur / 2L) d += clipDur
            d
        } else {
            currentVideoMs - targetMs
        }
        val absDriftMs = abs(signedDriftMs)
        val atFullVideoEnd = !previewClip &&
            clipDur > 0L &&
            clipDur != C.TIME_UNSET &&
            targetMs >= clipDur &&
            exoPlayer.playbackState == Player.STATE_ENDED

        val nowElapsed = SystemClock.elapsedRealtime()
        val baseSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)

        if (previewClip) {
            val userScrubbed = lastObservedAudioPosMs >= 0L && abs(currentPositionMs - lastObservedAudioPosMs) > 2_500L
            lastObservedAudioPosMs = currentPositionMs
            if (userScrubbed &&
                exoPlayer.playbackState != Player.STATE_BUFFERING &&
                nowElapsed - lastHardSeekElapsedMs > 2_000L
            ) {
                lastHardSeekElapsedMs = nowElapsed
                exoPlayer.seekTo(targetMs)
            }
            if (abs(exoPlayer.playbackParameters.speed - baseSpeed) > 0.01f) {
                exoPlayer.playbackParameters = PlaybackParameters(baseSpeed)
            }
        } else {
            val userScrubbed = lastObservedAudioPosMs >= 0L && abs(currentPositionMs - lastObservedAudioPosMs) > 2_500L
            lastObservedAudioPosMs = currentPositionMs
            // Avoid aborting an in-flight network seek while ExoPlayer is still buffering
            if (exoPlayer.playbackState == Player.STATE_BUFFERING) return@LaunchedEffect

            val seekThresholdMs = 1_800L
            if (!atFullVideoEnd && absDriftMs > seekThresholdMs &&
                (userScrubbed || nowElapsed - lastHardSeekElapsedMs > 4_000L)
            ) {
                lastHardSeekElapsedMs = nowElapsed
                exoPlayer.seekTo(targetMs)
            } else if (isPlaying && absDriftMs in 150L..seekThresholdMs) {
                val nudge = if (signedDriftMs < 0) 1.08f else 0.92f
                val targetSpeed = (baseSpeed * nudge).coerceIn(0.5f, 2.0f)
                if (abs(exoPlayer.playbackParameters.speed - targetSpeed) > 0.01f) {
                    exoPlayer.playbackParameters = PlaybackParameters(targetSpeed)
                }
            } else if (abs(exoPlayer.playbackParameters.speed - baseSpeed) > 0.01f) {
                exoPlayer.playbackParameters = PlaybackParameters(baseSpeed)
            }
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val w = videoSize.width * videoSize.pixelWidthHeightRatio
                    val h = videoSize.height.toFloat()
                    val rotated = videoSize.unappliedRotationDegrees % 180 != 0
                    val aspect = if (rotated) h / w else w / h
                    if (aspect.isFinite() && aspect > 0f) {
                        onVideoAspectRatioChange?.invoke(aspect.coerceIn(0.56f, 2.4f))
                    }
                }
            }

            override fun onRenderedFirstFrame() {
                isReady = true
                isBuffering = false
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    val result = videoResult ?: return
                    val clipDur = exoPlayer.duration
                    if (clipDur > 0L && clipDur != C.TIME_UNSET) {
                        videoDurationMs = clipDur
                    }
                    val previewClip = isShortPreviewClip(clipDur)
                    exoPlayer.repeatMode = if (previewClip) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
                    if (!hasPerformedInitialSeek) {
                        hasPerformedInitialSeek = true
                        val targetMs = computeTargetVideoPositionMs(result)
                        if (abs(exoPlayer.currentPosition - targetMs) > 1_200L) {
                            lastHardSeekElapsedMs = SystemClock.elapsedRealtime()
                            exoPlayer.seekTo(targetMs)
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isReady = false
                isBuffering = false
                val nextIdx = latestSelectedIdx + 1
                if (nextIdx < latestCandidates.size) {
                    selectedIdx = nextIdx
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> exoPlayer.pause()
                Lifecycle.Event.ON_RESUME -> if (isPlaying && videoResult != null) exoPlayer.play()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun triggerSeekDelta(deltaMs: Long) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val totalDur = latestDurationMs.coerceAtLeast(1L)
        val newPos = (latestPositionMs + deltaMs).coerceIn(0L, totalDur)
        onSeekTo(newPos)
        videoResult?.let { res ->
            val target = computeTargetVideoPositionMs(res, audioPosMs = newPos)
            lastObservedAudioPosMs = newPos
            lastHardSeekElapsedMs = SystemClock.elapsedRealtime()
            exoPlayer.seekTo(target)
        }
        doubleTapSide = if (deltaMs > 0L) SeekOverlaySide.FORWARD else SeekOverlaySide.REWIND
        doubleTapJob?.cancel()
        doubleTapJob = scope.launch {
            delay(650L)
            doubleTapSide = null
        }
    }

    val resizeMode = if (isZoomFill) {
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    } else {
        AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    val isPreviewLoop = isShortPreviewClip(videoDurationMs)
    val effectiveDurationMs = durationMs.coerceAtLeast(1L)
    val progressFraction = (currentPositionMs.toFloat() / effectiveDurationMs.toFloat()).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        if (videoResult != null && !isFullscreen) {
            AndroidView(
                factory = { ctx ->
                    (LayoutInflater.from(ctx).inflate(R.layout.view_splash_player, null, false) as PlayerView).apply {
                        useController = false
                        isClickable = false
                        isFocusable = false
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        setBackgroundColor(android.graphics.Color.BLACK)
                        this.resizeMode = resizeMode
                        player = exoPlayer
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                    if (view.resizeMode != resizeMode) {
                        view.resizeMode = resizeMode
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(videoResult) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = { offset ->
                                val forward = offset.x > size.width / 2f
                                triggerSeekDelta(if (forward) 10_000L else -10_000L)
                            }
                        )
                    }
            )
        }

        // Double-tap seek indicators
        VideoDoubleTapFeedback(
            visible = doubleTapSide == SeekOverlaySide.REWIND,
            isForward = false,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(0.38f)
                .fillMaxHeight(0.82f)
        )
        VideoDoubleTapFeedback(
            visible = doubleTapSide == SeekOverlaySide.FORWARD,
            isForward = true,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxWidth(0.38f)
                .fillMaxHeight(0.82f)
        )

        // Overlay controls (inline)
        if (videoResult != null && !isLoading) {
            AnimatedVisibility(
                visible = controlsVisible || !isPlaying,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(200)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Top & Bottom gradient scrims for crisp control contrast
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(74.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(86.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                                )
                            )
                    )

                    // Top controls row
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VideoSyncStatusPill(
                            isPreviewLoop = isPreviewLoop,
                            manualOffsetMs = manualOffsetMs,
                            onClick = { showSyncAdjustBar = !showSyncAdjustBar }
                        )

                        Spacer(modifier = Modifier.weight(1f))

                        VideoOverlayIconButton(
                            icon = if (isZoomFill) Icons.Rounded.FitScreen else Icons.Rounded.AspectRatio,
                            contentDescription = if (isZoomFill) "Fit Video" else "Fill Video",
                            isActive = isZoomFill,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                isZoomFill = !isZoomFill
                            }
                        )

                        VideoOverlayIconButton(
                            icon = Icons.Rounded.Tune,
                            contentDescription = "Adjust Video Sync",
                            isActive = showSyncAdjustBar || manualOffsetMs != 0L,
                            onClick = { showSyncAdjustBar = !showSyncAdjustBar }
                        )

                        if (candidates.size > 1) {
                            VideoOverlayIconButton(
                                icon = Icons.Rounded.VideoLibrary,
                                contentDescription = "Switch Video",
                                onClick = { showCandidateDialog = true }
                            )
                        }

                        VideoOverlayIconButton(
                            icon = Icons.Rounded.Fullscreen,
                            contentDescription = "Fullscreen Video",
                            onClick = { isFullscreen = true }
                        )
                    }

                    // Center transport controls (-10s, Play/Pause, +10s) — hidden when compact sync-adjust strip is open
                    if (!showSyncAdjustBar) {
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            VideoTransportCircleButton(
                                icon = Icons.Rounded.Replay10,
                                contentDescription = "Rewind 10 seconds",
                                size = 42.dp,
                                iconSize = 22.dp,
                                onClick = { triggerSeekDelta(-10_000L) }
                            )

                            VideoTransportCircleButton(
                                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                size = 54.dp,
                                iconSize = 30.dp,
                                containerAlpha = 0.72f,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onTogglePlayPause()
                                }
                            )

                            VideoTransportCircleButton(
                                icon = Icons.Rounded.Forward10,
                                contentDescription = "Forward 10 seconds",
                                size = 42.dp,
                                iconSize = 22.dp,
                                onClick = { triggerSeekDelta(10_000L) }
                            )
                        }
                    }

                    // Bottom bar: source caption, time, thin progress line, or Sync Adjust strip
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (showSyncAdjustBar) {
                            VideoSyncAdjustStrip(
                                manualOffsetMs = manualOffsetMs,
                                isZoomFill = isZoomFill,
                                onAdjustOffset = { delta ->
                                    manualOffsetMs = (manualOffsetMs + delta).coerceIn(-5000L, 5000L)
                                },
                                onResetOffset = { manualOffsetMs = 0L },
                                onToggleFill = { isZoomFill = !isZoomFill }
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${videoResult.source} • ${if (isZoomFill) "Fill" else "Fit"}",
                                    color = Color.White.copy(alpha = 0.78f),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${formatVideoDuration(currentPositionMs)} / ${formatVideoDuration(durationMs)}",
                                    color = Color.White.copy(alpha = 0.88f),
                                    style = MaterialTheme.typography.labelSmall.tabularFigures()
                                )
                            }
                        }

                        // Thin sleek live video progress bar
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.24f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(progressFraction)
                                    .clip(CircleShape)
                                    .background(Color.White)
                            )
                        }
                    }
                }
            }
        }

        if (isLoading || (videoResult != null && isBuffering && !isReady)) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(34.dp))
        } else if (videoResult == null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Text(
                    text = "Music video unavailable for this track",
                    color = Color.White.copy(alpha = 0.78f),
                    style = MaterialTheme.typography.bodyMedium
                )
                onCloseVideo?.let { close ->
                    Surface(
                        onClick = close,
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = "Back to Album Art",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
    }

    if (showCandidateDialog && candidates.size > 1) {
        VideoCandidatePickerDialog(
            candidates = candidates,
            selectedIndex = selectedIdx,
            onSelect = { idx ->
                selectedIdx = idx
                showCandidateDialog = false
            },
            onDismiss = { showCandidateDialog = false }
        )
    }

    if (isFullscreen && videoResult != null) {
        FullscreenVideoPlayerDialog(
            track = track,
            videoResult = videoResult,
            exoPlayer = exoPlayer,
            currentPositionMs = currentPositionMs,
            durationMs = durationMs,
            isPlaying = isPlaying,
            isZoomFill = isZoomFill,
            isPreviewLoop = isPreviewLoop,
            manualOffsetMs = manualOffsetMs,
            hasMultipleCandidates = candidates.size > 1,
            onTogglePlayPause = onTogglePlayPause,
            onSeekTo = { target ->
                onSeekTo(target)
                val clipDur = exoPlayer.duration
                val videoTarget = if (isShortPreviewClip(clipDur)) {
                    ((target + manualOffsetMs).coerceAtLeast(0L) % clipDur)
                } else {
                    (target + videoResult.audioOffsetMs + manualOffsetMs).coerceAtLeast(0L)
                }
                lastHardSeekElapsedMs = SystemClock.elapsedRealtime()
                exoPlayer.seekTo(videoTarget)
            },
            onSeekDelta = { delta -> triggerSeekDelta(delta) },
            onSkipPrevious = onSkipPrevious,
            onSkipNext = onSkipNext,
            onToggleZoomFill = { isZoomFill = !isZoomFill },
            onAdjustOffset = { delta -> manualOffsetMs = (manualOffsetMs + delta).coerceIn(-5000L, 5000L) },
            onResetOffset = { manualOffsetMs = 0L },
            onOpenCandidatePicker = { showCandidateDialog = true },
            onDismiss = { isFullscreen = false }
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun FullscreenVideoPlayerDialog(
    track: Track,
    videoResult: MusicVideoResult,
    exoPlayer: ExoPlayer,
    currentPositionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    isZoomFill: Boolean,
    isPreviewLoop: Boolean,
    manualOffsetMs: Long,
    hasMultipleCandidates: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekDelta: (Long) -> Unit,
    onSkipPrevious: (() -> Unit)?,
    onSkipNext: (() -> Unit)?,
    onToggleZoomFill: () -> Unit,
    onAdjustOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onOpenCandidatePicker: () -> Unit,
    onDismiss: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var controlsVisible by remember { mutableStateOf(true) }
    var showSyncAdjust by remember { mutableStateOf(false) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubProgress by remember { mutableFloatStateOf(0f) }
    var doubleTapSide by remember { mutableStateOf<SeekOverlaySide?>(null) }
    var doubleTapJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(controlsVisible, isPlaying, isScrubbing, showSyncAdjust) {
        if (controlsVisible && isPlaying && !isScrubbing && !showSyncAdjust) {
            delay(3800L)
            controlsVisible = false
        }
    }

    val resizeMode = if (isZoomFill) {
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    } else {
        AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
    val safeDuration = durationMs.coerceAtLeast(1L)
    val liveProgress = (currentPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    val displayProgress = if (isScrubbing) scrubProgress else liveProgress
    val displayPosMs = (displayProgress * safeDuration).toLong()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler(onBack = onDismiss)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    (LayoutInflater.from(ctx).inflate(R.layout.view_splash_player, null, false) as PlayerView).apply {
                        useController = false
                        isClickable = false
                        isFocusable = false
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        setBackgroundColor(android.graphics.Color.BLACK)
                        keepScreenOn = true
                        this.resizeMode = resizeMode
                        player = exoPlayer
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                    if (view.resizeMode != resizeMode) {
                        view.resizeMode = resizeMode
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = { offset ->
                                val forward = offset.x > size.width / 2f
                                onSeekDelta(if (forward) 10_000L else -10_000L)
                                doubleTapSide = if (forward) SeekOverlaySide.FORWARD else SeekOverlaySide.REWIND
                                doubleTapJob?.cancel()
                                doubleTapJob = scope.launch {
                                    delay(650L)
                                    doubleTapSide = null
                                }
                            }
                        )
                    }
            )

            VideoDoubleTapFeedback(
                visible = doubleTapSide == SeekOverlaySide.REWIND,
                isForward = false,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth(0.36f)
                    .fillMaxHeight(0.8f)
            )
            VideoDoubleTapFeedback(
                visible = doubleTapSide == SeekOverlaySide.FORWARD,
                isForward = true,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxWidth(0.36f)
                    .fillMaxHeight(0.8f)
            )

            AnimatedVisibility(
                visible = controlsVisible || !isPlaying,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(200)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.25f))
                        .systemBarsPadding()
                        .displayCutoutPadding()
                ) {
                    // Top bar
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)
                                )
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VideoOverlayIconButton(
                            icon = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Minimize Fullscreen",
                            onClick = onDismiss
                        )

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${track.artistName} • ${videoResult.source}",
                                color = Color.White.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        VideoSyncStatusPill(
                            isPreviewLoop = isPreviewLoop,
                            manualOffsetMs = manualOffsetMs,
                            onClick = { showSyncAdjust = !showSyncAdjust }
                        )

                        VideoOverlayIconButton(
                            icon = if (isZoomFill) Icons.Rounded.FitScreen else Icons.Rounded.AspectRatio,
                            contentDescription = if (isZoomFill) "Fit Video" else "Fill Video",
                            isActive = isZoomFill,
                            onClick = onToggleZoomFill
                        )

                        VideoOverlayIconButton(
                            icon = Icons.Rounded.Tune,
                            contentDescription = "Adjust Video Sync",
                            isActive = showSyncAdjust || manualOffsetMs != 0L,
                            onClick = { showSyncAdjust = !showSyncAdjust }
                        )

                        if (hasMultipleCandidates) {
                            VideoOverlayIconButton(
                                icon = Icons.Rounded.VideoLibrary,
                                contentDescription = "Switch Video",
                                onClick = onOpenCandidatePicker
                            )
                        }

                        VideoOverlayIconButton(
                            icon = Icons.Rounded.FullscreenExit,
                            contentDescription = "Exit Fullscreen",
                            onClick = onDismiss
                        )
                    }

                    // Center transport
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(22.dp)
                    ) {
                        if (onSkipPrevious != null) {
                            VideoTransportCircleButton(
                                icon = Icons.Rounded.SkipPrevious,
                                contentDescription = "Previous Track",
                                size = 46.dp,
                                iconSize = 26.dp,
                                onClick = onSkipPrevious
                            )
                        }
                        VideoTransportCircleButton(
                            icon = Icons.Rounded.Replay10,
                            contentDescription = "Rewind 10 seconds",
                            size = 50.dp,
                            iconSize = 26.dp,
                            onClick = { onSeekDelta(-10_000L) }
                        )
                        VideoTransportCircleButton(
                            icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            size = 66.dp,
                            iconSize = 36.dp,
                            containerAlpha = 0.78f,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onTogglePlayPause()
                            }
                        )
                        VideoTransportCircleButton(
                            icon = Icons.Rounded.Forward10,
                            contentDescription = "Forward 10 seconds",
                            size = 50.dp,
                            iconSize = 26.dp,
                            onClick = { onSeekDelta(10_000L) }
                        )
                        if (onSkipNext != null) {
                            VideoTransportCircleButton(
                                icon = Icons.Rounded.SkipNext,
                                contentDescription = "Next Track",
                                size = 46.dp,
                                iconSize = 26.dp,
                                onClick = onSkipNext
                            )
                        }
                    }

                    // Bottom scrubber + sync adjust strip
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                                )
                            )
                            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 52.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (showSyncAdjust) {
                            VideoSyncAdjustStrip(
                                manualOffsetMs = manualOffsetMs,
                                isZoomFill = isZoomFill,
                                onAdjustOffset = onAdjustOffset,
                                onResetOffset = onResetOffset,
                                onToggleFill = onToggleZoomFill
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatVideoDuration(displayPosMs),
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium.tabularFigures()
                            )
                            Text(
                                text = "-${formatVideoDuration((safeDuration - displayPosMs).coerceAtLeast(0L))}",
                                color = Color.White.copy(alpha = 0.78f),
                                style = MaterialTheme.typography.labelMedium.tabularFigures()
                            )
                        }

                        // Sleek YouTube-style thin interactive video scrubber
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(28.dp)
                                .pointerInput(safeDuration) {
                                    detectTapGestures { offset ->
                                        val p = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        onSeekTo((p * safeDuration).toLong())
                                    }
                                }
                                .pointerInput(safeDuration) {
                                    detectHorizontalDragGestures(
                                        onDragStart = { offset ->
                                            isScrubbing = true
                                            scrubProgress = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        },
                                        onHorizontalDrag = { change, _ ->
                                            change.consume()
                                            scrubProgress = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        },
                                        onDragEnd = {
                                            onSeekTo((scrubProgress * safeDuration).toLong())
                                            isScrubbing = false
                                        },
                                        onDragCancel = { isScrubbing = false }
                                    )
                                },
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.28f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(displayProgress)
                                        .clip(CircleShape)
                                        .background(Color.White)
                                )
                            }
                            androidx.compose.foundation.layout.BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                val thumbSize = if (isScrubbing) 16.dp else 13.dp
                                val offsetX = (maxWidth - thumbSize) * displayProgress
                                Box(
                                    modifier = Modifier
                                        .padding(start = offsetX.coerceAtLeast(0.dp))
                                        .size(thumbSize)
                                        .clip(CircleShape)
                                        .background(Color.White)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoSyncStatusPill(
    isPreviewLoop: Boolean,
    manualOffsetMs: Long,
    onClick: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "video_sync_pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "video_sync_alpha"
    )
    val label = buildString {
        append(if (isPreviewLoop) "PREVIEW" else "SYNCED")
        if (manualOffsetMs != 0L) {
            val sec = manualOffsetMs / 1000f
            append(String.format(Locale.US, " %+.2fs", sec))
        }
    }
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.56f),
        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.20f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF00E676).copy(alpha = pulseAlpha))
            )
            Text(
                text = label,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp
                )
            )
        }
    }
}

@Composable
private fun VideoOverlayIconButton(
    icon: ImageVector,
    contentDescription: String,
    isActive: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (isActive) Color.White.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.52f),
        border = BorderStroke(0.8.dp, Color.White.copy(alpha = if (isActive) 0.45f else 0.18f)),
        modifier = Modifier.size(34.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun VideoTransportCircleButton(
    icon: ImageVector,
    contentDescription: String,
    size: Dp,
    iconSize: Dp,
    containerAlpha: Float = 0.54f,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Black.copy(alpha = containerAlpha),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.26f)),
        modifier = Modifier.size(size)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
private fun VideoSyncAdjustStrip(
    manualOffsetMs: Long,
    isZoomFill: Boolean,
    onAdjustOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onToggleFill: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.Black.copy(alpha = 0.68f),
        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.18f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VideoChipAction("-0.5s") { onAdjustOffset(-500L) }
                Text(
                    text = String.format(Locale.US, "Sync %+.2fs", manualOffsetMs / 1000f),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall.tabularFigures(),
                    modifier = Modifier.clickable(onClick = onResetOffset)
                )
                VideoChipAction("+0.5s") { onAdjustOffset(500L) }
            }
            VideoChipAction(if (isZoomFill) "Framing: Fill" else "Framing: Fit", onToggleFill)
        }
    }
}

@Composable
private fun VideoChipAction(
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = Color.White.copy(alpha = 0.16f)
    ) {
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun VideoDoubleTapFeedback(
    visible: Boolean,
    isForward: Boolean,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(100)) + scaleIn(EchoMotion.spatialFast(), initialScale = 0.86f),
        exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.92f),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(
                    RoundedCornerShape(
                        topStart = if (isForward) 56.dp else 20.dp,
                        bottomStart = if (isForward) 56.dp else 20.dp,
                        topEnd = if (isForward) 20.dp else 56.dp,
                        bottomEnd = if (isForward) 20.dp else 56.dp
                    )
                )
                .background(Color.Black.copy(alpha = 0.52f)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = if (isForward) Icons.Rounded.Forward10 else Icons.Rounded.Replay10,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (isForward) "+10s" else "-10s",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

@Composable
private fun VideoCandidatePickerDialog(
    candidates: List<MusicVideoResult>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Choose Music Video", fontWeight = FontWeight.Bold)
        },
        text = {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                itemsIndexed(candidates) { idx, item ->
                    val isSelected = idx == selectedIndex
                    Surface(
                        onClick = { onSelect(idx) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildString {
                                        if (item.artistName.isNotBlank()) append(item.artistName)
                                        if (item.durationMs > 0L) {
                                            if (isNotEmpty()) append(" • ")
                                            append(formatVideoDuration(item.durationMs))
                                        }
                                    }.ifBlank { item.source },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isSelected) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

private fun formatVideoDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%d:%02d", totalSec / 60L, totalSec % 60L)
}

package com.spotify.clone.ui.player

import android.os.SystemClock
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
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
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoMaterialKind
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.echoMaterial
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.designsystem.rememberEchoHaptics
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

private const val AUTO_HIDE_MS = 3_000L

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
    val haptics = rememberEchoHaptics()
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
    val latestVideoResult by rememberUpdatedState(videoResult)
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestOnVideoAspectRatioChange by rememberUpdatedState(onVideoAspectRatioChange)

    // Video adjustment & UI controls state
    var isZoomFill by remember { mutableStateOf(false) }
    var manualOffsetMs by remember(track.id) { mutableLongStateOf(0L) }
    var showSyncAdjustBar by remember { mutableStateOf(false) }
    var showCandidateDialog by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var isScrubbing by remember { mutableStateOf(false) }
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

    // Auto-hide controls after 3 s while playing (keep visible while paused, scrubbing or adjusting sync)
    LaunchedEffect(controlsVisible, isPlaying, showSyncAdjustBar, isFullscreen, isScrubbing) {
        if (!isFullscreen && controlsVisible && isPlaying && !showSyncAdjustBar && !isScrubbing) {
            delay(AUTO_HIDE_MS)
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
                    @Suppress("DEPRECATION")
                    val rotated = videoSize.unappliedRotationDegrees % 180 != 0
                    val aspect = if (rotated) h / w else w / h
                    if (aspect.isFinite() && aspect > 0f) {
                        latestOnVideoAspectRatioChange?.invoke(aspect.coerceIn(0.56f, 2.4f))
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
                    val result = latestVideoResult ?: return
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
                Lifecycle.Event.ON_RESUME -> if (latestIsPlaying && latestVideoResult != null) exoPlayer.play()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun triggerSeekDelta(deltaMs: Long) {
        haptics.perform(EchoHapticType.Selection)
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

    Box(
        modifier = modifier
            .clip(Echo.shapes.nowPlayingArt)
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        if (videoResult != null && !isFullscreen) {
            VideoSurface(exoPlayer, resizeMode, keepScreenOn = false)
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(videoResult) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = { offset ->
                                triggerSeekDelta(if (offset.x > size.width / 2f) SEEK_STEP_MS else -SEEK_STEP_MS)
                            }
                        )
                    }
            )
        }

        VideoDoubleTapFeedback(visible = doubleTapSide == SeekOverlaySide.REWIND, isForward = false, modifier = Modifier.align(Alignment.CenterStart).fillMaxWidth(FEEDBACK_WIDTH).fillMaxHeight(FEEDBACK_HEIGHT))
        VideoDoubleTapFeedback(visible = doubleTapSide == SeekOverlaySide.FORWARD, isForward = true, modifier = Modifier.align(Alignment.CenterEnd).fillMaxWidth(FEEDBACK_WIDTH).fillMaxHeight(FEEDBACK_HEIGHT))

        if (videoResult != null && !isLoading) {
            AnimatedVisibility(
                visible = controlsVisible || !isPlaying,
                enter = fadeIn(tween(EchoMotion.Fade)),
                exit = fadeOut(tween(EchoMotion.Fade)),
                modifier = Modifier.fillMaxSize()
            ) {
                VideoOverlay(
                    fullscreen = false,
                    title = null,
                    artist = "",
                    source = videoResult.source,
                    isPreviewLoop = isPreviewLoop,
                    isZoomFill = isZoomFill,
                    manualOffsetMs = manualOffsetMs,
                    hasMultipleCandidates = candidates.size > 1,
                    isPlaying = isPlaying,
                    positionMs = currentPositionMs,
                    durationMs = effectiveDurationMs,
                    showSyncAdjust = showSyncAdjustBar,
                    onToggleSyncAdjust = { showSyncAdjustBar = !showSyncAdjustBar },
                    onToggleZoomFill = { isZoomFill = !isZoomFill },
                    onAdjustOffset = { delta -> manualOffsetMs = (manualOffsetMs + delta).coerceIn(-MAX_MANUAL_OFFSET_MS, MAX_MANUAL_OFFSET_MS) },
                    onResetOffset = { manualOffsetMs = 0L },
                    onOpenCandidatePicker = { showCandidateDialog = true },
                    onToggleFullscreen = { isFullscreen = true },
                    onTogglePlayPause = onTogglePlayPause,
                    onSeekDelta = ::triggerSeekDelta,
                    onSeekTo = onSeekTo,
                    onSkipPrevious = null,
                    onSkipNext = null,
                    onScrubbingChange = { isScrubbing = it },
                    onMinimize = null,
                    onCloseVideo = onCloseVideo,
                )
            }
        }

        // Always keep a one-tap Back to Album Art button reachable while video is loading or controls auto-hide.
        if (!isFullscreen && onCloseVideo != null && (isLoading || (videoResult != null && !controlsVisible && isPlaying))) {
            EchoIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back to album art",
                onClick = onCloseVideo,
                style = EchoIconButtonStyle.OnArt,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(Echo.spacing.s2),
            )
        }

        if (isLoading || (videoResult != null && isBuffering && !isReady)) {
            CircularProgressIndicator(
                color = Echo.colors.onArt,
                strokeWidth = Echo.spacing.space2,
                modifier = Modifier.size(Echo.spacing.s8),
            )
        } else if (videoResult == null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Echo.spacing.s2),
                modifier = Modifier.padding(Echo.spacing.s4)
            ) {
                Text(
                    text = "Music video unavailable for this track",
                    color = Echo.colors.onArtSecondary,
                    style = Echo.type.subhead,
                )
                onCloseVideo?.let { close -> EchoChip("Back to album art", selected = false, onClick = close) }
            }
        }
    }

    if (!isFullscreen && showCandidateDialog && candidates.size > 1) {
        VideoCandidatePickerSheet(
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
            durationMs = effectiveDurationMs,
            isPlaying = isPlaying,
            isZoomFill = isZoomFill,
            isPreviewLoop = isPreviewLoop,
            manualOffsetMs = manualOffsetMs,
            hasMultipleCandidates = candidates.size > 1,
            showCandidateDialog = showCandidateDialog,
            candidates = candidates,
            selectedIdx = selectedIdx,
            onSelectCandidate = { idx ->
                selectedIdx = idx
                showCandidateDialog = false
            },
            onDismissCandidatePicker = { showCandidateDialog = false },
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
            onSeekDelta = ::triggerSeekDelta,
            onSkipPrevious = onSkipPrevious,
            onSkipNext = onSkipNext,
            onToggleZoomFill = { isZoomFill = !isZoomFill },
            onAdjustOffset = { delta -> manualOffsetMs = (manualOffsetMs + delta).coerceIn(-MAX_MANUAL_OFFSET_MS, MAX_MANUAL_OFFSET_MS) },
            onResetOffset = { manualOffsetMs = 0L },
            onOpenCandidatePicker = { showCandidateDialog = true },
            onCloseVideo = onCloseVideo?.let { close -> { isFullscreen = false; close() } },
            onDismiss = { isFullscreen = false }
        )
    }
}

private const val SEEK_STEP_MS = 10_000L
private const val MAX_MANUAL_OFFSET_MS = 5_000L
private const val OFFSET_STEP_MS = 500L
private const val FEEDBACK_WIDTH = 0.38f
private const val FEEDBACK_HEIGHT = 0.82f
private const val SCRIM_TOP_ALPHA = 0.72f
private const val SCRIM_BOTTOM_ALPHA = 0.78f
private val PlayPauseVisual = Echo.spacing.s9 + Echo.spacing.s2
private val SkipVisual = Echo.spacing.s8
private val ScrimTopHeight = Echo.spacing.s10 + Echo.spacing.s3
private val ScrimBottomHeight = Echo.spacing.s10 + Echo.spacing.s5 + Echo.spacing.s2

@OptIn(UnstableApi::class)
@Composable
private fun VideoSurface(exoPlayer: ExoPlayer, resizeMode: Int, keepScreenOn: Boolean) {
    AndroidView(
        factory = { ctx ->
            (LayoutInflater.from(ctx).inflate(
                R.layout.view_splash_player,
                android.widget.FrameLayout(ctx),
                false
            ) as PlayerView).apply {
                useController = false
                isClickable = false
                isFocusable = false
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                setBackgroundColor(android.graphics.Color.BLACK)
                this.keepScreenOn = keepScreenOn
                this.resizeMode = resizeMode
                player = exoPlayer
            }
        },
        update = { view ->
            if (view.player !== exoPlayer) view.player = exoPlayer
            if (view.resizeMode != resizeMode) view.resizeMode = resizeMode
        },
        modifier = Modifier.fillMaxSize()
    )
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
    showCandidateDialog: Boolean,
    candidates: List<MusicVideoResult>,
    selectedIdx: Int,
    onSelectCandidate: (Int) -> Unit,
    onDismissCandidatePicker: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekDelta: (Long) -> Unit,
    onSkipPrevious: (() -> Unit)?,
    onSkipNext: (() -> Unit)?,
    onToggleZoomFill: () -> Unit,
    onAdjustOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onOpenCandidatePicker: () -> Unit,
    onCloseVideo: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var controlsVisible by remember { mutableStateOf(true) }
    var showSyncAdjust by remember { mutableStateOf(false) }
    var isScrubbing by remember { mutableStateOf(false) }

    LaunchedEffect(controlsVisible, isPlaying, isScrubbing, showSyncAdjust) {
        if (controlsVisible && isPlaying && !isScrubbing && !showSyncAdjust) {
            delay(AUTO_HIDE_MS)
            controlsVisible = false
        }
    }
    val resizeMode = if (isZoomFill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        BackHandler(onBack = onDismiss)
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            VideoSurface(exoPlayer, resizeMode, keepScreenOn = true)
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = { offset -> onSeekDelta(if (offset.x > size.width / 2f) SEEK_STEP_MS else -SEEK_STEP_MS) }
                        )
                    }
            )
            AnimatedVisibility(
                visible = controlsVisible || !isPlaying,
                enter = fadeIn(tween(EchoMotion.Fade)),
                exit = fadeOut(tween(EchoMotion.Fade)),
                modifier = Modifier.fillMaxSize()
            ) {
                VideoOverlay(
                    fullscreen = true,
                    title = track.title,
                    artist = track.artistName,
                    source = videoResult.source,
                    isPreviewLoop = isPreviewLoop,
                    isZoomFill = isZoomFill,
                    manualOffsetMs = manualOffsetMs,
                    hasMultipleCandidates = hasMultipleCandidates,
                    isPlaying = isPlaying,
                    positionMs = currentPositionMs,
                    durationMs = durationMs,
                    showSyncAdjust = showSyncAdjust,
                    onToggleSyncAdjust = { showSyncAdjust = !showSyncAdjust },
                    onToggleZoomFill = onToggleZoomFill,
                    onAdjustOffset = onAdjustOffset,
                    onResetOffset = onResetOffset,
                    onOpenCandidatePicker = onOpenCandidatePicker,
                    onToggleFullscreen = onDismiss,
                    onTogglePlayPause = onTogglePlayPause,
                    onSeekDelta = onSeekDelta,
                    onSeekTo = onSeekTo,
                    onSkipPrevious = onSkipPrevious,
                    onSkipNext = onSkipNext,
                    onScrubbingChange = { isScrubbing = it },
                    onMinimize = onDismiss,
                    onCloseVideo = onCloseVideo,
                )
            }
            if (showCandidateDialog && candidates.size > 1) {
                VideoCandidatePickerSheet(
                    candidates = candidates,
                    selectedIndex = selectedIdx,
                    onSelect = onSelectCandidate,
                    onDismiss = onDismissCandidatePicker,
                )
            }
        }
    }
}

/**
 * Video controls (spec 5.7): a centred play/pause with 10 s skips either side, a 4 dp scrubber with times
 * at the bottom, and one overflow menu at the top-trailing corner (framing, sync, source, fullscreen).
 * The source and preview caption live in the menu header, not on the picture.
 */
@Composable
private fun VideoOverlay(
    fullscreen: Boolean,
    title: String?,
    artist: String,
    source: String,
    isPreviewLoop: Boolean,
    isZoomFill: Boolean,
    manualOffsetMs: Long,
    hasMultipleCandidates: Boolean,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    showSyncAdjust: Boolean,
    onToggleSyncAdjust: () -> Unit,
    onToggleZoomFill: () -> Unit,
    onAdjustOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onOpenCandidatePicker: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekDelta: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipPrevious: (() -> Unit)?,
    onSkipNext: (() -> Unit)?,
    onScrubbingChange: (Boolean) -> Unit,
    onMinimize: (() -> Unit)?,
    onCloseVideo: (() -> Unit)? = null,
) {
    val c = Echo.colors
    var menuOpen by remember { mutableStateOf(false) }
    val frame = if (fullscreen) Modifier.systemBarsPadding().displayCutoutPadding() else Modifier

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(ScrimTopHeight)
                .background(Color.Black.copy(alpha = 0.42f))
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(ScrimBottomHeight)
                .background(Color.Black.copy(alpha = 0.56f))
        )
        Box(Modifier.fillMaxSize().then(frame)) {
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = Echo.spacing.s2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onMinimize != null) {
                    EchoIconButton(Icons.Rounded.KeyboardArrowDown, "Minimize fullscreen", onMinimize, style = EchoIconButtonStyle.OnArt)
                } else if (onCloseVideo != null) {
                    EchoIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back to album art", onCloseVideo, style = EchoIconButtonStyle.OnArt)
                }
                Column(Modifier.weight(1f).padding(horizontal = Echo.spacing.s2)) {
                    if (title != null) {
                        Text(title, style = Echo.type.headline, color = c.onArt, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(artist, style = Echo.type.footnote, color = c.onArtSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Box {
                    EchoIconButton(Icons.Rounded.MoreHoriz, "Video options", { menuOpen = true }, style = EchoIconButtonStyle.OnArt)
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        Text(
                            buildString {
                                append(source)
                                append(" · ")
                                append(if (isZoomFill) "Fill" else "Fit")
                                if (isPreviewLoop) append(" · Preview")
                            },
                            style = Echo.type.footnote,
                            color = c.textSecondary,
                            modifier = Modifier.padding(horizontal = Echo.spacing.s4, vertical = Echo.spacing.s2),
                        )
                        if (onCloseVideo != null) {
                            DropdownMenuItem(
                                leadingIcon = { Icon(Icons.Rounded.Album, null) },
                                text = { Text("Back to album art") },
                                onClick = { menuOpen = false; onCloseVideo() },
                            )
                        }
                        DropdownMenuItem(
                            leadingIcon = { Icon(if (isZoomFill) Icons.Rounded.FitScreen else Icons.Rounded.AspectRatio, null) },
                            text = { Text(if (isZoomFill) "Fit to frame" else "Fill frame") },
                            onClick = { menuOpen = false; onToggleZoomFill() },
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Rounded.Tune, null) },
                            text = { Text(if (manualOffsetMs == 0L) "Adjust sync" else String.format(Locale.US, "Adjust sync (%+.2f s)", manualOffsetMs / 1000f)) },
                            onClick = { menuOpen = false; onToggleSyncAdjust() },
                        )
                        if (hasMultipleCandidates) {
                            DropdownMenuItem(
                                leadingIcon = { Icon(Icons.Rounded.VideoLibrary, null) },
                                text = { Text("Choose another video") },
                                onClick = { menuOpen = false; onOpenCandidatePicker() },
                            )
                        }
                        DropdownMenuItem(
                            leadingIcon = { Icon(if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, null) },
                            text = { Text(if (fullscreen) "Exit fullscreen" else "Fullscreen") },
                            onClick = { menuOpen = false; onToggleFullscreen() },
                        )
                    }
                }
            }

            if (!showSyncAdjust) {
                Row(
                    Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s4)
                ) {
                    if (onSkipPrevious != null) EchoIconButton(Icons.Rounded.SkipPrevious, "Previous track", onSkipPrevious, style = EchoIconButtonStyle.OnArt)
                    EchoIconButton(Icons.Rounded.Replay10, "Rewind 10 seconds", { onSeekDelta(-SEEK_STEP_MS) }, style = EchoIconButtonStyle.OnArt)
                    Box(
                        Modifier
                            .size(PlayPauseVisual)
                            .echoMaterial(EchoMaterialKind.OnArt, CircleShape)
                            .echoPress(haptic = EchoHapticType.Light, onClick = onTogglePlayPause),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = c.onArt,
                            modifier = Modifier.size(SkipVisual),
                        )
                    }
                    EchoIconButton(Icons.Rounded.Forward10, "Forward 10 seconds", { onSeekDelta(SEEK_STEP_MS) }, style = EchoIconButtonStyle.OnArt)
                    if (onSkipNext != null) EchoIconButton(Icons.Rounded.SkipNext, "Next track", onSkipNext, style = EchoIconButtonStyle.OnArt)
                }
            }

            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = Echo.spacing.s4, vertical = Echo.spacing.s2),
            ) {
                if (showSyncAdjust) {
                    VideoSyncAdjustStrip(manualOffsetMs, isZoomFill, onAdjustOffset, onResetOffset, onToggleZoomFill)
                }
                VideoScrubber(positionMs, durationMs, onSeekTo, onScrubbingChange)
            }
        }
    }
}

/** 4 dp track (8 dp while dragging), no thumb, elapsed and remaining times underneath. */
@Composable
private fun VideoScrubber(
    positionMs: Long,
    durationMs: Long,
    onSeekTo: (Long) -> Unit,
    onScrubbingChange: (Boolean) -> Unit,
) {
    val c = Echo.colors
    var scrubbing by remember { mutableStateOf(false) }
    var scrubProgress by remember { mutableFloatStateOf(0f) }
    val safeDuration = durationMs.coerceAtLeast(1L)
    val shown = if (scrubbing) scrubProgress else (positionMs.toFloat() / safeDuration).coerceIn(0f, 1f)
    val shownMs = (shown * safeDuration).toLong()
    val thickness by animateDpAsState(if (scrubbing) Echo.spacing.s2 else Echo.spacing.s1, EchoMotion.snappy(), label = "video_scrub")

    Box(
        Modifier
            .fillMaxWidth()
            .height(Echo.spacing.minHitArea)
            .pointerInput(safeDuration) {
                detectTapGestures { offset -> onSeekTo((offset.x / size.width.toFloat()).coerceIn(0f, 1f).times(safeDuration).toLong()) }
            }
            .pointerInput(safeDuration) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        scrubbing = true
                        onScrubbingChange(true)
                        scrubProgress = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        scrubProgress = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        onSeekTo((scrubProgress * safeDuration).toLong())
                        scrubbing = false
                        onScrubbingChange(false)
                    },
                    onDragCancel = {
                        scrubbing = false
                        onScrubbingChange(false)
                    },
                )
            }
            .semantics {
                contentDescription = "Video position"
                progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..1f)
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxWidth().height(thickness).clip(Echo.shapes.pill).background(c.onArt.copy(alpha = TRACK_ALPHA))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(shown).clip(Echo.shapes.pill).background(c.onArt))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatVideoDuration(shownMs), style = Echo.type.caption1.tabularFigures(), color = c.onArt)
        Text("-" + formatVideoDuration((safeDuration - shownMs).coerceAtLeast(0L)), style = Echo.type.caption1.tabularFigures(), color = c.onArtSecondary)
    }
}

private const val TRACK_ALPHA = 0.28f

@Composable
private fun VideoSyncAdjustStrip(
    manualOffsetMs: Long,
    isZoomFill: Boolean,
    onAdjustOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onToggleFill: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .echoMaterial(EchoMaterialKind.OnArt, Echo.shapes.card)
            .padding(horizontal = Echo.spacing.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        EchoChip("-0.5 s", selected = false, onClick = { onAdjustOffset(-OFFSET_STEP_MS) })
        EchoChip(String.format(Locale.US, "Sync %+.2f s", manualOffsetMs / 1000f), selected = manualOffsetMs != 0L, onClick = onResetOffset)
        EchoChip("+0.5 s", selected = false, onClick = { onAdjustOffset(OFFSET_STEP_MS) })
        EchoChip(if (isZoomFill) "Fill" else "Fit", selected = false, onClick = onToggleFill)
    }
}

@Composable
private fun VideoDoubleTapFeedback(
    visible: Boolean,
    isForward: Boolean,
    modifier: Modifier = Modifier
) {
    val c = Echo.colors
    val outer = Echo.radius.r28 * 2
    val inner = Echo.radius.r20
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(EchoMotion.Fade)),
        exit = fadeOut(tween(EchoMotion.Fade)),
        modifier = modifier
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(
                    RoundedCornerShape(
                        topStart = if (isForward) outer else inner,
                        bottomStart = if (isForward) outer else inner,
                        topEnd = if (isForward) inner else outer,
                        bottomEnd = if (isForward) inner else outer,
                    )
                )
                .background(Color.Black.copy(alpha = FEEDBACK_ALPHA)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    if (isForward) Icons.Rounded.Forward10 else Icons.Rounded.Replay10,
                    contentDescription = null,
                    tint = c.onArt,
                    modifier = Modifier.size(Echo.spacing.iconTransportSecondary),
                )
                Text(if (isForward) "+10 s" else "-10 s", color = c.onArt, style = Echo.type.footnote)
            }
        }
    }
}

private const val FEEDBACK_ALPHA = 0.52f

@Composable
private fun VideoCandidatePickerSheet(
    candidates: List<MusicVideoResult>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    EchoSheet(onDismiss = onDismiss, title = "Choose music video", trailingAction = EchoAction("Done", onDismiss)) {
        EchoGroupSection {
            candidates.forEachIndexed { idx, item ->
                row(
                    title = item.title,
                    subtitle = buildString {
                        if (item.artistName.isNotBlank()) append(item.artistName)
                        if (item.durationMs > 0L) {
                            if (isNotEmpty()) append(" · ")
                            append(formatVideoDuration(item.durationMs))
                        }
                    }.ifBlank { item.source },
                    onClick = { onSelect(idx) },
                    trailing = if (idx == selectedIndex) {
                        { Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = Echo.colors.accent) }
                    } else null,
                )
            }
        }
    }
}

private fun formatVideoDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%d:%02d", totalSec / 60L, totalSec % 60L)
}

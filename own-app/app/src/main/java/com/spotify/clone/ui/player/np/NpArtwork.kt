package com.spotify.clone.ui.player.np

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicVideo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.min
import com.spotify.clone.core.designsystem.ArtworkColors
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.rememberEchoHaptics
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.ui.player.SyncedVideoPlayer
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val PAUSED_SCALE = 0.86f
private const val SWAP_MS = 160
private const val SWIPE_DAMPING = 0.7f
private const val SWIPE_FRICTION = 0.992f
private const val MIN_ASPECT = 1.0f
private const val MAX_ASPECT = 2.45f

/**
 * Artwork region of Now Playing (spec 4.6 item 2): square art that settles to 0.86 while paused, a
 * horizontal swipe skips tracks, and a corner button swaps in the synced music video.
 */
@Composable
internal fun NpArtwork(
    track: Track,
    controller: MusicController,
    isPlaying: Boolean,
    playbackSpeed: Float,
    showVideo: Boolean,
    videoAspect: Float,
    onVideoAspect: (Float) -> Unit,
    onShowVideo: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    ambientGlow: Color = Color.Transparent,
) {
    val reduced = LocalReducedMotion.current
    val haptics = rememberEchoHaptics()
    val scope = rememberCoroutineScope()
    val offsetX = remember(track.id) { Animatable(0f) }
    val skipPx = with(LocalDensity.current) { Echo.spacing.s10.toPx() * 1.5f }
    val scale = animateFloatAsState(
        targetValue = if (isPlaying || showVideo) 1f else PAUSED_SCALE,
        animationSpec = if (reduced) tween(SWAP_MS) else EchoMotion.Smooth,
        label = "np_art_scale",
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (isPlaying && !showVideo && ambientGlow != Color.Transparent) 0.42f else 0f,
        animationSpec = EchoMotion.effects(),
        label = "np_art_glow",
    )

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val regionHeight = maxHeight
        val artSize = min(maxWidth, regionHeight)
        val artPx = with(LocalDensity.current) { artSize.toPx() }.coerceAtLeast(1f)
        Box(
            Modifier
                .fillMaxSize()
                .then(
                    if (showVideo) Modifier else Modifier.pointerInput(track.id) {
                        val tracker = VelocityTracker()
                        detectHorizontalDragGestures(
                            onDragStart = { tracker.resetTracking() },
                            onDragCancel = { scope.launch { offsetX.animateTo(0f, EchoMotion.Momentum) } },
                            onDragEnd = {
                                val v = tracker.calculateVelocity().x
                                val projected = offsetX.value + EchoMotion.projectMomentum(v, SWIPE_FRICTION)
                                scope.launch {
                                    when {
                                        projected < -skipPx -> { haptics.perform(EchoHapticType.Light); controller.skipNext() }
                                        projected > skipPx -> { haptics.perform(EchoHapticType.Light); controller.skipPrevious() }
                                    }
                                    offsetX.animateTo(0f, EchoMotion.Momentum, initialVelocity = v)
                                }
                            },
                            onHorizontalDrag = { change, drag ->
                                change.consume()
                                tracker.addPosition(change.uptimeMillis, change.position)
                                scope.launch { offsetX.snapTo(EchoMotion.rubberBand(offsetX.value + drag, size.width.toFloat(), SWIPE_DAMPING)) }
                            },
                        )
                    }
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (glowAlpha > 0.01f) {
                Canvas(
                    Modifier
                        .size(artSize * 1.24f)
                        .graphicsLayer {
                            alpha = glowAlpha
                            translationX = offsetX.value * 0.5f
                            val s = scale.value
                            scaleX = s
                            scaleY = s
                        },
                ) {
                    val r = size.minDimension / 2f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(ambientGlow.copy(alpha = 0.65f), Color.Transparent),
                            center = center,
                            radius = r,
                        ),
                        radius = r,
                        center = center,
                    )
                }
            }
            AnimatedContent(
                targetState = track,
                contentKey = { it.id },
                transitionSpec = {
                    if (reduced) {
                        fadeIn(tween(SWAP_MS)) togetherWith fadeOut(tween(SWAP_MS))
                    } else {
                        (fadeIn(tween(220)) + scaleIn(EchoMotion.smooth(), initialScale = 0.94f)) togetherWith
                            (fadeOut(tween(SWAP_MS)) + scaleOut(tween(SWAP_MS), targetScale = 0.94f))
                    }
                },
                label = "np_art_swap",
            ) { current ->
                val frame = if (showVideo) {
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = regionHeight)
                        .aspectRatio(videoAspect.coerceIn(MIN_ASPECT, MAX_ASPECT))
                } else Modifier.size(artSize)
                Box(
                    frame
                        .animateContentSize(if (reduced) tween<IntSize>(SWAP_MS) else EchoMotion.smooth<IntSize>())
                        .graphicsLayer {
                            val dragRatio = (offsetX.value / artPx).coerceIn(-1f, 1f)
                            val dragScale = if (reduced) 1f else 1f - abs(dragRatio) * 0.05f
                            scaleX = scale.value * dragScale
                            scaleY = scale.value * dragScale
                            translationX = offsetX.value
                            if (!reduced) {
                                rotationZ = dragRatio * 5.5f
                            }
                            alpha = 1f - abs(dragRatio) * 0.18f
                        }
                        .shadow(Echo.spacing.s6, Echo.shapes.nowPlayingArt, clip = false)
                        .clip(Echo.shapes.nowPlayingArt)
                        .background(if (showVideo) Color.Black else Echo.colors.surfaceRaised),
                ) {
                    if (showVideo) {
                        val pos by controller.positionState.collectAsState()
                        SyncedVideoPlayer(
                            track = current,
                            currentPositionMs = pos.currentPositionMs,
                            durationMs = if (pos.durationMs > 0L) pos.durationMs else current.durationMs,
                            isPlaying = isPlaying,
                            playbackSpeed = playbackSpeed,
                            onTogglePlayPause = controller::togglePlayPause,
                            onSeekTo = controller::seekTo,
                            onSkipPrevious = controller::skipPrevious,
                            onSkipNext = controller::skipNext,
                            onVideoAspectRatioChange = onVideoAspect,
                            onCloseVideo = { onShowVideo(false) },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        EchoArtworkImage(
                            imageUrl = current.coverArtUrl,
                            contentDescription = current.albumName,
                            seedKey = "${current.title}_${current.artistName}",
                            iconSize = Echo.spacing.s10,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            if (!showVideo) {
                EchoIconButton(
                    icon = Icons.Rounded.MusicVideo,
                    contentDescription = "Show music video",
                    onClick = { onShowVideo(true) },
                    style = EchoIconButtonStyle.OnArt,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = (regionHeight - artSize) / 2)
                        .padding(Echo.spacing.s1),
                )
            }
        }
    }
}

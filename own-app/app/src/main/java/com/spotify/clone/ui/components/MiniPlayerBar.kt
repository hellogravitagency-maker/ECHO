package com.spotify.clone.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoChromeFontScale
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoInsets
import com.spotify.clone.core.designsystem.EchoMarqueeText
import com.spotify.clone.core.designsystem.EchoMaterialEdge
import com.spotify.clone.core.designsystem.EchoMaterialKind
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoSpacing
import com.spotify.clone.core.designsystem.LivingEqualizer
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.echoChromeShadow
import com.spotify.clone.core.designsystem.echoMaterial
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.designsystem.emphasized
import com.spotify.clone.core.designsystem.rememberAnimatedArtworkColors
import com.spotify.clone.core.designsystem.rememberEchoHaptics
import com.spotify.clone.core.model.PlaybackState
import com.spotify.clone.core.model.PositionState
import com.spotify.clone.ui.common.adaptiveContentWidth
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val GlyphEnterScale = 0.8f
private val MiniCornerRadius = 22.dp
private val MiniArtworkPadding = 9.dp
private val MiniPlayPillSize = 36.dp
private val MiniPlayGlyphSize = 22.dp
private val MiniEqMaxHeight = 10.dp
private val MiniProgressHeight = 2.dp
private val MiniProgressBottomMargin = 3.dp

/**
 * Floating mini-player: 62 dp sculpted Liquid Glass container aligned with the bottom nav margins,
 * artwork-reactive ambient wash, concentric rounded-square art, live equalizer indicator,
 * tinted Play/Pause pill, Skip Next, and an inset rounded progress track.
 *
 * Gestures: tap or drag up expands, horizontal swipe skips, drag down past 56 dp dismisses.
 * [onCardBounds] feeds the container-transform into Now Playing; [compactProgress] hides Next while docked
 * beside the collapsed tab pill. [onToggleFavorite] is kept for API compatibility.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun MiniPlayerBar(
    playbackState: PlaybackState,
    onTogglePlayPause: () -> Unit,
    onClick: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit = {},
    onClose: (() -> Unit)? = null,
    onToggleFavorite: (() -> Unit)? = null,
    positionStateFlow: StateFlow<PositionState>? = null,
    bottomPadding: Dp = EchoSpacing.s0,
    onCardBounds: ((Rect) -> Unit)? = null,
    compactProgress: () -> Float = { 0f },
    modifier: Modifier = Modifier,
) {
    val track = playbackState.currentTrack ?: return
    val c = Echo.colors
    val reduced = LocalReducedMotion.current
    val haptics = rememberEchoHaptics()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val shape = remember { Echo.shapes.squircle(MiniCornerRadius) }
    val artworkRadius = remember { Echo.radius.nested(MiniCornerRadius, MiniArtworkPadding) }
    val artworkShape = remember { Echo.shapes.squircle(artworkRadius) }
    val artColors = rememberAnimatedArtworkColors(track)

    val offsetX = remember(track.id) { Animatable(0f) }
    val offsetY = remember(track.id) { Animatable(0f) }
    val skipPx = with(density) { EchoSpacing.s10.toPx() }
    val expandPx = with(density) { EchoSpacing.s8.toPx() }
    val dismissPx = with(density) { EchoSpacing.artRowLarge.toPx() }
    val maxRubberPx = with(density) { (EchoSpacing.s10 * 2).toPx() }
    val showNext by remember(compactProgress) { derivedStateOf { compactProgress() < 0.5f } }
    val isCompact by remember(compactProgress) { derivedStateOf { compactProgress() > 0.35f } }
    val positionState = positionStateFlow?.collectAsState()?.value
    val progressFraction = remember(positionState, playbackState.currentPositionMs, playbackState.durationMs, track.durationMs) {
        val posMs = positionState?.currentPositionMs ?: playbackState.currentPositionMs
        val durMs = (positionState?.durationMs ?: playbackState.durationMs).takeIf { it > 0L } ?: track.durationMs
        if (durMs > 0L) (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f) else 0f
    }

    val accentInk = remember(artColors, c.isDark, c.accent) {
        if (c.isDark) lerp(c.accent, artColors.lyricsActive(4.5f), 0.6f)
        else c.accent
    }
    val washTarget = artColors.vibrantAccent.copy(
        alpha = when {
            c.isDark && playbackState.isPlaying -> 0.17f
            c.isDark -> 0.10f
            playbackState.isPlaying -> 0.10f
            else -> 0.06f
        },
    )
    val washColor by animateColorAsState(
        targetValue = washTarget,
        animationSpec = EchoMotion.effects(),
        label = "mini_ambient_wash",
    )
    val playPillBg by animateColorAsState(
        targetValue = if (playbackState.isPlaying) {
            accentInk.copy(alpha = if (c.isDark) 0.22f else 0.14f)
        } else {
            c.fill
        },
        animationSpec = EchoMotion.effectsFast(),
        label = "mini_play_pill_bg",
    )
    val playPillBorder by animateColorAsState(
        targetValue = if (playbackState.isPlaying) {
            accentInk.copy(alpha = if (c.isDark) 0.38f else 0.28f)
        } else {
            Color.Transparent
        },
        animationSpec = EchoMotion.effectsFast(),
        label = "mini_play_pill_border",
    )
    val specularRim = remember(c.isDark, c.separator) {
        Brush.verticalGradient(
            listOf(
                if (c.isDark) Color.White.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.85f),
                if (c.isDark) Color.White.copy(alpha = 0.05f) else c.separator.copy(alpha = 0.45f),
            ),
        )
    }

    Box(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.systemBars.union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
            )
            .padding(horizontal = EchoInsets.miniPlayerSideMargin)
            .padding(bottom = bottomPadding),
        contentAlignment = Alignment.Center,
    ) {
        EchoChromeFontScale {
            Box(
                Modifier
                    .adaptiveContentWidth()
                    .fillMaxWidth()
                    .height(EchoInsets.miniPlayerHeight)
                    .then(if (onCardBounds != null) Modifier.onGloballyPositioned { onCardBounds(it.boundsInRoot()) } else Modifier)
                    .graphicsLayer {
                        translationX = offsetX.value
                        translationY = offsetY.value
                        if (!reduced) {
                            rotationZ = (offsetX.value / skipPx).coerceIn(-1.5f, 1.5f) * 1.1f
                        }
                        alpha = (1f - (abs(offsetX.value) + offsetY.value.coerceAtLeast(0f)) / (skipPx * 4f)).coerceIn(0.55f, 1f)
                    }
                    .echoChromeShadow(shape)
                    .echoMaterial(EchoMaterialKind.Chrome, shape, edge = EchoMaterialEdge.None)
                    .drawBehind {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                0f to washColor,
                                0.55f to washColor.copy(alpha = washColor.alpha * 0.35f),
                                1f to Color.Transparent,
                                startX = 0f,
                                endX = size.width,
                            ),
                        )
                    }
                    .border(0.75.dp, specularRim, shape)
                    .clip(shape)
                    .pointerInput(track.id) {
                        val velocityTracker = VelocityTracker()
                        detectDragGestures(
                            onDragStart = { velocityTracker.resetTracking() },
                            onDragCancel = {
                                scope.launch {
                                    launch { offsetX.animateTo(0f, EchoMotion.Smooth) }
                                    launch { offsetY.animateTo(0f, EchoMotion.Smooth) }
                                }
                            },
                            onDragEnd = {
                                val vel = velocityTracker.calculateVelocity()
                                val projectedX = offsetX.value + EchoMotion.projectMomentum(vel.x, 0.992f)
                                val projectedY = offsetY.value + EchoMotion.projectMomentum(vel.y, 0.992f)
                                when {
                                    onClose != null && (offsetY.value > dismissPx || projectedY > dismissPx * 2f) -> {
                                        haptics.perform(EchoHapticType.Confirm)
                                        onClose()
                                    }
                                    projectedY < -expandPx || offsetY.value < -expandPx -> {
                                        onClick()
                                        scope.launch {
                                            launch { offsetX.animateTo(0f, EchoMotion.Smooth) }
                                            launch { offsetY.animateTo(0f, EchoMotion.Smooth) }
                                        }
                                    }
                                    projectedX < -skipPx || offsetX.value < -skipPx -> {
                                        haptics.perform(EchoHapticType.Light)
                                        onSkipNext()
                                        scope.launch {
                                            launch { offsetX.animateTo(0f, EchoMotion.Momentum, initialVelocity = vel.x) }
                                            launch { offsetY.animateTo(0f, EchoMotion.Smooth) }
                                        }
                                    }
                                    projectedX > skipPx || offsetX.value > skipPx -> {
                                        haptics.perform(EchoHapticType.Light)
                                        onSkipPrevious()
                                        scope.launch {
                                            launch { offsetX.animateTo(0f, EchoMotion.Momentum, initialVelocity = vel.x) }
                                            launch { offsetY.animateTo(0f, EchoMotion.Smooth) }
                                        }
                                    }
                                    else -> scope.launch {
                                        launch { offsetX.animateTo(0f, EchoMotion.Smooth, initialVelocity = vel.x) }
                                        launch { offsetY.animateTo(0f, EchoMotion.Smooth, initialVelocity = vel.y) }
                                    }
                                }
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                scope.launch {
                                    val rawX = offsetX.value + dragAmount.x
                                    val rawY = offsetY.value + dragAmount.y
                                    offsetX.snapTo(EchoMotion.rubberBand(rawX, maxRubberPx, 0.72f))
                                    offsetY.snapTo(
                                        if (rawY < 0f) -EchoMotion.rubberBand(abs(rawY), maxRubberPx * 0.65f, 0.65f)
                                        else EchoMotion.rubberBand(rawY, maxRubberPx, 0.55f),
                                    )
                                }
                            },
                        )
                    }
                    .echoPress(haptic = EchoHapticType.Selection, onClickLabel = "Open now playing", onClick = onClick)
                    .semantics {
                        customActions = listOf(
                            CustomAccessibilityAction("Previous track") { onSkipPrevious(); true },
                            CustomAccessibilityAction("Next track") { onSkipNext(); true },
                        )
                    },
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(EchoInsets.miniPlayerHeight)
                        .padding(start = MiniArtworkPadding, end = EchoSpacing.s1),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedContent(
                        targetState = track,
                        contentKey = { it.id },
                        transitionSpec = {
                            if (reduced) {
                                fadeIn(tween(EchoMotion.ReducedMotionFade)) togetherWith fadeOut(tween(EchoMotion.DurationPress))
                            } else {
                                (fadeIn(tween(EchoMotion.Fade)) + slideInHorizontally(EchoMotion.snappy()) { it / 12 }) togetherWith
                                    (fadeOut(tween(EchoMotion.DurationPress)) + slideOutHorizontally(tween(EchoMotion.DurationPress)) { -it / 12 })
                            }
                        },
                        modifier = Modifier.weight(1f),
                        label = "mini_player_track",
                    ) { current ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(EchoSpacing.artMini)
                                    .clip(artworkShape)
                                    .border(
                                        width = EchoSpacing.hairline,
                                        color = if (c.isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.07f),
                                        shape = artworkShape,
                                    ),
                            ) {
                                EchoArtworkImage(
                                    imageUrl = current.coverArtUrl,
                                    contentDescription = null,
                                    seedKey = "${current.title}_${current.artistName}",
                                    iconSize = EchoSpacing.iconDefault,
                                    cornerRadius = artworkRadius,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Spacer(Modifier.width(EchoSpacing.s3))
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(1.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    EchoMarqueeText(
                                        text = current.title,
                                        style = Echo.type.subhead.emphasized(),
                                        color = c.textPrimary,
                                        enabled = playbackState.isPlaying,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    AnimatedVisibility(
                                        visible = playbackState.isPlaying && !isCompact,
                                        enter = fadeIn(EchoMotion.effectsFast()) + expandHorizontally(EchoMotion.snappy()),
                                        exit = fadeOut(tween(EchoMotion.DurationPress)) + shrinkHorizontally(EchoMotion.snappy()),
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Spacer(Modifier.width(6.dp))
                                            LivingEqualizer(
                                                isPlaying = true,
                                                barCount = 3,
                                                barWidth = 2.dp,
                                                barSpacing = 1.5.dp,
                                                maxHeight = MiniEqMaxHeight,
                                                minHeight = 2.dp,
                                                barColor = accentInk,
                                            )
                                        }
                                    }
                                }
                                Text(
                                    playbackState.errorMessage ?: current.artistName,
                                    style = Echo.type.footnote,
                                    color = if (playbackState.errorMessage != null) c.danger else c.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.width(EchoSpacing.s2))

                    MiniTransport(
                        onClick = onTogglePlayPause,
                        description = if (playbackState.isPlaying) "Pause" else "Play",
                        haptic = EchoHapticType.Light,
                    ) {
                        Box(
                            Modifier
                                .size(MiniPlayPillSize)
                                .clip(CircleShape)
                                .background(playPillBg)
                                .border(EchoSpacing.hairline, playPillBorder, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (playbackState.isLoading && !playbackState.isPlaying) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = accentInk,
                                    strokeWidth = EchoSpacing.s1 / 2,
                                    trackColor = Color.Transparent,
                                )
                            } else {
                                AnimatedContent(
                                    targetState = playbackState.isPlaying,
                                    transitionSpec = {
                                        if (reduced) {
                                            fadeIn(tween(EchoMotion.ReducedMotionFade)) togetherWith fadeOut(tween(EchoMotion.DurationPress))
                                        } else {
                                            (fadeIn(tween(EchoMotion.DurationPress)) + scaleIn(EchoMotion.snappy(), GlyphEnterScale)) togetherWith
                                                (fadeOut(tween(EchoMotion.DurationPress)) + scaleOut(tween(EchoMotion.DurationPress), GlyphEnterScale))
                                        }
                                    },
                                    label = "mini_play_glyph",
                                ) { playing ->
                                    Icon(
                                        imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = if (playing && !c.isDark) c.accent else c.textPrimary,
                                        modifier = Modifier.size(MiniPlayGlyphSize),
                                    )
                                }
                            }
                        }
                    }
                    if (showNext) {
                        MiniTransport(onClick = onSkipNext, description = "Next", haptic = null) {
                            TransportGlyph(Icons.Rounded.SkipNext)
                        }
                    }
                }

                // Inset rounded progress track safely tucked past the card's corner curvature
                val trackColor = if (c.isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
                Canvas(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = MiniCornerRadius)
                        .padding(bottom = MiniProgressBottomMargin)
                        .height(MiniProgressHeight),
                ) {
                    val radius = CornerRadius(size.height / 2f, size.height / 2f)
                    drawRoundRect(color = trackColor, size = size, cornerRadius = radius)
                    val fillW = size.width * progressFraction
                    if (fillW > 0f) {
                        drawRoundRect(
                            brush = Brush.horizontalGradient(listOf(c.accent, accentInk)),
                            topLeft = Offset.Zero,
                            size = Size(fillW.coerceAtLeast(size.height), size.height),
                            cornerRadius = radius,
                        )
                    }
                }
            }
        }
    }
}

/** 44 dp hit area; secondary transport glyph is 24 dp. */
@Composable
private fun MiniTransport(
    onClick: () -> Unit,
    description: String,
    haptic: EchoHapticType?,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier
            .size(EchoSpacing.minHitArea)
            .echoPress(pressedScale = 0.92f, haptic = haptic, onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun TransportGlyph(icon: ImageVector) {
    Icon(icon, contentDescription = null, tint = Echo.colors.textPrimary, modifier = Modifier.size(EchoSpacing.iconDefault))
}

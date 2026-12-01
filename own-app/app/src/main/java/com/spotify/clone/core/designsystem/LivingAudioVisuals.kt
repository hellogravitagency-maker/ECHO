package com.spotify.clone.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.pointer.pointerInput
import com.spotify.clone.ui.common.rememberAmbientAnimationsAllowed
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val AMBIENT_PHASE_MS = 14_000
private const val AMBIENT_IMAGE_ALPHA = 0.6f
private val AMBIENT_BLUR_RADIUS = 64.dp

/**
 * Now Playing backdrop (spec 4.6). Pure monochrome solid canvas matching the active Light (white)
 * or Dark (black) theme with zero color gradients. When [animated] is enabled and blur is supported,
 * renders a very subtle monochrome frosted artwork hint behind the solid scrim.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun EchoAmbientBackground(
    artworkColors: ArtworkColors,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    artworkUrl: String? = null,
    animated: Boolean = false,
) {
    val c = Echo.colors
    val blurOk = rememberEchoBlurCapable() && !LocalEchoReduceTransparency.current
    Box(modifier.background(c.bg)) {
        if (animated && blurOk && !artworkUrl.isNullOrBlank()) {
            EchoArtworkImage(
                imageUrl = artworkUrl,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(AMBIENT_BLUR_RADIUS)
                    .graphicsLayer { alpha = if (c.isDark) 0.12f else 0.06f },
            )
            Box(Modifier.fillMaxSize().background(c.bg.copy(alpha = 0.75f)))
        }
    }
}

/** Single-line title that scrolls only while [enabled] and motion is not reduced; otherwise it truncates. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EchoMarqueeText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    fontWeight: FontWeight? = null,
    enabled: Boolean = true
) {
    val scrolls = enabled && !LocalReducedMotion.current
    Text(
        text = text,
        color = color,
        style = style,
        fontWeight = fontWeight ?: style.fontWeight,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = if (scrolls) {
            modifier.clipToBounds().basicMarquee(
                iterations = Int.MAX_VALUE,
                repeatDelayMillis = 1800,
                initialDelayMillis = 1200,
                velocity = Echo.spacing.s7,
            )
        } else modifier
    )
}

private val SwipeTrigger = 72.dp
private val SwipeMax = 104.dp

/**
 * Swipe a row right to queue it, left to like it. Haptic `Confirm` once when the threshold is crossed;
 * TalkBack gets the same two actions as custom actions. Vertical scrolls pass to the parent list.
 */
@Composable
fun SwipeableTrackRow(
    isFavorite: Boolean,
    onSwipeQueue: () -> Unit,
    onSwipeFavorite: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val c = Echo.colors
    val reduced = LocalReducedMotion.current
    val haptics = rememberEchoHaptics()
    val scope = rememberCoroutineScope()
    val currentQueue by rememberUpdatedState(onSwipeQueue)
    val currentFavorite by rememberUpdatedState(onSwipeFavorite)
    val triggerPx = with(LocalDensity.current) { SwipeTrigger.toPx() }
    val maxPx = with(LocalDensity.current) { SwipeMax.toPx() }
    val offsetX = remember { Animatable(0f) }
    var crossed by remember { mutableStateOf(false) }
    val actions = remember(isFavorite, onSwipeFavorite != null) {
        listOfNotNull(
            CustomAccessibilityAction("Add to queue") { currentQueue(); true },
            if (onSwipeFavorite != null) CustomAccessibilityAction(if (isFavorite) "Unlike" else "Like") { currentFavorite?.invoke(); true } else null,
        )
    }

    Box(modifier.fillMaxWidth().semantics { customActions = actions }) {
        SwipeRevealBackground(
            offsetProvider = { offsetX.value },
            triggerPx = triggerPx,
            isFavorite = isFavorite,
            canFavorite = onSwipeFavorite != null,
        )
        Box(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .pointerInput(onSwipeFavorite != null, reduced) {
                    var rawDrag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            crossed = false
                            rawDrag = 0f
                        },
                        onDragCancel = {
                            crossed = false
                            rawDrag = 0f
                            scope.launch { offsetX.animateTo(0f, EchoMotion.Snappy) }
                        },
                        onDragEnd = {
                            val x = offsetX.value
                            if (x >= triggerPx) currentQueue() else if (x <= -triggerPx) currentFavorite?.invoke()
                            crossed = false
                            rawDrag = 0f
                            scope.launch { offsetX.animateTo(0f, EchoMotion.Snappy) }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            rawDrag += dragAmount
                            val next = when {
                                rawDrag > 0f -> EchoMotion.rubberBand(rawDrag, maxPx, 0.82f)
                                currentFavorite != null && rawDrag < 0f -> -EchoMotion.rubberBand(abs(rawDrag), maxPx, 0.82f)
                                else -> 0f
                            }
                            scope.launch { offsetX.snapTo(if (reduced) next.coerceIn(-triggerPx, triggerPx) else next) }
                            val nowCrossed = abs(next) >= triggerPx
                            if (nowCrossed && !crossed) haptics.perform(EchoHapticType.Confirm)
                            crossed = nowCrossed
                        },
                    )
                }
        ) { content() }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.SwipeRevealBackground(
    offsetProvider: () -> Float,
    triggerPx: Float,
    isFavorite: Boolean,
    canFavorite: Boolean,
) {
    val c = Echo.colors
    val dx = offsetProvider()
    val revealWidth = with(LocalDensity.current) { abs(dx).toDp() }
    if (dx > 0f) {
        Row(
            Modifier.align(Alignment.CenterStart).fillMaxHeight().width(revealWidth).clipToBounds().background(c.accent).padding(horizontal = Echo.spacing.s5),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.QueueMusic,
                contentDescription = null,
                tint = c.onAccent,
                modifier = Modifier.size(Echo.spacing.iconDefault).graphicsLayer { alpha = (dx / triggerPx).coerceIn(0f, 1f) },
            )
        }
    }
    if (dx < 0f && canFavorite) {
        Row(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(revealWidth).clipToBounds().background(c.love).padding(horizontal = Echo.spacing.s5),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            Icon(
                if (isFavorite) Icons.Rounded.FavoriteBorder else Icons.Rounded.Favorite,
                contentDescription = null,
                tint = c.onArt,
                modifier = Modifier.size(Echo.spacing.iconDefault).graphicsLayer { alpha = (-dx / triggerPx).coerceIn(0f, 1f) },
            )
        }
    }
}

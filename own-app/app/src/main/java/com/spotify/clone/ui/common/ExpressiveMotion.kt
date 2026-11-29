package com.spotify.clone.ui.common

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/** Shared, Apple-calibrated critically-damped motion language. */
object ExpressiveMotion {
    const val Quick = 160
    const val Standard = 280
    const val Emphasized = 400

    fun <T> spatialFast() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 520f,
    )

    fun <T> spatialDefault() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 380f,
    )

    fun <T> spatialSlow() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 240f,
    )

    fun <T> spatialMomentum() = spring<T>(
        dampingRatio = 0.80f,
        stiffness = 340f,
    )

    fun <T> spatialSpring() = spatialDefault<T>()

    fun <T> effectsFast() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 650f,
    )

    fun <T> effectsDefault() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 420f,
    )

    fun <T> effectsSlow() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 260f,
    )

    fun <T> smoothSpring() = effectsDefault<T>()

    fun forwardEnter(): EnterTransition = slideInHorizontally(effectsDefault()) { it }
    fun forwardExit(): ExitTransition = slideOutHorizontally(effectsDefault()) { -it / 4 }
    fun backEnter(): EnterTransition = slideInHorizontally(effectsDefault()) { -it / 4 }
    fun backExit(): ExitTransition = slideOutHorizontally(effectsDefault()) { it }
}

@Composable
fun Modifier.expressivePressScale(
    interactionSource: MutableInteractionSource,
    targetScale: Float = 0.97f,
): Modifier {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) targetScale else 1f,
        animationSpec = if (isPressed) {
            androidx.compose.animation.core.tween(durationMillis = 90)
        } else {
            ExpressiveMotion.effectsFast()
        },
        label = "expressivePressScale",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

@Composable
fun Modifier.expressiveBounceClickable(
    enabled: Boolean = true,
    targetScale: Float = 0.97f,
    onClick: () -> Unit,
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    return this
        .expressivePressScale(interactionSource, targetScale)
        .clickable(
            interactionSource = interactionSource,
            indication = ripple(),
            enabled = enabled,
            onClick = onClick,
        )
}

/**
 * Allows pausing infinite ambient animations on off-screen pager pages or covered routes.
 */
val LocalAmbientAnimationsEnabled = staticCompositionLocalOf { true }

@Composable
fun AmbientAnimationsGate(
    visible: () -> Boolean,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalAmbientAnimationsEnabled provides visible()) {
        content()
    }
}

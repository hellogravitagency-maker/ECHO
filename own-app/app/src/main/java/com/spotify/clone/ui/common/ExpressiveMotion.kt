@file:Suppress("DEPRECATION")

package com.spotify.clone.ui.common

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.SpringSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.designsystem.echoPressScale

/**
 * Legacy motion helpers. The single motion system is [EchoMotion]; this object now delegates to it
 * (same stiffness values as before) and will be deleted in the cleanup package.
 */
@Deprecated("Use EchoMotion")
object ExpressiveMotion {
    const val Quick = 160
    const val Standard = 280
    const val Emphasized = 400

    fun <T> spatialFast(): SpringSpec<T> = EchoMotion.snappy()
    fun <T> spatialDefault(): SpringSpec<T> = EchoMotion.smooth()
    fun <T> spatialSlow(): SpringSpec<T> = EchoMotion.gentle()
    fun <T> spatialMomentum(): SpringSpec<T> = EchoMotion.momentum()
    fun <T> spatialSpring(): SpringSpec<T> = EchoMotion.smooth()
    fun <T> effectsFast(): SpringSpec<T> = EchoMotion.effectsFast()
    fun <T> effectsDefault(): SpringSpec<T> = EchoMotion.effectsDefault()
    fun <T> effectsSlow(): SpringSpec<T> = EchoMotion.gentle()
    fun <T> smoothSpring(): SpringSpec<T> = EchoMotion.effectsDefault()

    fun forwardEnter(): EnterTransition = slideInHorizontally(effectsDefault()) { it }
    fun forwardExit(): ExitTransition = slideOutHorizontally(effectsDefault()) { -it / 4 }
    fun backEnter(): EnterTransition = slideInHorizontally(effectsDefault()) { -it / 4 }
    fun backExit(): ExitTransition = slideOutHorizontally(effectsDefault()) { it }
}

@Deprecated("Use echoPressScale", ReplaceWith("echoPressScale(interactionSource, targetScale)"))
@Composable
fun Modifier.expressivePressScale(
    interactionSource: MutableInteractionSource,
    targetScale: Float = 0.97f,
): Modifier = echoPressScale(interactionSource, targetScale)

@Deprecated("Use echoPress (no ripple; one press style)", ReplaceWith("echoPress(enabled = enabled, pressedScale = targetScale, onClick = onClick)"))
@Composable
fun Modifier.expressiveBounceClickable(
    enabled: Boolean = true,
    targetScale: Float = 0.97f,
    onClick: () -> Unit,
): Modifier = echoPress(enabled = enabled, pressedScale = targetScale, onClick = onClick)

/**
 * Allows pausing infinite ambient animations on off-screen pager pages or covered routes.
 * Every `infiniteRepeatable` must be gated by this AND [LocalReducedMotion]
 * (use [rememberAmbientAnimationsAllowed]).
 */
val LocalAmbientAnimationsEnabled = staticCompositionLocalOf { true }

/** True when ambient (infinite) animations may run: visible host and motion not reduced. */
@Composable
fun rememberAmbientAnimationsAllowed(): Boolean =
    LocalAmbientAnimationsEnabled.current && !LocalReducedMotion.current

@Composable
fun AmbientAnimationsGate(
    visible: () -> Boolean,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalAmbientAnimationsEnabled provides visible()) {
        content()
    }
}

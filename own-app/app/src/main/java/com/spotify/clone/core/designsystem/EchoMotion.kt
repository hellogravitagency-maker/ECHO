@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.spotify.clone.core.designsystem

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spotify.clone.ui.common.rememberAmbientAnimationsAllowed
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * ECHO motion tokens. Four springs: low bounce for UI, more only for flick/drag release.
 * Apple (damping, response) -> Compose stiffness k = (2*pi / response)^2.
 * Animate only graphicsLayer transform/alpha, never size or padding. Under reduced motion keep
 * fades, drop movement (`LocalReducedMotion`). Exits should be faster than enters.
 */
object EchoMotion {
    // ---- Timing (non-interactive only) ----
    const val DurationPress = 120
    const val Fade = 160
    const val Crossfade = 220
    const val ReducedMotionFade = 180

    // Legacy duration names
    const val DurationMicro = 160
    const val DurationStandard = 260
    const val DurationExpressive = 380
    const val DurationMajor = 480

    /** Press-down easing: ease-out (0.2, 1, 0.3, 1). */
    val PressEase = CubicBezierEasing(0.20f, 1.0f, 0.30f, 1.0f)

    // ---- Spring tokens ----
    /** Toggles, chip fill, segmented thumb, press release, small reposition. */
    val Snappy: SpringSpec<Float> = spring(dampingRatio = 0.9f, stiffness = 520f)
    /** Default: reposition, art scale, reveals, nav push, sheet content. */
    val Smooth: SpringSpec<Float> = spring(dampingRatio = 0.85f, stiffness = 380f)
    /** Large surfaces: large-title settle, header snap, artwork background. */
    val Gentle: SpringSpec<Float> = spring(dampingRatio = 0.9f, stiffness = 240f)
    /** Only after a flick/drag: mini-player dismiss, sheet release, carousel settle. */
    val Momentum: SpringSpec<Float> = spring(dampingRatio = 0.75f, stiffness = 340f)
    /** Celebratory micro-interactions: heart burst, active tab pop, selection check. */
    val Pop: SpringSpec<Float> = spring(dampingRatio = 0.62f, stiffness = 460f)
    /** Opacity and colour: never overshoots. */
    val Effects: SpringSpec<Float> = spring(dampingRatio = 1.0f, stiffness = 520f)

    fun <T> snappy(): SpringSpec<T> = spring(dampingRatio = 0.9f, stiffness = 520f)
    fun <T> smooth(): SpringSpec<T> = spring(dampingRatio = 0.85f, stiffness = 380f)
    fun <T> gentle(): SpringSpec<T> = spring(dampingRatio = 0.9f, stiffness = 240f)
    fun <T> momentum(): SpringSpec<T> = spring(dampingRatio = 0.75f, stiffness = 340f)
    fun <T> pop(): SpringSpec<T> = spring(dampingRatio = 0.62f, stiffness = 460f)
    fun <T> effects(): SpringSpec<T> = spring(dampingRatio = 1.0f, stiffness = 520f)

    // ---- Compat aliases (same values as before) ----
    val SpatialFast: SpringSpec<Float> get() = Snappy
    val SpatialDefault: SpringSpec<Float> get() = Smooth
    val SpatialSlow: SpringSpec<Float> get() = Gentle
    val SpatialMomentum: SpringSpec<Float> get() = Momentum
    val EffectsFast: SpringSpec<Float> get() = Effects
    val EffectsDefault: SpringSpec<Float> get() = Effects

    fun <T> effectsFast() = effects<T>()
    fun <T> effectsDefault() = effects<T>()

    fun <T> spatialFast() = snappy<T>()
    fun <T> spatialDefault() = smooth<T>()
    fun <T> spatialSlow() = gentle<T>()

    @Deprecated("Use EchoMotion.EffectsDefault", ReplaceWith("EchoMotion.EffectsDefault"))
    val SpringCriticallyDamped: SpringSpec<Float> get() = EffectsDefault
    @Deprecated("Use EchoMotion.Momentum", ReplaceWith("EchoMotion.Momentum"))
    val SpringMomentum: SpringSpec<Float> get() = Momentum
    @Deprecated("Use EchoMotion.Momentum", ReplaceWith("EchoMotion.Momentum"))
    val SpringBouncy: SpringSpec<Float> get() = Momentum
    @Deprecated("Use EchoMotion.Gentle", ReplaceWith("EchoMotion.Gentle"))
    val SpringGentle: SpringSpec<Float> get() = Gentle
    @Deprecated("Use EchoMotion.Snappy", ReplaceWith("EchoMotion.Snappy"))
    val SpringSnappy: SpringSpec<Float> get() = Snappy

    @Deprecated("Use EchoMotion.effectsDefault()", ReplaceWith("EchoMotion.effectsDefault<T>()"))
    fun <T> springCriticallyDamped() = effectsDefault<T>()
    @Deprecated("Use EchoMotion.momentum()", ReplaceWith("EchoMotion.momentum<T>()"))
    fun <T> springMomentum() = momentum<T>()
    @Deprecated("Use EchoMotion.momentum()", ReplaceWith("EchoMotion.momentum<T>()"))
    fun <T> springBouncy() = momentum<T>()
    @Deprecated("Use EchoMotion.gentle()", ReplaceWith("EchoMotion.gentle<T>()"))
    fun <T> springGentle() = gentle<T>()
    @Deprecated("Use EchoMotion.snappy()", ReplaceWith("EchoMotion.snappy<T>()"))
    fun <T> springSnappy() = snappy<T>()

    // ---- Legacy easings / tweens (to be deleted in cleanup; do not use in new code) ----
    val EaseOutStrong = PressEase
    @Deprecated("Gesture-driven motion uses springs") val EaseInOutStrong = CubicBezierEasing(0.77f, 0.0f, 0.175f, 1.0f)
    @Deprecated("Gesture-driven motion uses springs") val EaseDrawer = CubicBezierEasing(0.32f, 0.72f, 0.0f, 1.0f)
    @Deprecated("Gesture-driven motion uses springs") val EncoreButtonEase = CubicBezierEasing(0.3f, 0.0f, 0.0f, 1.0f)
    @Deprecated("Gesture-driven motion uses springs") val EncoreBoxEase = CubicBezierEasing(0.3f, 0.0f, 0.4f, 1.0f)
    @Deprecated("Gesture-driven motion uses springs") val HeaderMotionEase = CubicBezierEasing(0.6f, 0.0f, 0.7f, 1.0f)
    val EaseEmphasized = EaseOutStrong
    val EaseStandard = FastOutSlowInEasing
    val EaseDecelerate = LinearOutSlowInEasing

    fun <T> tweenMicro() = tween<T>(DurationMicro, easing = EaseOutStrong)
    fun <T> tweenStandard() = tween<T>(DurationStandard, easing = EaseOutStrong)
    @Suppress("DEPRECATION")
    fun <T> tweenExpressive() = tween<T>(DurationExpressive, easing = EaseDrawer)
    @Suppress("DEPRECATION")
    fun <T> tweenMajor() = tween<T>(DurationMajor, easing = EaseDrawer)

    // ---- Gesture helpers ----

    /**
     * Where a flick will come to rest: exponential-decay projection (Apple's formula).
     * Use 0.998 for scroll-like feel and 0.992 for snappier snaps.
     */
    fun projectMomentum(velocityPxPerSec: Float, decelerationRate: Float = 0.998f): Float {
        return (velocityPxPerSec / 1000f) * decelerationRate / (1f - decelerationRate)
    }

    fun rubberBand(overshoot: Float, dimension: Float, constant: Float = 0.55f): Float {
        if (dimension <= 0f) return 0f
        return (overshoot * dimension * constant) / (dimension + constant * abs(overshoot))
    }
}

val LocalReducedMotion = compositionLocalOf { false }

// --------------------------------------------------------------------------------------------
// Press feedback: ONE style. Touch-down feedback (90 ms ease-out), critically damped release.
// --------------------------------------------------------------------------------------------

/**
 * Scale-on-press without owning the click. Pair with your own `clickable(interactionSource, null)`.
 * Reduced motion: no scale, a brief opacity dip instead (colour/opacity feedback is always kept).
 */
@Composable
fun Modifier.echoPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.97f,
    enabled: Boolean = true,
): Modifier {
    val reduced = LocalReducedMotion.current
    val isPressed by interactionSource.collectIsPressedAsState()
    val down = isPressed && enabled
    val scale by animateFloatAsState(
        targetValue = if (down && !reduced) pressedScale else 1f,
        animationSpec = if (down) tween(EchoMotion.DurationPress, easing = EchoMotion.PressEase) else EchoMotion.Snappy,
        label = "echo_press_scale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (down && reduced) 0.7f else 1f,
        animationSpec = tween(if (down) EchoMotion.DurationPress else EchoMotion.Fade),
        label = "echo_press_alpha",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
        this.alpha = alpha
    }
}

/**
 * Tap target with scale-on-press, 44 dp friendly semantics (Role.Button) and an optional haptic
 * on the committing event. Replaces `echoPressable`, `cardPressable`, `expressiveBounceClickable`.
 */
fun Modifier.echoPress(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    haptic: EchoHapticType? = null,
    role: Role? = Role.Button,
    onClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val haptics = rememberEchoHaptics()
    val latestOnClick by rememberUpdatedState(onClick)
    val latestOnLong by rememberUpdatedState(onLongClick)
    val interactionSource = remember { MutableInteractionSource() }
    this
        .echoPressScale(interactionSource, pressedScale, enabled)
        .combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = role,
            onClickLabel = onClickLabel,
            onLongClick = if (onLongClick != null) {
                {
                    haptics.perform(EchoHapticType.Confirm)
                    latestOnLong?.invoke()
                }
            } else null,
            onClick = {
                if (haptic != null) haptics.perform(haptic)
                latestOnClick()
            },
        )
}

/**
 * List-row press: instant `fillPressed` highlight on touch-down, fades out on release. No scale
 * (rows are wide; scaling them looks wrong). Works in reduced motion unchanged.
 */
fun Modifier.echoRowPress(
    enabled: Boolean = true,
    haptic: EchoHapticType? = null,
    role: Role? = null,
    onClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val haptics = rememberEchoHaptics()
    val colors = Echo.colors
    val latestOnClick by rememberUpdatedState(onClick)
    val latestOnLong by rememberUpdatedState(onLongClick)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val highlight by animateFloatAsState(
        targetValue = if (isPressed && enabled) 1f else 0f,
        animationSpec = if (isPressed) tween(60) else tween(EchoMotion.Fade),
        label = "echo_row_press",
    )
    val pressedColor = colors.fillPressed
    this
        .drawBehind { if (highlight > 0f) drawRect(pressedColor, alpha = highlight) }
        .combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = role,
            onClickLabel = onClickLabel,
            onLongClick = if (onLongClick != null) {
                {
                    haptics.perform(EchoHapticType.Confirm)
                    latestOnLong?.invoke()
                }
            } else null,
            onClick = {
                if (haptic != null) haptics.perform(haptic)
                latestOnClick()
            },
        )
}

/**
 * Legacy press modifier. `hapticOnClick = true` now maps to [EchoHapticType.Selection]
 * (the old TextHandleMove-on-every-tap is gone).
 */
@Deprecated(
    "Use echoPress (buttons/cards) or echoRowPress (list rows)",
    ReplaceWith("echoPress(enabled = enabled, pressedScale = scaleOnPress, onClick = onClick)"),
)
fun Modifier.echoPressable(
    scaleOnPress: Float = 0.97f,
    enabled: Boolean = true,
    hapticOnClick: Boolean = false,
    onClick: () -> Unit
): Modifier = echoPress(
    enabled = enabled,
    pressedScale = scaleOnPress,
    haptic = if (hapticOnClick) EchoHapticType.Selection else null,
    onClick = onClick,
)

/**
 * Staggered expressive entrance using spring translation and crisp opacity reveal.
 */
fun Modifier.echoStaggeredEntrance(
    index: Int,
    riseDistance: Dp = 14.dp
): Modifier = composed {
    val isReducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val risePx = with(density) { riseDistance.toPx() }

    val delayMs = remember(index) {
        when (index.coerceAtLeast(0)) {
            0 -> 0L
            1 -> 40L
            2 -> 75L
            3 -> 105L
            4 -> 130L
            else -> 150L
        }
    }

    // Saveable so LazyColumn sections don't replay the entrance when scrolled back into view.
    var visible by rememberSaveable { mutableStateOf(delayMs == 0L) }
    LaunchedEffect(delayMs) {
        if (!visible) {
            delay(delayMs)
            visible = true
        }
    }

    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (isReducedMotion) EchoMotion.ReducedMotionFade else EchoMotion.DurationStandard,
            easing = EchoMotion.PressEase
        ),
        label = "stagger_alpha"
    )

    val translationY by animateFloatAsState(
        targetValue = if (visible || isReducedMotion) 0f else risePx,
        animationSpec = if (isReducedMotion) tween(EchoMotion.ReducedMotionFade) else EchoMotion.Smooth,
        label = "stagger_y"
    )

    this.graphicsLayer {
        this.alpha = alpha
        this.translationY = translationY
    }
}

/**
 * Diagonal shimmer sweep + subtle opacity breath for skeleton loading placeholders.
 * Honours [LocalReducedMotion] and [LocalAmbientAnimationsEnabled].
 */
fun Modifier.echoShimmer(
    enabled: Boolean = true,
    durationMillis: Int = 1350,
    sharedPhase: androidx.compose.runtime.State<Float>? = null,
    phaseOffset: Float = 0f,
): Modifier = composed {
    if (!enabled || !rememberAmbientAnimationsAllowed()) return@composed this
    val isDark = Echo.colors.isDark
    val sweepState = sharedPhase ?: run {
        val transition = rememberInfiniteTransition(label = "echo_shimmer")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = durationMillis, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "echo_shimmer_phase",
        )
    }
    val highlightColor = if (isDark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.65f)
    val midHighlightColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.30f)

    this
        .graphicsLayer {
            val t = ((sweepState.value + phaseOffset) % 1f + 1f) % 1f
            val breath = 0.72f + 0.28f * kotlin.math.sin(t * kotlin.math.PI).toFloat()
            alpha = breath
        }
        .drawWithContent {
            drawContent()
            val t = ((sweepState.value + phaseOffset) % 1f + 1f) % 1f
            val w = size.width
            val h = size.height
            if (w > 0f && h > 0f) {
                val band = (w * 0.65f).coerceAtLeast(120f)
                val travel = w + h * 0.45f + band * 2f
                val startX = -band - h * 0.2f + travel * t
                val brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        midHighlightColor,
                        highlightColor,
                        midHighlightColor,
                        Color.Transparent,
                    ),
                    start = Offset(startX, 0f),
                    end = Offset(startX + band, h * 0.45f),
                )
                drawRect(brush = brush)
            }
        }
}

// ---- Haptics (spec 3.7) ----

/** Semantic haptic events (spec 3.7). Fire only on state change, once per gesture. */
enum class EchoHapticType {
    /** Tab change, segmented, chip, detent while scrubbing. */
    Selection,
    /** Play/pause. */
    Light,
    /** Like, add to playlist, queue add, swipe-action threshold. */
    Confirm,
    /** Error, cannot-perform. */
    Reject,
    ToggleOn,
    ToggleOff,
}

/** App-level switch (ThemeManager.hapticsEnabled). The View call also honours system touch feedback. */
val LocalEchoHapticsEnabled = compositionLocalOf { true }

object EchoHaptics {
    /**
     * Performs [type] on [view] using API-gated [HapticFeedbackConstants]
     * (Compose 1.7's HapticFeedbackType only exposes LongPress/TextHandleMove).
     */
    fun perform(view: View, type: EchoHapticType) {
        val constant = constantFor(type) ?: return
        view.performHapticFeedback(constant)
    }

    internal fun constantFor(type: EchoHapticType): Int? {
        val sdk = Build.VERSION.SDK_INT
        return when (type) {
            EchoHapticType.Selection -> when {
                sdk >= 34 -> HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
                else -> HapticFeedbackConstants.CLOCK_TICK
            }
            EchoHapticType.Light -> HapticFeedbackConstants.VIRTUAL_KEY
            EchoHapticType.Confirm -> when {
                sdk >= 30 -> HapticFeedbackConstants.CONFIRM
                else -> HapticFeedbackConstants.LONG_PRESS
            }
            EchoHapticType.Reject -> when {
                sdk >= 30 -> HapticFeedbackConstants.REJECT
                else -> null
            }
            EchoHapticType.ToggleOn -> when {
                sdk >= 34 -> HapticFeedbackConstants.TOGGLE_ON
                else -> HapticFeedbackConstants.CLOCK_TICK
            }
            EchoHapticType.ToggleOff -> when {
                sdk >= 34 -> HapticFeedbackConstants.TOGGLE_OFF
                else -> HapticFeedbackConstants.CLOCK_TICK
            }
        }
    }
}

/** Compose-side handle. Obtain with [rememberEchoHaptics]. */
@Stable
class EchoHapticController internal constructor(
    private val view: View,
    private val enabled: Boolean,
) {
    fun perform(type: EchoHapticType) {
        if (enabled) EchoHaptics.perform(view, type)
    }
}

@Composable
fun rememberEchoHaptics(): EchoHapticController {
    val view = LocalView.current
    val enabled = LocalEchoHapticsEnabled.current
    return remember(view, enabled) { EchoHapticController(view, enabled) }
}

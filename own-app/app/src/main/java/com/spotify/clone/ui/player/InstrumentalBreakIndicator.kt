package com.spotify.clone.ui.player

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.ui.common.rememberAmbientAnimationsAllowed

private const val DOTS = 3
private const val BREATH_HALF_MS = 800
private const val BREATH_PHASE_MS = 200
private const val BREATH_MIN = 0.8f
private const val DIM_ALPHA = 0.38f

/**
 * Instrumental break (spec 4.7): three dots that fill one after another as the gap plays. [progress] is read
 * in the draw phase. While [breathing] (the gap is current, playing, motion allowed) they also scale 0.8 to
 * 1.0 over 1.6 s, phase-offset; otherwise they stay still.
 */
@Composable
fun InstrumentalBreakIndicator(
    progress: () -> Float,
    breathing: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val animate = breathing && rememberAmbientAnimationsAllowed()
    val transition: InfiniteTransition? = if (animate) rememberInfiniteTransition(label = "instrumental") else null
    val still = remember { mutableFloatStateOf(1f) }
    Row(
        modifier.padding(vertical = Echo.spacing.s2).semantics { contentDescription = "Instrumental break" },
        horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2),
    ) {
        repeat(DOTS) { k ->
            val scale: State<Float> = transition?.animateFloat(
                initialValue = BREATH_MIN,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    tween(BREATH_HALF_MS, easing = FastOutSlowInEasing),
                    RepeatMode.Reverse,
                    initialStartOffset = StartOffset(k * BREATH_PHASE_MS),
                ),
                label = "dot_$k",
            ) ?: still
            Box(
                Modifier
                    .size(Echo.spacing.s2)
                    .graphicsLayer {
                        val fill = (progress() * DOTS - k).coerceIn(0f, 1f)
                        alpha = DIM_ALPHA + (1f - DIM_ALPHA) * fill
                        scaleX = scale.value
                        scaleY = scale.value
                    }
                    .background(color, CircleShape),
            )
        }
    }
}

package com.spotify.clone.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.LocalReducedMotion
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Deterministic audio-amplitude waveform generator for tracks without pre-computed PCM peaks.
 */
fun generateWaveformAmplitudes(seedKey: String, barCount: Int = 64): List<Float> {
    val seed = abs(seedKey.hashCode())
    return List(barCount.coerceAtLeast(16)) { index ->
        val t = index.toFloat() / barCount.toFloat()
        // Natural song envelope: softer intro/outro, energetic chorus peaks
        val envelope = sin(t * PI).toFloat().coerceIn(0.25f, 1.0f)
        val waveA = abs(sin((index * 0.45f) + (seed % 17))).toFloat()
        val waveB = abs(sin((index * 1.15f) + (seed % 31))).toFloat()
        (0.18f + (envelope * (0.48f * waveA + 0.34f * waveB))).coerceIn(0.15f, 1.0f)
    }
}

/**
 * Waveform seekbar drawing (spec 4.6 alternate style). Pure draw: [progress] is read inside the draw
 * phase so playback never recomposes it, and gestures live in the caller. Bars grow while [isScrubbing].
 * No thumb and no looping animation.
 */
@Composable
fun WaveformSlider(
    progress: () -> Float,
    isScrubbing: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier,
    seedKey: String = "echo_wave",
    amplitudes: List<Float>? = null,
    barCount: Int = 64,
) {
    val bars = remember(seedKey, amplitudes, barCount) {
        amplitudes?.takeIf { it.isNotEmpty() } ?: generateWaveformAmplitudes(seedKey, barCount)
    }
    val grow by animateFloatAsState(
        targetValue = if (isScrubbing) 1f else 0.8f,
        animationSpec = if (LocalReducedMotion.current) snap() else EchoMotion.Snappy,
        label = "waveform_grow",
    )
    val minBar = Echo.spacing.s1

    Canvas(modifier.fillMaxWidth().height(Echo.spacing.s9)) {
        val count = bars.size
        val step = size.width / count
        val barWidth = (step * 0.56f).coerceAtLeast(2f)
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
        val maxH = size.height * grow
        val p = progress().coerceIn(0f, 1f)
        for (i in 0 until count) {
            val h = (bars[i] * maxH).coerceAtLeast(minBar.toPx())
            drawRoundRect(
                color = if (i.toFloat() / count <= p) activeColor else inactiveColor,
                topLeft = Offset(i * step + (step - barWidth) / 2f, (size.height - h) / 2f),
                size = Size(barWidth, h),
                cornerRadius = corner,
            )
        }
    }
}

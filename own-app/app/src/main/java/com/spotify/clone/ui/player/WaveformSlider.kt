package com.spotify.clone.ui.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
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
 * Interactive audio-amplitude waveform seekbar composable.
 */
@Composable
fun WaveformSlider(
    progress: Float,
    isPlaying: Boolean,
    isScrubbing: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier,
    seedKey: String = "echo_wave",
    amplitudes: List<Float>? = null,
    barCount: Int = 64,
    onScrubStart: (Float) -> Unit = {},
    onScrubMove: (Float) -> Unit = {},
    onScrubEnd: (Float) -> Unit = {}
) {
    val bars = remember(seedKey, amplitudes, barCount) {
        amplitudes?.takeIf { it.isNotEmpty() } ?: generateWaveformAmplitudes(seedKey, barCount)
    }

    val infiniteTransition = rememberInfiniteTransition(label = "waveform_pulse")
    val pulsePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "waveform_phase"
    )

    val clampedProgress = progress.coerceIn(0f, 1f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val ratio = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    onScrubStart(ratio)
                    onScrubEnd(ratio)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val ratio = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        onScrubStart(ratio)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val ratio = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        onScrubMove(ratio)
                    },
                    onDragEnd = {
                        onScrubEnd(clampedProgress)
                    },
                    onDragCancel = {
                        onScrubEnd(clampedProgress)
                    }
                )
            }
    ) {
        val count = bars.size
        val step = size.width / count.toFloat()
        val barWidth = (step * 0.56f).coerceAtLeast(2.dp.toPx())
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
        val maxH = size.height * 0.88f
        val minH = size.height * 0.16f
        val centerY = size.height / 2f

        for (i in 0 until count) {
            val barProgress = i.toFloat() / count.toFloat()
            val isActive = barProgress <= clampedProgress
            val dynamicMod = if (isPlaying && isActive && !isScrubbing) {
                1f + 0.08f * sin(pulsePhase + i * 0.4f)
            } else {
                1f
            }
            val barHeight = (bars[i] * maxH * dynamicMod).coerceIn(minH, maxH)
            val left = i * step + (step - barWidth) / 2f
            val top = centerY - barHeight / 2f

            drawRoundRect(
                color = if (isActive) activeColor else inactiveColor,
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = corner
            )
        }

        // Playhead indicator
        val playheadX = (clampedProgress * size.width).coerceIn(0f, size.width)
        val headWidth = if (isScrubbing) 3.5.dp.toPx() else 2.dp.toPx()
        drawRoundRect(
            color = activeColor,
            topLeft = Offset((playheadX - headWidth / 2f).coerceIn(0f, size.width - headWidth), 2.dp.toPx()),
            size = Size(headWidth, size.height - 4.dp.toPx()),
            cornerRadius = CornerRadius(headWidth / 2f, headWidth / 2f)
        )
    }
}

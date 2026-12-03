package com.spotify.clone.ui.player.np

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.designsystem.rememberEchoHaptics
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.model.PositionState
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.ui.player.SeekbarStyle
import com.spotify.clone.ui.player.WaveformSlider
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

private const val SEEK_STEP_MS = 10_000L
private const val DETENTS = 10

/**
 * A state that changes on every frame while [running] and on every player position emission. Read it only
 * inside draw or layout lambdas: that invalidates the draw phase and never recomposes.
 */
@Composable
internal fun rememberFrameTick(running: Boolean, positions: StateFlow<PositionState>? = null): State<Long> {
    val tick = remember { mutableLongStateOf(0L) }
    LaunchedEffect(running) {
        if (running) while (true) withFrameNanos { tick.longValue = it }
    }
    if (positions != null) {
        LaunchedEffect(positions) { positions.collect { tick.longValue += 1L } }
    }
    return tick
}

/**
 * Scrubber (spec 4.6 item 4): 4 dp track that grows to 12 dp while dragging, no thumb, played white 90%,
 * unplayed white 25%. Time row: elapsed, quality text (tap = signal path), remaining. Position is read from
 * the extrapolating clock in the draw phase; only the time labels recompose, once per second.
 */
@Composable
internal fun NpScrubber(
    controller: MusicController,
    fallbackDurationMs: Long,
    isPlaying: Boolean,
    style: SeekbarStyle,
    seedKey: String,
    qualityLabel: String,
    onQualityClick: () -> Unit,
    controlsEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val c = Echo.colors
    val haptics = rememberEchoHaptics()
    val reduced = LocalReducedMotion.current
    val clock = controller.positionClock
    val positions = controller.positionState
    val pos by positions.collectAsState()
    val latestFallbackDuration by rememberUpdatedState(fallbackDurationMs)
    val duration by remember {
        derivedStateOf { if (pos.durationMs > 0L) pos.durationMs else latestFallbackDuration }
    }
    val tick = rememberFrameTick(isPlaying, positions)

    var scrubbing by remember { mutableStateOf(false) }
    var scrubProgress by remember { mutableFloatStateOf(0f) }
    var lastDetent by remember { mutableIntStateOf(-1) }
    val latestDuration by rememberUpdatedState(duration)
    val progress: () -> Float = {
        tick.value
        if (scrubbing) scrubProgress
        else if (latestDuration > 0L) (clock.positionMs().toFloat() / latestDuration).coerceIn(0f, 1f) else 0f
    }

    fun seekTo(p: Float) {
        if (latestDuration > 0L) controller.seekTo((p * latestDuration).toLong())
    }
    fun detent(p: Float) {
        val bucket = (p * DETENTS).toInt().coerceIn(0, DETENTS)
        if (bucket != lastDetent) {
            lastDetent = bucket
            haptics.perform(EchoHapticType.Selection)
        }
    }

    val shownMs by remember { derivedStateOf { if (scrubbing) (scrubProgress * duration).toLong() else pos.currentPositionMs } }
    val shownSec by remember { derivedStateOf { shownMs / 1000L } }
    val remainingSec by remember { derivedStateOf { ((duration - shownSec * 1000L).coerceAtLeast(0L)) / 1000L } }

    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Echo.spacing.minHitArea)
                .semantics {
                    contentDescription = "Seek"
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        if (duration > 0L) (shownMs.toFloat() / duration).coerceIn(0f, 1f) else 0f, 0f..1f,
                    )
                    if (controlsEnabled) {
                        setProgress { target -> seekTo(target.coerceIn(0f, 1f)); true }
                        customActions = listOf(
                            CustomAccessibilityAction("Back 10 seconds") {
                                controller.seekTo((clock.positionMs() - SEEK_STEP_MS).coerceAtLeast(0L)); true
                            },
                            CustomAccessibilityAction("Forward 10 seconds") {
                                controller.seekTo((clock.positionMs() + SEEK_STEP_MS).coerceAtMost(latestDuration)); true
                            },
                        )
                    }
                }
                .then(
                    if (!controlsEnabled) Modifier else Modifier
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                val p = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                seekTo(p)
                            }
                        }
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragStart = { offset ->
                                    val p = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                    scrubProgress = p
                                    lastDetent = -1
                                    scrubbing = true
                                    detent(p)
                                },
                                onHorizontalDrag = { change, _ ->
                                    change.consume()
                                    val p = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                    scrubProgress = p
                                    detent(p)
                                },
                                onDragEnd = {
                                    seekTo(scrubProgress)
                                    scrubbing = false
                                },
                                onDragCancel = { scrubbing = false },
                            )
                        }
                ),
            contentAlignment = Alignment.Center,
        ) {
            when (style) {
                SeekbarStyle.WAVEFORM -> WaveformSlider(
                    progress = progress,
                    isScrubbing = scrubbing,
                    activeColor = c.textPrimary.copy(alpha = ACTIVE_ALPHA),
                    inactiveColor = c.textPrimary.copy(alpha = INACTIVE_ALPHA),
                    seedKey = seedKey,
                )
                SeekbarStyle.FLAT -> FlatTrack(progress, scrubbing, reduced)
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(formatDuration(shownSec), style = Echo.type.caption1.tabularFigures(), color = c.textSecondary)
            Text(
                qualityLabel,
                style = Echo.type.caption1,
                color = c.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .heightIn(min = Echo.spacing.minHitArea)
                    .echoPress(haptic = EchoHapticType.Selection, onClickLabel = "Audio signal path", onClick = onQualityClick)
                    .padding(horizontal = Echo.spacing.s3)
                    .padding(vertical = Echo.spacing.s3),
            )
            Text(
                if (duration > 0L) "-" + formatDuration(remainingSec) else formatDuration(0L),
                style = Echo.type.caption1.tabularFigures(),
                color = c.textSecondary,
            )
        }
    }
}

private const val ACTIVE_ALPHA = 0.9f
private const val INACTIVE_ALPHA = 0.25f

@Composable
private fun FlatTrack(progress: () -> Float, scrubbing: Boolean, reduced: Boolean) {
    val c = Echo.colors
    val thickness by animateFloatAsState(
        targetValue = if (scrubbing) 1f else 0f,
        animationSpec = if (reduced) snap() else EchoMotion.Snappy,
        label = "scrub_thickness",
    )
    val rest = Echo.spacing.s1
    val grown = Echo.spacing.s3
    val played = c.textPrimary.copy(alpha = ACTIVE_ALPHA)
    val unplayed = c.textPrimary.copy(alpha = INACTIVE_ALPHA)
    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(grown)) {
        Canvas(Modifier.fillMaxWidth().height(grown)) {
            val h = rest.toPx() + (grown.toPx() - rest.toPx()) * thickness
            val top = (size.height - h) / 2f
            val r = CornerRadius(h / 2f, h / 2f)
            drawRoundRect(unplayed, Offset(0f, top), Size(size.width, h), r)
            val w = size.width * progress().coerceIn(0f, 1f)
            if (w > 0f) drawRoundRect(played, Offset(0f, top), Size(w, h), r)
        }
    }
}

internal fun formatDuration(totalSec: Long): String {
    val s = totalSec.coerceAtLeast(0L)
    return String.format(Locale.US, "%d:%02d", s / 60L, s % 60L)
}

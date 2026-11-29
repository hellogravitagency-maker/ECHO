package com.spotify.clone.ui.stats

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val StatsCompactHeight: Dp = 68.dp

/**
 * Exit-until-collapsed scroll coordinator for the Stats hero card (mirrors LastWave's StatsCollapse).
 */
@Stable
internal class StatsHeaderCollapse(private val scope: CoroutineScope) {
    var rangePx by mutableFloatStateOf(0f)
        private set
    var offsetPx by mutableFloatStateOf(0f)
        private set

    val progress: Float get() = if (rangePx <= 0f) 0f else (offsetPx / rangePx).coerceIn(0f, 1f)

    private var settleJob: Job? = null

    fun updateRange(range: Float) {
        if (range == rangePx) return
        rangePx = range
        offsetPx = offsetPx.coerceIn(0f, range)
    }

    fun consume(delta: Float): Float {
        settleJob?.cancel()
        val target = (offsetPx - delta).coerceIn(0f, rangePx)
        val used = offsetPx - target
        offsetPx = target
        return used
    }

    fun settle() {
        val p = progress
        if (p <= 0f || p >= 1f) return
        animateTo(if (p > 0.5f) rangePx else 0f)
    }

    fun expand() = animateTo(0f)

    private fun animateTo(target: Float) {
        settleJob?.cancel()
        settleJob = scope.launch {
            animate(offsetPx, target, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { value, _ ->
                offsetPx = value
            }
        }
    }

    fun connection(listState: LazyListState): NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            val dy = available.y
            val used = when {
                dy < 0f -> consume(dy)
                dy > 0f && !listState.canScrollBackward -> consume(dy)
                else -> 0f
            }
            return Offset(0f, used)
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            settle()
            return Velocity.Zero
        }
    }
}

@Composable
internal fun rememberStatsHeaderCollapse(): StatsHeaderCollapse {
    val scope = rememberCoroutineScope()
    return remember { StatsHeaderCollapse(scope) }
}

@Composable
internal fun CollapsingStatsHeader(
    state: StatsHeaderCollapse,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    expanded: @Composable () -> Unit,
    compact: @Composable () -> Unit,
) {
    val compactShown by remember { derivedStateOf { state.progress > 0.5f } }
    val dragState = rememberDraggableState { delta ->
        if (delta < 0f) {
            val used = state.consume(delta)
            listState.dispatchRawDelta(-(delta - used))
        } else {
            val listUsed = -listState.dispatchRawDelta(-delta)
            state.consume(delta - listUsed)
        }
    }
    Layout(
        content = {
            Box(
                Modifier.graphicsLayer {
                    val p = state.progress
                    alpha = (1f - p * 1.6f).coerceIn(0f, 1f)
                    val scale = 1f - 0.06f * p
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0.5f, 0f)
                },
            ) { expanded() }
            Box(
                Modifier.graphicsLayer {
                    val p = state.progress
                    alpha = ((p - 0.5f) / 0.5f).coerceIn(0f, 1f)
                    val scale = 0.94f + 0.06f * p
                    scaleX = scale
                    scaleY = scale
                },
            ) { if (compactShown) compact() }
        },
        modifier = modifier
            .clipToBounds()
            .draggable(dragState, Orientation.Vertical, onDragStopped = { state.settle() }),
    ) { measurables, constraints ->
        val loose = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
        val full = measurables[0].measure(loose)
        val compactHeight = StatsCompactHeight.roundToPx()
        val compactRow = measurables[1].measure(loose.copy(minHeight = compactHeight, maxHeight = compactHeight))
        state.updateRange((full.height - compactHeight).coerceAtLeast(0).toFloat())
        val height = (full.height - state.offsetPx).roundToInt().coerceIn(minOf(compactHeight, full.height), full.height)
        layout(constraints.maxWidth, height) {
            full.place(0, -(state.offsetPx * 0.5f).roundToInt())
            compactRow.place(0, height - compactHeight)
        }
    }
}

package com.spotify.clone.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.offset
import androidx.compose.ui.util.lerp
import com.spotify.clone.core.designsystem.EchoInsets
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoSpacing
import com.spotify.clone.core.designsystem.LocalReducedMotion

import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Decides compact vs expanded chrome from list scroll deltas. Direction must hold for
 * [thresholdPx] before flipping so fling tails and finger jitter never toggle it.
 */
internal class ScrollCollapseTracker(private val thresholdPx: Float) {
    var collapsed = false
        private set
    private var travel = 0f

    fun onScroll(consumedY: Float, availableY: Float): Boolean {
        if (availableY > 0f) return reset()
        if (consumedY == 0f) return collapsed
        if (travel * consumedY < 0f) travel = 0f
        travel += consumedY
        if (abs(travel) >= thresholdPx) {
            collapsed = travel < 0f
            travel = 0f
        }
        return collapsed
    }

    fun reset(): Boolean {
        travel = 0f
        collapsed = false
        return false
    }
}

@Stable
internal class ChromeCollapseState(thresholdPx: Float) {
    private val tracker = ScrollCollapseTracker(thresholdPx)
    internal val animatable = Animatable(0f)
    internal var collapsed by mutableStateOf(false)
        private set

    val progress: () -> Float = { animatable.value }

    val connection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            collapsed = tracker.onScroll(consumed.y, available.y)
            return Offset.Zero
        }
    }

    fun expand() {
        collapsed = tracker.reset()
    }
}

internal val LocalChromeCollapse = staticCompositionLocalOf<ChromeCollapseState?> { null }

@Composable
internal fun rememberChromeCollapseState(enabled: Boolean): ChromeCollapseState {
    val thresholdPx = with(LocalDensity.current) { EchoSpacing.s6.toPx() }
    val state = remember { ChromeCollapseState(thresholdPx) }
    val reduced = LocalReducedMotion.current
    LaunchedEffect(state, enabled, reduced) {
        state.expand()
        if (!enabled) {
            state.animatable.snapTo(0f)
            return@LaunchedEffect
        }
        snapshotFlow { state.collapsed }.collect { collapsed ->
            launch { state.animatable.animateTo(if (collapsed) 1f else 0f, if (reduced) tween(EchoMotion.ReducedMotionFade) else EchoMotion.Gentle) }
        }
    }
    return state
}

// Compact state: the tab bar folds into one round pill at the start edge; the mini-player docks beside it.
internal val CompactPillSize = EchoSpacing.artRowLarge
internal val CompactRowStartMargin = EchoInsets.miniPlayerSideMargin
internal val CompactRowBottomMargin = EchoSpacing.s2
internal val CompactRowGap = EchoSpacing.s2

private fun navBarFade(progress: Float) = (progress / 0.5f).coerceIn(0f, 1f)

internal fun Modifier.collapsingNavBar(progress: () -> Float): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val pivotX = if (layoutDirection == LayoutDirection.Ltr) 0f else 1f
        layout(placeable.width, placeable.height) {
            if (navBarFade(progress()) < 1f) {
                placeable.placeWithLayer(0, 0) {
                    val t = navBarFade(progress())
                    alpha = 1f - t
                    scaleX = lerp(1f, 0.7f, t)
                    scaleY = scaleX
                    transformOrigin = TransformOrigin(pivotX, 1f)
                }
            }
        }
    }

@Composable
internal fun Modifier.collapsedNavPill(progress: () -> Float): Modifier = this
    .windowInsetsPadding(
        WindowInsets.systemBars.union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
    )
    .padding(start = CompactRowStartMargin, bottom = CompactRowBottomMargin)
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) {
            if (progress() > 0f) {
                placeable.placeWithLayer(0, 0) {
                    val t = ((progress() - 0.3f) / 0.5f).coerceIn(0f, 1f)
                    alpha = t
                    scaleX = lerp(0.6f, 1f, t)
                    scaleY = scaleX
                }
            }
        }
    }
    .size(CompactPillSize)

internal fun Modifier.dockBesidePill(lift: Dp, progress: () -> Float): Modifier =
    layout { measurable, constraints ->
        val p = progress()
        val shiftX = ((CompactPillSize + CompactRowGap).toPx() * p).roundToInt()
        val shiftY = ((lift - CompactRowBottomMargin).toPx() * p).roundToInt()
        val placeable = measurable.measure(constraints.offset(horizontal = -shiftX))
        layout(placeable.width + shiftX, (placeable.height - shiftY).coerceAtLeast(0)) {
            placeable.placeRelative(shiftX, 0)
        }
    }

package com.spotify.clone.ui.common

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.spotify.clone.core.designsystem.LocalReducedMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch

/**
 * Wraps a pushed destination (or non-primary pager tab) with Android Predictive Back visuals:
 * scales down toward the drag-start edge, rounds corners, nudges slightly, and commits [onBack].
 */
@Composable
fun PredictiveBackScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    backgroundColor: Color = MaterialTheme.colorScheme.background,
    content: @Composable () -> Unit,
) {
    val isReducedMotion = LocalReducedMotion.current
    val progress = remember { Animatable(0f) }
    val gestureScope = rememberCoroutineScope()
    var resetJob by remember { mutableStateOf<Job?>(null) }

    var edge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var touchYFraction by remember { mutableFloatStateOf(0.5f) }
    var containerHeightPx by remember { mutableFloatStateOf(1f) }

    PredictiveBackHandler(enabled = enabled) { backEvents ->
        resetJob?.cancelAndJoin()
        resetJob = null
        try {
            backEvents.collect { event ->
                if (!isReducedMotion) {
                    edge = event.swipeEdge
                    touchYFraction = (event.touchY / containerHeightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                    progress.snapTo(event.progress)
                }
            }
            progress.snapTo(0f)
            onBack()
        } finally {
            if (progress.value > 0f) {
                resetJob = gestureScope.launch {
                    progress.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                }
            }
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .then(if (backgroundColor != Color.Transparent) Modifier.background(backgroundColor) else Modifier)
            .onGloballyPositioned { coords -> containerHeightPx = coords.size.height.toFloat() },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = progress.value
                    if (p > 0f) {
                        val pivotX = if (edge == BackEventCompat.EDGE_RIGHT) 1f else 0f
                        val edgeSign = if (edge == BackEventCompat.EDGE_RIGHT) 1f else -1f
                        val scale = 1f - 0.12f * p
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(pivotX, touchYFraction)
                        translationX = edgeSign * 28.dp.toPx() * p
                        alpha = 1f - 0.25f * p
                        shape = RoundedCornerShape(lerp(0.dp, 32.dp, p))
                        clip = true
                        shadowElevation = 24f
                    }
                },
        ) {
            content()
        }
    }
}

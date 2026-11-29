package com.spotify.clone.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Apple-style overlay header layout using [SubcomposeLayout] so [topInset] is measured
 * accurately on the very first frame (zero 0dp header-clipping flash on initial render).
 * Scrolling lists glide smoothly underneath translucent glass headers with progressive fade.
 */
@Composable
fun GlassHeaderLayout(
    modifier: Modifier = Modifier,
    header: @Composable (modifier: Modifier) -> Unit,
    content: @Composable (topInset: Dp) -> Unit,
) {
    SubcomposeLayout(modifier = modifier.fillMaxSize()) { constraints ->
        val headerPlaceables = subcompose("header") {
            header(Modifier)
        }.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }

        val headerHeightPx = headerPlaceables.maxOfOrNull { it.height } ?: 0
        // Subtract the 14dp progressive scroll-fade skirt so content sits right at the crisp header edge
        val fadeSkirtPx = 14.dp.roundToPx()
        val insetPx = (headerHeightPx - fadeSkirtPx).coerceAtLeast(0)
        val topInset = insetPx.toDp()

        val contentPlaceables = subcompose("content") {
            Box(Modifier.fillMaxSize()) {
                content(topInset)
            }
        }.map { it.measure(constraints) }

        layout(constraints.maxWidth, constraints.maxHeight) {
            contentPlaceables.forEach { it.place(0, 0) }
            headerPlaceables.forEach { it.place(0, 0) }
        }
    }
}

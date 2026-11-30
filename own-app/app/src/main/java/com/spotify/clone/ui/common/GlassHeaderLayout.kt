package com.spotify.clone.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Dp

/**
 * Overlay header layout using [SubcomposeLayout] so [topInset] (the full measured header height) is
 * correct on the very first frame (no header-clipping flash). Lists scroll underneath the header.
 * Used internally by `EchoLargeTitleScaffold`.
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
        val topInset = headerHeightPx.toDp()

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

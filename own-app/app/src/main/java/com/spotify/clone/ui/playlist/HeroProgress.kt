package com.spotify.clone.ui.playlist

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import com.spotify.clone.core.designsystem.Echo

/**
 * Nav-bar progress for detail pages (spec 4.12): 0 while the hero (item 0) is on screen, ramps to 1
 * over the last nav-bar height before the hero's bottom meets the bar. Read lazily from a graphicsLayer.
 */
@Composable
fun rememberHeroProgress(listState: LazyListState): () -> Float {
    val density = LocalDensity.current
    val fadePx = with(density) { Echo.insets.navBarHeight.toPx() }
    val barBottomPx = WindowInsets.statusBars.getTop(density) + fadePx
    return remember(listState, fadePx, barBottomPx) {
        {
            val first = listState.layoutInfo.visibleItemsInfo.firstOrNull()
            when {
                first == null -> 0f
                first.index > 0 -> 1f
                else -> 1f - ((first.offset + first.size - barBottomPx) / fadePx).coerceIn(0f, 1f)
            }
        }
    }
}

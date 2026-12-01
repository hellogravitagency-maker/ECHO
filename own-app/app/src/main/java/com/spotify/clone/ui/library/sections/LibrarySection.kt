package com.spotify.clone.ui.library.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoShelfHeader

/** Rows shown per category in the "All" view (spec 5.4). */
private const val AllViewLimit = 5

/**
 * One library category. "All" view: tappable [EchoShelfHeader] + at most 5 rows. Filtered view: every
 * row, or a 2-column grid of cards when [grid] and [cell] are set. [empty] renders when [data] is empty.
 */
internal fun <T> LazyListScope.librarySection(
    key: String,
    title: String,
    data: List<T>,
    allView: Boolean,
    onOpen: () -> Unit,
    grid: Boolean,
    itemKey: (T) -> String,
    empty: @Composable () -> Unit,
    cell: (@Composable (item: T, width: Dp) -> Unit)? = null,
    row: @Composable (item: T, showSeparator: Boolean) -> Unit,
) {
    if (allView) {
        item(key = "${key}_hdr") {
            EchoShelfHeader(title, onClick = onOpen, modifier = Modifier.padding(top = Echo.spacing.s5))
        }
    }
    when {
        data.isEmpty() -> item(key = "${key}_empty") { empty() }
        grid && !allView && cell != null -> {
            val pairs = data.chunked(2)
            itemsIndexed(pairs, key = { _, pair -> "${key}_grid_${pair.joinToString("_") { itemKey(it) }}" }) { _, pair ->
                val s = Echo.spacing
                val cappedScreenWidth = LocalConfiguration.current.screenWidthDp.dp.coerceAtMost(860.dp)
                val w = (cappedScreenWidth - s.screenMargin * 2 - s.s3) / 2
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = s.screenMargin).padding(bottom = s.s4),
                    horizontalArrangement = Arrangement.spacedBy(s.s3),
                ) {
                    pair.forEach { cell(it, w) }
                    if (pair.size == 1) Spacer(Modifier.width(w))
                }
            }
        }
        else -> {
            val shown = if (allView) data.take(AllViewLimit) else data
            itemsIndexed(shown, key = { _, t -> "${key}_${itemKey(t)}" }) { i, t -> row(t, i < shown.lastIndex) }
        }
    }
}

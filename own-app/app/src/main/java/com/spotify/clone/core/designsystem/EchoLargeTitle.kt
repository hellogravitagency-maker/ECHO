package com.spotify.clone.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.spotify.clone.ui.common.GlassHeaderLayout

// Scroll distance over which the large title collapses into the nav bar (spec 4.12).
private val CollapseDistance = 52.dp
private val TitleRise = 12.dp
// Room kept free on each side of the inline title for two 44 dp actions.
private val InlineTitleInset = 96.dp

/**
 * Docked 44 dp navigation bar (spec 4.12). [progress] is 0 (large title visible, bar transparent)
 * to 1 (collapsed: `Bar` material + hairline + inline title). Read lazily, so scrolling does not
 * recompose. Detail pages drive it from their hero's scroll offset.
 */
@Composable
fun EchoNavBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    progress: () -> Float,
    modifier: Modifier = Modifier,
) {
    val barActive by remember(progress) { derivedStateOf { progress() > 0.01f } }
    val titleReadable by remember(progress) { derivedStateOf { progress() >= 0.7f } }
    Box(modifier.fillMaxWidth()) {
        if (barActive) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = progress().coerceIn(0f, 1f) }
                    .echoMaterial(EchoMaterialKind.Bar, RectangleShape),
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(Echo.insets.navBarHeight)
                .padding(horizontal = Echo.spacing.s4),
            contentAlignment = Alignment.Center,
        ) {
            if (onBack != null) {
                EchoIconButton(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    "Back",
                    onBack,
                    EchoIconButtonStyle.Tinted,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
            }
            Text(
                title,
                style = Echo.type.headline,
                color = Echo.colors.textPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(horizontal = InlineTitleInset)
                    .graphicsLayer { alpha = ((progress() - 0.7f) / 0.3f).coerceIn(0f, 1f) }
                    .then(
                        if (titleReadable) Modifier.semantics { heading() }
                        else Modifier.clearAndSetSemantics { }
                    ),
            )
            Row(
                Modifier.align(Alignment.CenterEnd),
                horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s1),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
    }
}

/**
 * iOS-style large-title screen (spec 4.12): title collapses 1:1 with [listState], then snaps to the
 * nearest end on release. Give the list `contentPadding = padding` so it starts below the title.
 */
@Composable
fun EchoLargeTitleScaffold(
    title: String,
    eyebrow: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    listState: LazyListState,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit,
) {
    val density = LocalDensity.current
    val collapsePx = with(density) { CollapseDistance.toPx() }
    val risePx = with(density) { TitleRise.toPx() }
    val reduced = LocalReducedMotion.current
    val progress = remember(listState, collapsePx) {
        { if (listState.firstVisibleItemIndex == 0) (listState.firstVisibleItemScrollOffset / collapsePx).coerceIn(0f, 1f) else 1f }
    }
    val snap = remember(listState, collapsePx, reduced) {
        object : NestedScrollConnection {
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val off = listState.firstVisibleItemScrollOffset
                if (listState.firstVisibleItemIndex == 0 && off > 0 && off < collapsePx) {
                    val delta = if (off > collapsePx / 2) collapsePx - off else -off.toFloat()
                    if (reduced) listState.scrollBy(delta) else listState.animateScrollBy(delta, EchoMotion.Gentle)
                }
                return Velocity.Zero
            }
        }
    }
    val largeHeading by remember(progress) { derivedStateOf { progress() < 0.7f } }
    GlassHeaderLayout(
        modifier = modifier,
        header = { mod ->
            Column(mod.fillMaxWidth()) {
                EchoNavBar(title = title, onBack = onBack, actions = actions, progress = progress)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = CollapseDistance)
                        .padding(horizontal = Echo.spacing.screenMargin)
                        .graphicsLayer {
                            val p = progress()
                            alpha = (1f - 1.4f * p).coerceIn(0f, 1f)
                            translationY = -risePx * p
                        }
                        .then(if (largeHeading) Modifier else Modifier.clearAndSetSemantics { }),
                ) {
                    if (eyebrow != null) {
                        Text(eyebrow.uppercase(), style = Echo.type.caption1.eyebrow(), color = Echo.colors.accent, maxLines = 1)
                    }
                    Text(
                        title,
                        style = Echo.type.largeTitle,
                        color = Echo.colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (largeHeading) Modifier.semantics { heading() } else Modifier,
                    )
                }
            }
        },
        content = { topInset ->
            Box(Modifier.fillMaxSize().nestedScroll(snap)) { content(PaddingValues(top = topInset)) }
        },
    )
}

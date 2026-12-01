package com.spotify.clone.core.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.model.Track

// Component metrics (spec 4.2).
private val IconTileSize = 28.dp
private val IconTileGlyph = 18.dp
private val ChevronSize = 14.dp
private val GroupInsetWithIcon = 56.dp
private val ExplicitBadge = 14.dp
private val PlayingBars = 18.dp
private const val ScrimAlpha = 0.4f

/** 0.5 dp `separator` line with an optional start inset (spec 4.13). */
@Composable
fun EchoDivider(startInset: Dp = 0.dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(start = startInset)
            .heightIn(min = Echo.spacing.hairline, max = Echo.spacing.hairline)
            .background(Echo.colors.separator),
    )
}

/** Shared row chrome: press highlight, 64 dp min height, hairline separator, leading/trailing slots. */
@Composable
internal fun EchoRowLayout(
    leading: (@Composable () -> Unit)?,
    trailing: (@Composable () -> Unit)?,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    showSeparator: Boolean,
    modifier: Modifier,
    onClickLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val s = Echo.spacing
    Box(
        modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.echoRowPress(role = Role.Button, onClickLabel = onClickLabel, onLongClick = onLongClick, onClick = onClick)
                else Modifier,
            ),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = s.rowMinHeight)
                .padding(start = s.rowLeadingPadding, end = if (trailing != null) s.rowTrailingPadding else s.screenMargin, top = s.s2, bottom = s.s2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(s.rowArtGap))
            }
            Column(Modifier.weight(1f), content = content)
            trailing?.invoke()
        }
        if (showSeparator) {
            EchoDivider(if (leading != null) s.trackHairlineInset else s.screenMargin, Modifier.align(Alignment.BottomStart))
        }
    }
}

/** Generic list row (spec 4.2). [active] tints the title with the accent (playing / current). */
@Composable
fun EchoRow(
    leading: (@Composable () -> Unit)? = null,
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    showSeparator: Boolean = true,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    active: Boolean = false,
) {
    val c = Echo.colors
    val titleColor = animateColorAsState(
        targetValue = if (active) c.accent else c.textPrimary,
        animationSpec = EchoMotion.effectsFast(),
        label = "row_active_tint",
    ).value
    EchoRowLayout(leading, trailing, onClick, onLongClick, showSeparator, modifier) {
        Text(title, style = Echo.type.body.emphasized(), color = titleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (subtitle != null) {
            Text(subtitle, style = Echo.type.subhead, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Track row (spec 4.2): 48 dp art, accent title + acoustic mark when playing, hairline separator.
 * Long press = [onMore]. Swipe actions keep the frozen [SwipeableTrackRow] contract.
 */
@Composable
fun EchoTrackRow(
    track: Track,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onMore: (() -> Unit)? = null,
    onSwipeQueue: (() -> Unit)? = null,
    onSwipeFavorite: (() -> Unit)? = null,
    showSeparator: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val c = Echo.colors
    val subtitle = if (track.albumName.isNotBlank() && !track.albumName.equals("Single", ignoreCase = true)) {
        "${track.artistName} · ${track.albumName}"
    } else track.artistName
    val actions = remember(onSwipeQueue, onSwipeFavorite, track.isFavorite) {
        listOfNotNull(
            onSwipeQueue?.let { CustomAccessibilityAction("Add to queue") { it(); true } },
            onSwipeFavorite?.let { CustomAccessibilityAction(if (track.isFavorite) "Unlike" else "Like") { it(); true } },
        )
    }
    val row: @Composable (Modifier) -> Unit = { mod ->
        EchoRowLayout(
            leading = {
                Box(Modifier.size(Echo.spacing.artRow).clip(Echo.shapes.thumb)) {
                    EchoArtworkImage(
                        imageUrl = track.coverArtUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        seedKey = "${track.title}_${track.artistName}",
                        iconSize = Echo.spacing.iconDefault,
                    )
                    val reduced = LocalReducedMotion.current
                    AnimatedVisibility(
                        visible = isPlaying,
                        enter = if (reduced) fadeIn(tween(EchoMotion.ReducedMotionFade)) else fadeIn(EchoMotion.effectsFast()) + scaleIn(EchoMotion.snappy(), initialScale = 0.85f),
                        exit = fadeOut(tween(EchoMotion.DurationPress)) + if (reduced) androidx.compose.animation.ExitTransition.None else scaleOut(tween(EchoMotion.DurationPress), targetScale = 0.85f),
                    ) {
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = ScrimAlpha)), contentAlignment = Alignment.Center) {
                            LivingEqualizer(isPlaying = true, barColor = c.onArt, maxHeight = PlayingBars)
                        }
                    }
                }
            },
            trailing = if (onMore != null) {
                { EchoIconButton(Icons.Filled.MoreHoriz, "More options", onMore, tint = c.textSecondary) }
            } else null,
            onClick = onClick,
            onLongClick = onMore,
            showSeparator = showSeparator,
            modifier = if (onSwipeQueue == null && actions.isNotEmpty()) mod.semantics { customActions = actions } else mod,
            onClickLabel = "Play ${track.title}",
        ) {
            EchoMarqueeText(
                text = track.title,
                color = if (isPlaying) c.accent else c.textPrimary,
                style = Echo.type.body.emphasized(),
                enabled = isPlaying,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (track.isExplicit) {
                    Box(
                        Modifier
                            .defaultMinSize(minWidth = ExplicitBadge, minHeight = ExplicitBadge)
                            .clip(Echo.shapes.badge)
                            .background(c.textSecondary)
                            .padding(horizontal = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("E", style = Echo.type.caption2, color = c.bg) }
                    Spacer(Modifier.width(Echo.spacing.s1))
                }
                Text(subtitle, style = Echo.type.subhead, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (onSwipeQueue != null) {
        SwipeableTrackRow(
            isFavorite = track.isFavorite,
            onSwipeQueue = onSwipeQueue,
            onSwipeFavorite = onSwipeFavorite,
            modifier = modifier,
        ) { row(Modifier) }
    } else {
        row(modifier)
    }
}

/** 28 dp `fill` tile with an accent glyph; the only icon-tile style (no rainbow tiles). */
@Composable
internal fun EchoIconTile(icon: ImageVector, modifier: Modifier = Modifier, tint: Color = Echo.colors.accent, size: Dp = IconTileSize) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(Echo.radius.r8)).background(Echo.colors.fill),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(IconTileGlyph))
    }
}

/** One grouped-list cell (spec 4.2). A non-null [checked] makes it a switch cell. */
@Composable
internal fun EchoGroupCell(
    icon: ImageVector?,
    title: String,
    subtitle: String? = null,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    danger: Boolean = false,
    showSeparator: Boolean = false,
    checked: Boolean? = null,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val c = Echo.colors
    val s = Echo.spacing
    val haptics = rememberEchoHaptics()
    val isSwitch = checked != null && onCheckedChange != null
    val click: (() -> Unit)? = if (isSwitch) {
        { haptics.perform(if (checked == true) EchoHapticType.ToggleOff else EchoHapticType.ToggleOn); onCheckedChange?.invoke(checked != true) }
    } else onClick
    Box(
        modifier
            .fillMaxWidth()
            .then(if (click != null) Modifier.echoRowPress(role = if (isSwitch) Role.Switch else Role.Button, onClick = click) else Modifier)
            .semantics { if (isSwitch) stateDescription = if (checked == true) "On" else "Off" },
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = s.rowMinHeightCompact).padding(horizontal = s.s4, vertical = s.s3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                EchoIconTile(icon, tint = if (danger) c.danger else c.accent)
                Spacer(Modifier.width(s.s3))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = Echo.type.body, color = if (danger) c.danger else c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = Echo.type.footnote, color = c.textSecondary)
            }
            if (value != null) {
                Spacer(Modifier.width(s.s2))
                Text(value, style = Echo.type.body, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            when {
                isSwitch -> {
                    Spacer(Modifier.width(s.s3))
                    Switch(
                        checked = checked == true,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = c.accent,
                            checkedThumbColor = c.onAccent,
                            checkedBorderColor = Color.Transparent,
                            uncheckedTrackColor = if (c.isDark) c.fillPressed else c.textTertiary.copy(alpha = 0.45f),
                            uncheckedThumbColor = Color.White,
                            uncheckedBorderColor = Color.Transparent,
                        ),
                    )
                }
                trailing != null -> trailing()
                click != null -> Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(ChevronSize))
            }
        }
        if (showSeparator) {
            EchoDivider(if (icon != null) GroupInsetWithIcon else s.screenMargin, Modifier.align(Alignment.BottomStart))
        }
    }
}

class EchoGroupScope internal constructor() {
    internal val cells = mutableListOf<@Composable (showSeparator: Boolean) -> Unit>()

    fun row(
        icon: ImageVector? = null,
        title: String,
        value: String? = null,
        onClick: (() -> Unit)? = null,
        trailing: (@Composable () -> Unit)? = null,
        subtitle: String? = null,
        danger: Boolean = false,
    ) {
        cells += { sep -> EchoGroupCell(icon, title, subtitle, value, onClick, trailing, danger, sep) }
    }

    fun switchRow(
        icon: ImageVector? = null,
        title: String,
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit,
        subtitle: String? = null,
    ) {
        cells += { sep -> EchoGroupCell(icon, title, subtitle, showSeparator = sep, checked = checked, onCheckedChange = onCheckedChange) }
    }

    /** Escape hatch for cells that are not text rows (sliders, pickers). Drawn edge to edge. */
    fun custom(content: @Composable () -> Unit) {
        cells += { sep ->
            Box { content(); if (sep) EchoDivider(Echo.spacing.screenMargin, Modifier.align(Alignment.BottomStart)) }
        }
    }
}

/** Grouped list (spec 4.2): one `surface` r16 container, no gaps, hairlines between cells. */
@Composable
fun EchoGroupSection(
    header: String? = null,
    footer: String? = null,
    modifier: Modifier = Modifier,
    content: EchoGroupScope.() -> Unit,
) {
    val c = Echo.colors
    val s = Echo.spacing
    val inSheet = LocalEchoInSheet.current
    val outerPad = if (inSheet) 0.dp else s.screenMargin
    val labelPad = if (inSheet) s.s1 else s.screenMargin
    val cardBg = if (inSheet && c.isDark) c.surfaceRaised else c.surface
    val cells = EchoGroupScope().apply(content).cells
    Column(modifier.fillMaxWidth()) {
        if (header != null) {
            Text(
                header.uppercase(),
                style = Echo.type.footnote.eyebrow(),
                color = c.textSecondary,
                modifier = Modifier.padding(horizontal = labelPad, vertical = s.s2).semantics { heading() },
            )
        }
        Column(Modifier.padding(horizontal = outerPad).fillMaxWidth().clip(Echo.shapes.card).background(cardBg)) {
            cells.forEachIndexed { i, cell -> cell(i < cells.lastIndex) }
        }
        if (footer != null) {
            Text(footer, style = Echo.type.footnote, color = c.textSecondary, modifier = Modifier.padding(horizontal = labelPad, vertical = s.s2))
        }
    }
}

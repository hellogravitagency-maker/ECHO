package com.spotify.clone.core.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

// Component metrics (spec 4.1, 4.10, 4.11).
private val ButtonHeight = 50.dp
private val ButtonHeightCompact = 44.dp
private val ButtonPadding = 24.dp
private val ButtonIcon = 20.dp
private val PairHeight = 48.dp
private val IconButtonVisual = 36.dp
private val IconButtonGlyphInset = 20.dp
private val ChipHeight = 32.dp
private val SegmentedHeight = 36.dp
private val SegmentedInset = 2.dp
private const val DisabledAlpha = 0.4f
private const val PressedIconScale = 0.92f
private const val PressOverlayAlpha = 0.12f

enum class EchoButtonStyle { Filled, Tinted, Plain, Destructive }
enum class EchoButtonSize { Regular, Compact }
enum class EchoIconButtonStyle { Plain, Tinted, OnArt }

/** Label + optional glyph + click. Shared by [EchoActionPair] and [EchoSheet]/[EchoEmptyState] actions. */
@Immutable
data class EchoAction(val label: String, val onClick: () -> Unit, val icon: ImageVector? = null)

/** Pill button (spec 4.1). Full-width CTA = pass `Modifier.fillMaxWidth()`. */
@Composable
fun EchoButton(
    text: String,
    onClick: () -> Unit,
    style: EchoButtonStyle = EchoButtonStyle.Filled,
    size: EchoButtonSize = EchoButtonSize.Regular,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val c = Echo.colors
    val plain = style == EchoButtonStyle.Plain
    val bg: Color
    val fg: Color
    when (style) {
        EchoButtonStyle.Filled -> { bg = c.accent; fg = c.onAccent }
        EchoButtonStyle.Tinted -> { bg = c.accentFill; fg = c.accent }
        EchoButtonStyle.Plain -> { bg = Color.Transparent; fg = c.accent }
        EchoButtonStyle.Destructive -> { bg = c.danger.copy(alpha = 0.14f); fg = c.danger }
    }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val overlay = if (pressed && style == EchoButtonStyle.Filled) {
        (if (c.isDark) Color.White else Color.Black).copy(alpha = PressOverlayAlpha)
    } else Color.Transparent
    val height = if (size == EchoButtonSize.Compact) ButtonHeightCompact else ButtonHeight
    Row(
        modifier = modifier
            .alpha(if (!enabled) DisabledAlpha else if (plain && pressed) 0.4f else 1f)
            .echoPressScale(source, enabled = enabled && !plain)
            .defaultMinSize(minHeight = if (plain) Echo.spacing.minHitArea else height)
            .clip(Echo.shapes.pill)
            .background(bg)
            .background(overlay)
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (plain) Echo.spacing.s3 else ButtonPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, contentDescription = null, tint = fg, modifier = Modifier.size(ButtonIcon))
            Spacer(Modifier.width(Echo.spacing.s2))
        }
        Text(
            text,
            style = if (size == EchoButtonSize.Compact) Echo.type.subhead.emphasized() else Echo.type.headline,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Two equal secondary actions, e.g. Play / Shuffle (spec 4.1). */
@Composable
fun EchoActionPair(primary: EchoAction, secondary: EchoAction, modifier: Modifier = Modifier) {
    val c = Echo.colors
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s3)) {
        for (a in listOf(primary, secondary)) {
            Row(
                Modifier
                    .weight(1f)
                    .echoPress(haptic = EchoHapticType.Selection, onClick = a.onClick)
                    .height(PairHeight)
                    .clip(Echo.shapes.squircle(Echo.radius.r12))
                    .background(c.fill)
                    .border(Echo.spacing.hairline, c.separator, Echo.shapes.squircle(Echo.radius.r12)),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (a.icon != null) {
                    Icon(a.icon, contentDescription = null, tint = c.accent, modifier = Modifier.size(ButtonIcon))
                    Spacer(Modifier.width(Echo.spacing.s2))
                }
                Text(a.label, style = Echo.type.headline, color = c.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** 44 dp hit area; Tinted/OnArt draw a 36 dp circle (spec 4.1). */
@Composable
fun EchoIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    style: EchoIconButtonStyle = EchoIconButtonStyle.Plain,
    tint: Color? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = Echo.colors
    val hit = Echo.spacing.minHitArea
    Box(
        modifier
            .alpha(if (enabled) 1f else DisabledAlpha)
            .size(hit)
            .echoPress(enabled = enabled, pressedScale = PressedIconScale, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val visual = when (style) {
            EchoIconButtonStyle.Plain -> Modifier.size(hit)
            EchoIconButtonStyle.Tinted -> Modifier.size(IconButtonVisual).clip(CircleShape).background(c.fill)
            EchoIconButtonStyle.OnArt -> Modifier.size(IconButtonVisual).echoMaterial(EchoMaterialKind.OnArt, CircleShape)
        }
        Box(visual, contentAlignment = Alignment.Center) {
            Icon(
                icon,
                contentDescription = contentDescription,
                tint = tint ?: if (style == EchoIconButtonStyle.OnArt) c.onArt else c.textPrimary,
                modifier = Modifier.size(if (style == EchoIconButtonStyle.Plain) Echo.spacing.iconDefault else IconButtonGlyphInset),
            )
        }
    }
}

/** Filter chip: 32 dp pill inside a 44 dp hit area (spec 4.11). */
@Composable
fun EchoChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Echo.colors
    val reduced = LocalReducedMotion.current
    val bg by animateColorAsState(if (selected) c.accent else c.fill, EchoMotion.effectsFast(), label = "chip_bg")
    val fg by animateColorAsState(if (selected) c.onAccent else c.textPrimary, EchoMotion.effectsFast(), label = "chip_fg")
    val border by animateColorAsState(
        if (selected) c.accent else c.separator.copy(alpha = 0.45f),
        EchoMotion.effectsFast(),
        label = "chip_border",
    )
    val selectedScale by animateFloatAsState(
        targetValue = if (selected && !reduced) 1.03f else 1f,
        animationSpec = EchoMotion.Pop,
        label = "chip_scale",
    )
    Box(
        modifier
            .defaultMinSize(minHeight = Echo.spacing.minHitArea)
            .graphicsLayer {
                scaleX = selectedScale
                scaleY = selectedScale
            }
            .echoPress(haptic = EchoHapticType.Selection, onClick = onClick)
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .height(ChipHeight)
                .clip(Echo.shapes.pill)
                .background(bg)
                .border(Echo.spacing.hairline, border, Echo.shapes.pill)
                .padding(horizontal = Echo.spacing.s4),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text,
                style = if (selected) Echo.type.subhead.emphasized() else Echo.type.subhead,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Segmented control with one shared thumb that slides behind the labels (spec 4.10). */
@Composable
fun <T> EchoSegmented(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Echo.colors
    val haptics = rememberEchoHaptics()
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val index = options.indexOf(selected).coerceAtLeast(0)
    val pos by animateFloatAsState(
        targetValue = index.toFloat(),
        animationSpec = if (LocalReducedMotion.current) snap() else EchoMotion.Snappy,
        label = "segmented_thumb",
    )
    Box(modifier.fillMaxWidth().height(Echo.spacing.minHitArea), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(SegmentedHeight)
                .clip(Echo.shapes.rounded(Echo.radius.r8 + SegmentedInset))
                .background(c.fill)
                .padding(SegmentedInset),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(1f / options.size.coerceAtLeast(1))
                    .fillMaxHeight()
                    .graphicsLayer { translationX = (if (isRtl) -pos else pos) * size.width }
                    .clip(RoundedCornerShape(Echo.radius.r8))
                    .background(c.surfaceRaised),
            )
        }
        Row(Modifier.fillMaxSize().padding(horizontal = SegmentedInset).selectableGroup()) {
            options.forEachIndexed { i, option ->
                val on = i == index
                val labelColor by animateColorAsState(
                    targetValue = if (on) c.textPrimary else c.textSecondary,
                    animationSpec = EchoMotion.effectsFast(),
                    label = "seg_label_$i",
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics { this.selected = on }
                        .clickable(interactionSource = null, indication = null, role = Role.Tab) {
                            if (!on) {
                                haptics.perform(EchoHapticType.Selection)
                                onSelect(option)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label(option),
                        style = if (on) Echo.type.footnote.emphasized() else Echo.type.footnote,
                        color = labelColor,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Monochrome monogram circle; 44 dp hit area when clickable (spec 4.13). */
@Composable
fun EchoAvatar(
    initial: String,
    gradient: List<Color> = emptyList(),
    size: Dp = Echo.spacing.avatarSmall,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    contentDescription: String = "Profile",
) {
    val c = Echo.colors
    val bgColor = gradient.firstOrNull() ?: c.accent
    val fgColor = echoContrastOn(bgColor)
    val hit = if (onClick != null) maxOf(size, Echo.spacing.minHitArea) else size
    Box(
        modifier
            .size(hit)
            .semantics(mergeDescendants = true) { this.contentDescription = contentDescription }
            .then(if (onClick != null) Modifier.echoPress(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(bgColor)
                .border(Echo.spacing.hairline, c.separator, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(initial.take(1).uppercase(), style = Echo.type.headline, color = fgColor)
        }
    }
}

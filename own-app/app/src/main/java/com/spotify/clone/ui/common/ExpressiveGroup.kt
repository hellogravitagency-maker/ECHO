package com.spotify.clone.ui.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoGroupCell
import com.spotify.clone.core.designsystem.EchoIconTile
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.eyebrow

/*
 * Deprecated grouped-list API. Everything here is a thin wrapper over `EchoGroupSection` /
 * `EchoGroupScope` cells and `EchoRow` (flat `surface` cells, hairline separators, no gaps).
 * Colour parameters are accepted for source compatibility and ignored (no rainbow tiles).
 */
enum class GroupPosition { SINGLE, TOP, MIDDLE, BOTTOM }

val GroupOuterRadius: Dp = EchoRadius.r16
val GroupInnerRadius: Dp = 0.dp
val GroupGap: Dp = 0.dp

fun groupShape(
    position: GroupPosition,
    outerRadius: Dp = GroupOuterRadius,
    innerRadius: Dp = GroupInnerRadius,
): RoundedCornerShape = when (position) {
    GroupPosition.SINGLE -> RoundedCornerShape(outerRadius)
    GroupPosition.TOP -> RoundedCornerShape(outerRadius, outerRadius, innerRadius, innerRadius)
    GroupPosition.MIDDLE -> RoundedCornerShape(innerRadius)
    GroupPosition.BOTTOM -> RoundedCornerShape(innerRadius, innerRadius, outerRadius, outerRadius)
}

fun groupPositionFor(index: Int, count: Int): GroupPosition = when {
    count <= 1 -> GroupPosition.SINGLE
    index == 0 -> GroupPosition.TOP
    index == count - 1 -> GroupPosition.BOTTOM
    else -> GroupPosition.MIDDLE
}

private fun GroupPosition.hasSeparatorBelow() = this == GroupPosition.TOP || this == GroupPosition.MIDDLE

/** One flat `surface` cell clipped to its position in the group. */
@Composable
private fun GroupCell(position: GroupPosition, modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth().clip(groupShape(position)).background(Echo.colors.surface)) { content() }
}

@Deprecated("Use EchoGroupSection(header = ...)")
@Composable
fun ExpressiveSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text.uppercase(),
        style = Echo.type.footnote.eyebrow(),
        color = Echo.colors.textSecondary,
        modifier = modifier,
    )
}

@Deprecated("Use EchoGroupSection")
@Composable
fun ExpressiveGroup(
    rowCount: Int,
    modifier: Modifier = Modifier,
    gap: Dp = GroupGap,
    content: @Composable (index: Int, position: GroupPosition) -> Unit,
) {
    Column(modifier) {
        for (i in 0 until rowCount) {
            content(i, groupPositionFor(i, rowCount))
        }
    }
}

@Deprecated("Use Modifier.echoPress / echoRowPress")
@Composable
fun rememberGroupPressScale(interactionSource: MutableInteractionSource): Float {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = if (pressed) tween(EchoMotion.DurationPress) else EchoMotion.Snappy,
        label = "groupPressScale",
    )
    return scale
}

@Deprecated("Use the icon tile of EchoGroupSection rows")
@Composable
fun GroupIconBadge(
    icon: ImageVector,
    container: Color,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
) = EchoIconTile(icon, modifier, size = size)

@Deprecated("Use EchoGroupSection { row(...) }")
@Composable
fun ExpressiveGroupRow(
    icon: ImageVector,
    title: String,
    position: GroupPosition,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    iconContainer: Color = Color.Unspecified,
    iconTint: Color = Color.Unspecified,
    danger: Boolean = false,
    highlighted: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) = GroupCell(position, modifier) {
    EchoGroupCell(icon, title, subtitle, null, onClick, trailing, danger, position.hasSeparatorBelow())
}

@Deprecated("Use EchoRow")
@Composable
fun ExpressiveGroupTrackRow(
    title: String,
    subtitle: String,
    position: GroupPosition,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    leading: @Composable () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) = GroupCell(position, modifier) {
    EchoRow(
        leading = leading,
        title = title,
        subtitle = subtitle,
        trailing = trailing,
        onClick = onClick,
        showSeparator = position.hasSeparatorBelow(),
        onLongClick = onLongClick,
        active = isPlaying,
    )
}

@Deprecated("Use EchoGroupSection { switchRow(...) }")
@Composable
fun ExpressiveGroupToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    position: GroupPosition,
    modifier: Modifier = Modifier,
    iconContainer: Color = Color.Unspecified,
    iconTint: Color = Color.Unspecified,
    highlighted: Boolean = false,
) = GroupCell(position, modifier) {
    EchoGroupCell(
        icon, title, subtitle,
        showSeparator = position.hasSeparatorBelow(),
        checked = checked,
        onCheckedChange = onCheckedChange,
    )
}

@Deprecated("Use EchoRow with a check trailing")
@Composable
fun ExpressiveGroupSelectRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    position: GroupPosition,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badgeContainer: Color = Color.Unspecified,
    badgeTint: Color = Color.Unspecified,
    leadingContent: (@Composable () -> Unit)? = null,
) = GroupCell(position, modifier) {
    EchoRow(
        leading = leadingContent ?: { EchoIconTile(icon) },
        title = title,
        subtitle = subtitle,
        trailing = if (selected) {
            { Icon(Icons.Filled.Check, contentDescription = "Selected", tint = Echo.colors.accent, modifier = Modifier.size(Echo.spacing.iconDefault)) }
        } else null,
        onClick = onClick,
        showSeparator = position.hasSeparatorBelow(),
        active = selected,
    )
}

@Deprecated("Settings and Library move to EchoLargeTitleScaffold")
/**
 * Curved top viewport clip for scrollable grouped lists so rows clip smoothly at [cornerRadius].
 */
class TopCurvedSectionClipShape(
    val horizontalInset: Dp = 16.dp,
    val cornerRadius: Dp = GroupOuterRadius,
    val topInset: Dp = 0.dp,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val insetPx = with(density) { horizontalInset.toPx() }
        val radiusPx = with(density) { cornerRadius.toPx() }
        val topOffsetPx = with(density) { topInset.toPx() }
        val left = insetPx
        val right = size.width - insetPx
        if (right <= left || size.height <= topOffsetPx) {
            return Outline.Rectangle(Rect(0f, 0f, size.width, size.height))
        }
        val r = radiusPx.coerceAtMost((right - left) / 2f).coerceAtMost(size.height - topOffsetPx)

        val path = Path().apply {
            moveTo(0f, size.height)
            lineTo(0f, topOffsetPx + r)
            lineTo(left, topOffsetPx + r)
            arcTo(
                rect = Rect(left, topOffsetPx, left + 2f * r, topOffsetPx + 2f * r),
                startAngleDegrees = 180f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false,
            )
            lineTo(right - r, topOffsetPx)
            arcTo(
                rect = Rect(right - 2f * r, topOffsetPx, right, topOffsetPx + 2f * r),
                startAngleDegrees = 270f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false,
            )
            lineTo(size.width, topOffsetPx + r)
            lineTo(size.width, size.height)
            close()
        }
        return Outline.Generic(path)
    }

    @Suppress("DEPRECATION")
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TopCurvedSectionClipShape) return false
        return horizontalInset == other.horizontalInset &&
            cornerRadius == other.cornerRadius &&
            topInset == other.topInset
    }

    override fun hashCode(): Int {
        var result = horizontalInset.hashCode()
        result = 31 * result + cornerRadius.hashCode()
        result = 31 * result + topInset.hashCode()
        return result
    }
}

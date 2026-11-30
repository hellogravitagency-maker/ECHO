package com.spotify.clone.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoNavBar

/**
 * Static (non-scrolling) header: an [EchoNavBar] at rest plus the large title, optional subtitle and
 * [bottomContent]. Screens with a list should use `EchoLargeTitleScaffold` instead.
 */
@Deprecated("Use EchoLargeTitleScaffold / EchoNavBar")
@Composable
fun AppleGlassHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    containerColor: Color = Color.Unspecified,
    scrollFadeEnabled: Boolean = true,
    bottomContent: (@Composable ColumnScope.() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = Echo.colors
    Column(
        modifier
            .fillMaxWidth()
            .zIndex(2f)
            .background(if (containerColor.isSpecified) containerColor else c.bg),
    ) {
        EchoNavBar(title = title, onBack = onBack, actions = actions, progress = { 0f })
        Column(Modifier.padding(horizontal = Echo.spacing.screenMargin)) {
            Text(title, style = Echo.type.largeTitle, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = Echo.type.subhead, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        bottomContent?.invoke(this)
    }
}

@Deprecated("Use EchoLargeTitleScaffold / EchoNavBar")
@Composable
fun ExpressiveHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    containerColor: Color = Color.Unspecified,
    bottomContent: (@Composable ColumnScope.() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    @Suppress("DEPRECATION")
    AppleGlassHeader(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        onBack = onBack,
        containerColor = containerColor,
        bottomContent = bottomContent,
        actions = actions,
    )
}

@Deprecated("Use EchoIconButton(style = Tinted)")
@Composable
fun HeaderActionIcon(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
) = EchoIconButton(icon, contentDescription, onClick, EchoIconButtonStyle.Tinted)

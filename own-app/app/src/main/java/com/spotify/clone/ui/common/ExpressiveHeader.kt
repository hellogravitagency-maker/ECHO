package com.spotify.clone.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.spotify.clone.core.designsystem.LocalIsDarkTheme

@Composable
internal fun headerGlassWash(): Brush {
    val scheme = MaterialTheme.colorScheme
    return Brush.horizontalGradient(
        listOf(
            scheme.primary.copy(alpha = 0.06f),
            Color.Transparent,
            scheme.tertiary.copy(alpha = 0.04f),
        ),
    )
}

/**
 * Apple-style translucent floating glass header with smooth progressive scroll-edge fade
 * (zero hard borders or bottom boxes) so scrolling content glides underneath cleanly.
 * Preserves full signature compatibility with [ExpressiveHeader].
 */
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
    val isGlass = isLiquidGlassSupported()
    val isDark = LocalIsDarkTheme.current
    val isCustomColor = containerColor != Color.Unspecified
    val isTransparent = isCustomColor && containerColor == Color.Transparent

    val baseSurfaceColor = when {
        isCustomColor -> containerColor
        isGlass -> MaterialTheme.colorScheme.background.copy(alpha = if (isDark) 0.88f else 0.92f)
        else -> MaterialTheme.colorScheme.background.copy(alpha = 0.97f)
    }

    val fadeTailHeight = if (scrollFadeEnabled && !isTransparent) 18.dp else 0.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(2f),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (!isTransparent) {
                        Modifier.background(baseSurfaceColor)
                    } else {
                        Modifier
                    },
                )
                .then(
                    if (isGlass && !isCustomColor) {
                        Modifier.background(headerGlassWash())
                    } else {
                        Modifier
                    },
                ),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                    )
                    .padding(bottom = if (bottomContent != null) 4.dp else 8.dp),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(top = 6.dp, bottom = if (bottomContent != null) 6.dp else 0.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onBack != null) {
                            FilledTonalIconButton(
                                onClick = onBack,
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = if (isGlass) {
                                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.72f else 0.86f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                ),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                            Spacer(Modifier.width(12.dp))
                        }

                        val titleStyle = if (title.length > 10) {
                            MaterialTheme.typography.headlineSmall.copy(
                                fontSize = 24.sp,
                                lineHeight = 29.sp,
                            )
                        } else {
                            MaterialTheme.typography.headlineMedium
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                title,
                                style = titleStyle,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                            subtitle?.let {
                                Spacer(Modifier.height(1.dp))
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Spacer(Modifier.width(6.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            actions()
                        }
                    }
                }
                bottomContent?.invoke(this)
            }
        }

        // Progressive scroll-edge fade skirt: smoothly dissolves chrome into scrolling content
        if (fadeTailHeight > 0.dp) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(fadeTailHeight)
                    .background(
                        Brush.verticalGradient(
                            0.0f to baseSurfaceColor,
                            0.45f to baseSurfaceColor.copy(alpha = baseSurfaceColor.alpha * 0.55f),
                            1.0f to Color.Transparent,
                        ),
                    ),
            )
        }
    }
}

/**
 * Unified top header preserving all existing [ExpressiveHeader] call sites while
 * upgrading to Apple-grade translucent glass + progressive scroll-edge fade.
 */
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
    AppleGlassHeader(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        onBack = onBack,
        containerColor = containerColor,
        scrollFadeEnabled = true,
        bottomContent = bottomContent,
        actions = actions,
    )
}

@Composable
fun HeaderActionIcon(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
) {
    val isGlass = isLiquidGlassSupported()
    val isDark = LocalIsDarkTheme.current
    FilledTonalIconButton(
        onClick = onClick,
        modifier = Modifier.size(40.dp),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = if (isGlass) {
                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.72f else 0.86f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(20.dp))
    }
}

package com.spotify.clone.ui.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotify.clone.core.designsystem.echoPressable
import com.spotify.clone.core.settings.NavBarStyle
import com.spotify.clone.core.settings.SettingsManager
import com.spotify.clone.ui.common.ExpressiveMotion
import com.spotify.clone.ui.common.LiquidGlassPreset
import com.spotify.clone.ui.common.isLiquidGlassSupported
import com.spotify.clone.ui.common.liquidGlassChrome
import com.spotify.clone.ui.common.liquidGlassContainerColor
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance

enum class MainTab(
    val title: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector = icon,
) {
    HOME("Home", Icons.Outlined.Home, Icons.Rounded.Home),
    SEARCH("Search", Icons.Outlined.Search, Icons.Rounded.Search),
    LIBRARY("Library", Icons.Outlined.LibraryMusic, Icons.Rounded.LibraryMusic),
}

object FloatingNavDefaults {
    val ContentBottomPadding = 112.dp

    @Composable
    fun contentBottomPadding(): Dp {
        val navBarStyle by SettingsManager.navBarStyle.collectAsState()
        val basePadding = when (navBarStyle) {
            NavBarStyle.HIDDEN -> 16.dp
            NavBarStyle.LIQUID_PILL -> ContentBottomPadding
            NavBarStyle.MATERIAL_DOCK -> 84.dp
        }
        return basePadding +
            LocalMiniPlayerScrollClearance.current +
            WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    }
}

private val DockShape: CornerBasedShape = CircleShape
private val PillShape: Shape = CircleShape

@Composable
internal fun FloatingNavBar(
    tabs: List<MainTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    navBarStyle: NavBarStyle,
    onOpenCreate: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (navBarStyle == NavBarStyle.HIDDEN) return
    val liquidGlass = isLiquidGlassSupported()
    val glassNavBounds = remember { mutableStateMapOf<Int, Rect>() }

    if (navBarStyle == NavBarStyle.MATERIAL_DOCK) {
        val navContainerColor = liquidGlassContainerColor(
            MaterialTheme.colorScheme.surfaceContainer,
            enabled = liquidGlass,
            preset = LiquidGlassPreset.BottomNavigation,
        )
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .then(
                    if (liquidGlass) {
                        Modifier.liquidGlassChrome(
                            RoundedCornerShape(0.dp),
                            enabled = true,
                            preset = LiquidGlassPreset.BottomNavigation,
                        )
                    } else {
                        Modifier
                    },
                ),
            shape = RoundedCornerShape(0.dp),
            color = navContainerColor,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            tonalElevation = if (liquidGlass) 0.dp else 3.dp,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(68.dp)
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEachIndexed { index, tab ->
                        val selected = selectedIndex == index
                        val indicatorColor by animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (liquidGlass) 0.52f else 1f)
                            } else Color.Transparent,
                            animationSpec = ExpressiveMotion.effectsDefault(),
                            label = "md3IndicatorColor_$index",
                        )
                        val indicatorWidth by animateDpAsState(
                            targetValue = if (selected) 64.dp else 32.dp,
                            animationSpec = ExpressiveMotion.spatialDefault(),
                            label = "md3IndicatorWidth_$index",
                        )
                        val iconTint by animateColorAsState(
                            targetValue = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            animationSpec = ExpressiveMotion.effectsDefault(),
                            label = "md3IconTint_$index",
                        )
                        val labelColor by animateColorAsState(
                            targetValue = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            animationSpec = ExpressiveMotion.effectsDefault(),
                            label = "md3LabelColor_$index",
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable(
                                    interactionSource = remember(index) { MutableInteractionSource() },
                                    indication = ripple(bounded = false, radius = 32.dp),
                                    onClick = { onSelect(index) },
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .height(32.dp)
                                    .width(indicatorWidth)
                                    .clip(CircleShape)
                                    .background(indicatorColor),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.icon,
                                    contentDescription = tab.title,
                                    tint = iconTint,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = tab.title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = labelColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (onOpenCreate != null) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = ripple(bounded = false, radius = 32.dp),
                                    onClick = onOpenCreate,
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Create",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Create",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        return
    }

    // Apple-style Floating Liquid Glass Pill + Detached '+' Create Action
    Row(
        modifier = modifier
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = DockShape,
            color = liquidGlassContainerColor(
                MaterialTheme.colorScheme.surfaceContainerHigh,
                enabled = liquidGlass,
                preset = LiquidGlassPreset.BottomNavigation,
            ),
            tonalElevation = if (liquidGlass) 0.dp else 6.dp,
            shadowElevation = if (liquidGlass) 0.dp else 10.dp,
            modifier = Modifier.liquidGlassChrome(
                DockShape,
                enabled = liquidGlass,
                preset = LiquidGlassPreset.BottomNavigation,
            ),
        ) {
            Row(
                modifier = Modifier
                    .pointerInput(tabs, selectedIndex) {
                        val bridge = 8.dp.toPx()
                        val hitIndex: (Offset) -> Int? = { pos ->
                            glassNavBounds.entries
                                .firstOrNull { it.value.inflate(bridge).contains(pos) }
                                ?.key
                        }
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val initialHit = hitIndex(down.position)
                            if (initialHit != null && initialHit != selectedIndex) {
                                onSelect(initialHit)
                            }
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || !change.pressed) break
                                val currentHit = hitIndex(change.position)
                                if (currentHit != null && currentHit != selectedIndex) {
                                    onSelect(currentHit)
                                }
                            }
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEachIndexed { index, tab ->
                    val selected = selectedIndex == index
                    FloatingNavItem(
                        label = tab.title,
                        icon = if (selected) tab.selectedIcon else tab.icon,
                        selected = selected,
                        onClick = { onSelect(index) },
                        modifier = Modifier.onGloballyPositioned { coords ->
                            glassNavBounds[index] = coords.boundsInParent()
                        },
                    )
                }
            }
        }

        if (onOpenCreate != null) {
            Surface(
                shape = CircleShape,
                color = liquidGlassContainerColor(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                    enabled = liquidGlass,
                    preset = LiquidGlassPreset.BottomNavigation,
                ),
                tonalElevation = if (liquidGlass) 0.dp else 6.dp,
                shadowElevation = if (liquidGlass) 0.dp else 10.dp,
                modifier = Modifier
                    .size(56.dp)
                    .liquidGlassChrome(
                        CircleShape,
                        enabled = liquidGlass,
                        preset = LiquidGlassPreset.BottomNavigation,
                    )
                    .echoPressable(scaleOnPress = 0.94f, hapticOnClick = true, onClick = onOpenCreate),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Create",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun FloatingNavPill(
    tab: MainTab,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val liquidGlass = isLiquidGlassSupported()
    Surface(
        onClick = onClick,
        shape = PillShape,
        color = liquidGlassContainerColor(
            MaterialTheme.colorScheme.surfaceContainerHigh,
            enabled = liquidGlass,
            preset = LiquidGlassPreset.BottomNavigation,
        ),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = if (liquidGlass) 0.dp else 6.dp,
        shadowElevation = if (liquidGlass) 0.dp else 10.dp,
        modifier = modifier.liquidGlassChrome(
            CircleShape,
            enabled = liquidGlass,
            preset = LiquidGlassPreset.BottomNavigation,
        ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = tab.selectedIcon,
                contentDescription = tab.title,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun FloatingNavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val liquidGlass = isLiquidGlassSupported()
    val backgroundColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (liquidGlass) 0.88f else 1f)
        } else {
            Color.Transparent
        },
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "navItemBackground",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "navItemContent",
    )

    Surface(
        onClick = onClick,
        shape = PillShape,
        color = backgroundColor,
        modifier = modifier.height(48.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .width(74.dp)
                .fillMaxHeight()
                .padding(horizontal = 6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(21.dp),
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = label,
                fontSize = 10.5.sp,
                lineHeight = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

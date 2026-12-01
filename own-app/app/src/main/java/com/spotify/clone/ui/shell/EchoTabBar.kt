package com.spotify.clone.ui.shell

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoChromeFontScale
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoInsets
import com.spotify.clone.core.designsystem.EchoMaterialEdge
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoSpacing
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.designsystem.emphasized
import com.spotify.clone.core.settings.NavBarStyle
import com.spotify.clone.core.settings.SettingsManager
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

/**
 * Chrome metrics shared by the tab bar, the mini-player gap and the screens' bottom padding.
 * Heights exclude the system bottom inset.
 */
object FloatingNavDefaults {
    private val FloatingHeight = EchoSpacing.s10
    private val FloatingMargin = EchoSpacing.s4
    private val MiniPlayerGap = EchoSpacing.s2

    /** Height of the tab chrome above the system inset. */
    fun chromeHeight(style: NavBarStyle): Dp = when (style) {
        NavBarStyle.HIDDEN -> EchoSpacing.s0
        NavBarStyle.LIQUID_PILL -> FloatingHeight + FloatingMargin
        NavBarStyle.MATERIAL_DOCK -> EchoInsets.tabBarHeight
    }

    /** Bottom padding (above the system inset) that seats the mini-player 8 dp over the tab chrome. */
    fun miniPlayerBottomPadding(style: NavBarStyle): Dp =
        if (style == NavBarStyle.HIDDEN) MiniPlayerGap else chromeHeight(style) + MiniPlayerGap

    @Composable
    fun contentBottomPadding(): Dp {
        val navBarStyle by SettingsManager.navBarStyle.collectAsState()
        val systemBottom = WindowInsets.systemBars.union(WindowInsets.displayCutout)
            .asPaddingValues().calculateBottomPadding()
        val imeBottom = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
        val chromeBottom = chromeHeight(navBarStyle) +
            EchoInsets.contentTailPadding +
            LocalMiniPlayerScrollClearance.current +
            systemBottom
        return maxOf(chromeBottom, imeBottom + EchoInsets.contentTailPadding)
    }
}

/**
 * Solid bottom tab bar chrome in both styles to avoid translucent blur/solid fallback switching.
 * `LIQUID_PILL` floats as a solid capsule with a sliding pill indicator; `MATERIAL_DOCK` docks
 * full width.
 */
@Composable
internal fun EchoTabBar(
    tabs: List<MainTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    navBarStyle: NavBarStyle,
    onOpenCreate: (() -> Unit)? = null,
    createSheetOpen: Boolean = false,
    pagerPosition: () -> Float = { selectedIndex.toFloat() },
    modifier: Modifier = Modifier,
) {
    if (navBarStyle == NavBarStyle.HIDDEN) return
    val c = Echo.colors
    val reduced = LocalReducedMotion.current
    // Exclude IME from chrome insets so the bottom navigation bar never sits on top of the keyboard.
    val insets = Modifier.windowInsetsPadding(
        WindowInsets.systemBars.union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
    )
    val createRotation by animateFloatAsState(
        targetValue = if (createSheetOpen && !reduced) 45f else 0f,
        animationSpec = EchoMotion.Snappy,
        label = "create_plus_rotation",
    )

    EchoChromeFontScale {
        if (navBarStyle == NavBarStyle.MATERIAL_DOCK) {
            Column(modifier.fillMaxWidth().solidNavChrome(RectangleShape, edge = EchoMaterialEdge.Top)) {
                Row(
                    Modifier.then(insets).fillMaxWidth().height(EchoInsets.tabBarHeight).selectableGroup(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TabItems(tabs, selectedIndex, onSelect)
                    if (onOpenCreate != null) CreateItem(onOpenCreate, createRotation, Modifier.weight(1f))
                }
            }
        } else {
            val animatedPosition by animateFloatAsState(
                targetValue = selectedIndex.toFloat(),
                animationSpec = if (reduced) snap() else EchoMotion.Snappy,
                label = "tab_pill_pos",
            )
            Row(
                modifier.then(insets).padding(horizontal = EchoSpacing.s4).padding(bottom = EchoSpacing.s4),
                horizontalArrangement = Arrangement.spacedBy(EchoSpacing.s3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(EchoSpacing.s10)
                        .solidNavChrome(CircleShape),
                ) {
                    // Sliding accent-tinted capsule behind the active tab
                    val count = tabs.size.coerceAtLeast(1)
                    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                    Box(
                        Modifier
                            .fillMaxSize()
                            .padding(EchoSpacing.s1),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(1f / count)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    val live = pagerPosition()
                                    val p = if (kotlin.math.abs(live - selectedIndex) > 0.005f && kotlin.math.abs(live - selectedIndex) < 1f) {
                                        live
                                    } else {
                                        animatedPosition
                                    }
                                    val clamped = p.coerceIn(0f, (count - 1).toFloat())
                                    translationX = (if (isRtl) -clamped else clamped) * size.width
                                }
                                .clip(CircleShape)
                                .background(c.accent.copy(alpha = if (c.isDark) 0.15f else 0.08f))
                                .border(Echo.spacing.hairline, c.accent.copy(alpha = if (c.isDark) 0.22f else 0.12f), CircleShape),
                        )
                    }
                    Row(
                        Modifier.fillMaxSize().selectableGroup(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) { TabItems(tabs, selectedIndex, onSelect) }
                }
                if (onOpenCreate != null) {
                    Box(
                        Modifier
                            .size(EchoSpacing.s10)
                            .solidNavChrome(CircleShape)
                            .echoPress(haptic = EchoHapticType.Selection, onClickLabel = "Create", onClick = onOpenCreate),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.Add,
                            contentDescription = "Create",
                            tint = if (createSheetOpen) c.accent else c.textPrimary,
                            modifier = Modifier
                                .size(EchoSpacing.iconDefault)
                                .graphicsLayer { rotationZ = createRotation },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.TabItems(
    tabs: List<MainTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    tabs.forEachIndexed { index, tab ->
        TabItem(
            title = tab.title,
            icon = tab.icon,
            selectedIcon = tab.selectedIcon,
            selected = index == selectedIndex,
            description = "${tab.title}, tab ${index + 1} of ${tabs.size}",
            role = Role.Tab,
            onClick = { onSelect(index) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CreateItem(onClick: () -> Unit, rotation: Float, modifier: Modifier) {
    TabItem(
        title = "Create",
        icon = Icons.Outlined.Add,
        selectedIcon = Icons.Outlined.Add,
        selected = false,
        description = "Create",
        role = Role.Button,
        onClick = onClick,
        iconRotation = rotation,
        modifier = modifier,
    )
}

@Composable
private fun TabItem(
    title: String,
    icon: ImageVector,
    selectedIcon: ImageVector,
    selected: Boolean,
    description: String,
    role: Role,
    onClick: () -> Unit,
    iconRotation: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val c = Echo.colors
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    val tint by animateColorAsState(if (selected) c.accent else c.textSecondary, EchoMotion.effectsFast(), label = "tab_tint")
    val iconScale = remember { Animatable(1f) }
    val liftPx = with(density) { (-1.5).dp.toPx() }
    val iconLift by animateFloatAsState(
        targetValue = if (selected && !reduced) liftPx else 0f,
        animationSpec = EchoMotion.Snappy,
        label = "tab_lift",
    )

    LaunchedEffect(selected, reduced) {
        if (selected && !reduced) {
            iconScale.snapTo(0.88f)
            iconScale.animateTo(1.12f, EchoMotion.Pop)
            iconScale.animateTo(1f, EchoMotion.Snappy)
        } else {
            iconScale.snapTo(1f)
        }
    }

    Column(
        modifier
            .fillMaxHeight()
            .echoPress(haptic = EchoHapticType.Selection, role = role, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                if (role == Role.Tab) this.selected = selected
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Crossfade(
            targetState = selected,
            animationSpec = tween(EchoMotion.DurationPress),
            label = "tab_icon",
            modifier = Modifier.graphicsLayer {
                scaleX = iconScale.value
                scaleY = iconScale.value
                translationY = iconLift
                rotationZ = iconRotation
            },
        ) { on ->
            Icon(if (on) selectedIcon else icon, contentDescription = null, tint = tint, modifier = Modifier.size(EchoSpacing.iconDefault))
        }
        Text(
            title,
            style = if (selected) Echo.type.caption2.emphasized() else Echo.type.caption2,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The collapsed tab bar: one solid round pill showing the current tab; tap expands the bar. */
@Composable
internal fun EchoTabPill(
    tab: MainTab,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .solidNavChrome(CircleShape)
            .echoPress(haptic = EchoHapticType.Selection, onClickLabel = "Show tab bar", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(tab.selectedIcon, contentDescription = tab.title, tint = Echo.colors.accent, modifier = Modifier.size(EchoSpacing.iconDefault))
    }
}

@Composable
private fun Modifier.solidNavChrome(
    shape: Shape,
    edge: EchoMaterialEdge = EchoMaterialEdge.Full,
): Modifier {
    val c = Echo.colors
    val edgeColor = if (c.isDark) Color.White.copy(alpha = 0.10f) else c.separator
    val hairlinePx = with(LocalDensity.current) { 0.5.dp.toPx() }
    return this
        .clip(shape)
        .background(c.surfaceRaised, shape)
        .then(if (edge == EchoMaterialEdge.Full) Modifier.border(0.5.dp, edgeColor, shape) else Modifier)
        .drawBehind {
            if (edge == EchoMaterialEdge.Top) {
                drawRect(edgeColor, topLeft = Offset.Zero, size = Size(size.width, hairlinePx))
            }
        }
}

package com.spotify.clone.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.settings.NavBarStyle
import com.spotify.clone.core.settings.SettingsManager
import com.spotify.clone.ui.common.AmbientAnimationsGate
import com.spotify.clone.ui.common.PredictiveBackScreen
import com.spotify.clone.ui.components.MiniPlayerBar

typealias BottomNavigationContent = @Composable (navBarStyle: NavBarStyle) -> Unit

val LocalMusicController = staticCompositionLocalOf<MusicController> {
    error("MusicController is only available inside PlayerHost")
}

val LocalMiniPlayerScrollClearance = compositionLocalOf { 0.dp }

val LocalBottomNavSlot = staticCompositionLocalOf<MutableState<BottomNavigationContent>> {
    error("LocalBottomNavSlot not provided")
}

// Critically-damped Apple-feel container morph springs (zero overshoot)
internal val PlayerSheetOpenSpec = spring<Float>(
    dampingRatio = 1.0f,
    stiffness = 380f,
    visibilityThreshold = 0.001f,
)
internal val PlayerSheetCloseSpec = spring<Float>(
    dampingRatio = 1.0f,
    stiffness = 420f,
    visibilityThreshold = 0.001f,
)
internal val PLAYER_SHEET_CORNER_RADIUS = 28.dp

internal data class PlayerMorphShape(
    val left: Float,
    val right: Float,
    val height: Float,
    val radius: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: androidx.compose.ui.unit.Density,
    ): Outline {
        val rect = Rect(left, 0f, right, height.coerceAtLeast(0f))
        val r = radius.coerceIn(0f, rect.minDimension / 2f)
        return if (r <= 0.5f) {
            Outline.Rectangle(rect)
        } else {
            Outline.Rounded(RoundRect(rect, CornerRadius(r, r)))
        }
    }
}

/**
 * App-wide PlayerHost:
 * Coordinates MiniPlayer, slot-hosted BottomNav, scroll-driven ChromeCollapse,
 * and critically-damped container-transform morph expansion of NowPlayingScreen out of MiniPlayer.
 */
@Composable
fun PlayerHost(
    musicController: MusicController,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    hasBottomNavigation: Boolean,
    hideMiniPlayer: Boolean = false,
    onOpenArtist: (String) -> Unit,
    onOpenJam: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val playbackState by musicController.playbackState.collectAsState()
    val navBarStyle by SettingsManager.navBarStyle.collectAsState()
    val collapsingNavBar by SettingsManager.collapsingNavBar.collectAsState()
    val isReducedMotion = LocalReducedMotion.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val hasTrack = playbackState.currentTrack != null
    LaunchedEffect(hasTrack) {
        if (!hasTrack && expanded) onExpandedChange(false)
    }
    LaunchedEffect(expanded) {
        if (expanded) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    val expandPlayer = remember(focusManager, keyboardController, onExpandedChange) {
        {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            onExpandedChange(true)
        }
    }

    val playerExpansion = remember { Animatable(if (expanded && hasTrack) 1f else 0f) }
    val expansionTarget = if (expanded && hasTrack) 1f else 0f
    var playerMounted by remember { mutableStateOf(expanded && hasTrack) }

    LaunchedEffect(expansionTarget, isReducedMotion) {
        if (expansionTarget == 1f) {
            if (!playerMounted) {
                playerMounted = true
                withFrameNanos { }
                withFrameNanos { }
            }
        }
        if (isReducedMotion) {
            playerExpansion.snapTo(expansionTarget)
        } else {
            playerExpansion.animateTo(
                targetValue = expansionTarget,
                animationSpec = if (expansionTarget == 1f) PlayerSheetOpenSpec else PlayerSheetCloseSpec,
            )
        }
        if (expansionTarget == 0f) playerMounted = false
    }

    val playerLayerShown by remember { derivedStateOf { playerExpansion.value > 0f } }
    val contentCovered by remember { derivedStateOf { playerExpansion.value >= 1f } }
    val showMiniPlayer by remember { derivedStateOf { playerExpansion.value < 0.45f } }
    val showBottomNav by remember { derivedStateOf { !hasTrack || playerExpansion.value < 0.625f } }
    val miniOnTop by remember { derivedStateOf { playerExpansion.value > 0f && playerExpansion.value < 0.5f } }

    var hostOrigin by remember { mutableStateOf(Offset.Zero) }
    var miniCardBounds by remember { mutableStateOf<Rect?>(null) }
    val morphCardColor = MaterialTheme.colorScheme.surfaceContainerHigh

    val bottomNavSlot = remember { mutableStateOf<BottomNavigationContent>({ _ -> }) }
    val effectiveHasNav = hasBottomNavigation && navBarStyle != NavBarStyle.HIDDEN
    val chromeCollapse = rememberChromeCollapseState(enabled = effectiveHasNav && collapsingNavBar)
    val chromeDocking by remember { derivedStateOf { chromeCollapse.progress() > 0f } }

    val miniClearance = if (hasTrack && !hideMiniPlayer) 96.dp else 0.dp

    CompositionLocalProvider(
        LocalMusicController provides musicController,
        LocalMiniPlayerScrollClearance provides miniClearance,
        LocalBottomNavSlot provides bottomNavSlot,
        LocalChromeCollapse provides chromeCollapse,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { hostOrigin = it.boundsInRoot().topLeft },
        ) {
            // 1. Main navigation & screen host
            Box(
                Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        if (contentCovered) return@drawWithContent
                        drawContent()
                        val p = playerExpansion.value.coerceIn(0f, 1f)
                        if (p > 0f) {
                            drawRect(Color.Black.copy(alpha = 0.45f * p))
                        }
                    },
            ) {
                AmbientAnimationsGate(visible = { !contentCovered }) {
                    content()
                }
            }

            // 2. MiniPlayer Bar (docks beside collapsed nav pill on scroll)
            if (hasTrack && !hideMiniPlayer && showMiniPlayer) {
                val miniBottomPadding = when {
                    !effectiveHasNav -> 14.dp
                    navBarStyle == NavBarStyle.LIQUID_PILL -> 88.dp
                    else -> 80.dp
                }
                MiniPlayerBar(
                    playbackState = playbackState,
                    onTogglePlayPause = { musicController.togglePlayPause() },
                    onClick = expandPlayer,
                    onSkipNext = { musicController.skipNext() },
                    onSkipPrevious = { musicController.skipPrevious() },
                    onClose = { musicController.stopAndClear() },
                    onToggleFavorite = {
                        playbackState.currentTrack?.let { musicController.toggleFavorite(it) }
                    },
                    positionStateFlow = musicController.positionState,
                    bottomPadding = miniBottomPadding,
                    onCardBounds = { rootBounds ->
                        if (playerExpansion.value == 0f) {
                            miniCardBounds = rootBounds.translate(-hostOrigin)
                        }
                    },
                    compactProgress = chromeCollapse.progress,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .zIndex(if (miniOnTop || chromeDocking) 1f else 0f)
                        .graphicsLayer {
                            val p = playerExpansion.value.coerceIn(0f, 1f)
                            alpha = (1f - p * 2.2f).coerceIn(0f, 1f)
                            translationY = -(miniCardBounds?.top ?: 0f) * p
                        }
                        .dockBesidePill(miniBottomPadding, chromeCollapse.progress),
                )
            }

            // 3. Container-transform morphing Fullscreen NowPlayingScreen
            if ((playerLayerShown || playerMounted) && hasTrack) {
                val sheetDensity = LocalDensity.current
                Box(
                    Modifier
                        .fillMaxSize()
                        .zIndex(2f)
                        .graphicsLayer {
                            val p = playerExpansion.value.coerceIn(0f, 1f)
                            val start = miniCardBounds
                                ?: Rect(0f, size.height, size.width, size.height)
                            val left = lerp(start.left, 0f, p)
                            val right = lerp(start.right, size.width, p)
                            val top = lerp(start.top, 0f, p)
                            val bottom = lerp(start.bottom, size.height, p)
                            val startRadius = minOf(
                                start.height / 2f,
                                PLAYER_SHEET_CORNER_RADIUS.toPx() + 8.dp.toPx(),
                            )
                            translationY = top
                            alpha = if (p == 0f) 0f else 1f
                            shape = PlayerMorphShape(left, right, bottom - top, lerp(startRadius, 0f, p))
                            clip = p < 1f
                        }
                        .drawBehind {
                            if (playerExpansion.value < 1f) drawRect(morphCardColor)
                        },
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val p = playerExpansion.value.coerceIn(0f, 1f)
                                val contentAlpha = ((p - 0.25f) / 0.75f).coerceIn(0f, 1f)
                                alpha = contentAlpha
                                val settlePx = with(sheetDensity) { 24.dp.toPx() }
                                translationY = lerp(settlePx, 0f, contentAlpha)
                            },
                    ) {
                        PredictiveBackScreen(
                            enabled = expanded && hasTrack,
                            onBack = { onExpandedChange(false) },
                        ) {
                            NowPlayingScreen(
                                musicController = musicController,
                                onCollapse = { onExpandedChange(false) },
                                onViewArtist = { artistName ->
                                    onExpandedChange(false)
                                    onOpenArtist(artistName)
                                },
                                onOpenJam = onOpenJam?.let { openJam ->
                                    {
                                        onExpandedChange(false)
                                        openJam()
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // 4. Slot-hosted Bottom Navigation (coordinates with Player expansion)
            if (showBottomNav) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .zIndex(1f)
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            layout(placeable.width, placeable.height) {
                                if (effectiveHasNav) placeable.place(0, 0)
                            }
                        }
                        .graphicsLayer {
                            val p = if (!hasTrack) 1f else (1f - playerExpansion.value * 1.6f).coerceIn(0f, 1f)
                            val e = if (!hasTrack) 0f else playerExpansion.value.coerceIn(0f, 1f)
                            alpha = p
                            translationY = e * 96.dp.toPx()
                        },
                ) {
                    bottomNavSlot.value(navBarStyle)
                }
            }
        }
    }
}

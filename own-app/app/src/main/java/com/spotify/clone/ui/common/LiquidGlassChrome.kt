@file:Suppress("DEPRECATION")

package com.spotify.clone.ui.common

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoMaterialKind
import com.spotify.clone.core.designsystem.LocalEchoReduceTransparency
import com.spotify.clone.core.designsystem.LocalLiquidGlassEnabled
import com.spotify.clone.core.designsystem.echoChromeShadow
import com.spotify.clone.core.designsystem.echoMaterial
import com.spotify.clone.core.designsystem.rememberEchoBlurCapable

/** Shared shapes. Legacy values kept for unmigrated screens; new code uses Echo.shapes. */
val ExpressivePillShape = RoundedCornerShape(50)
val ExpressiveHeroShape = RoundedCornerShape(32.dp)
val ListContainerShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
val TrackRowShape = RoundedCornerShape(18.dp)
val ArtworkShape = RoundedCornerShape(14.dp)
val BadgePillShape = CircleShape
val StatPillShape = RoundedCornerShape(20.dp)
val HeroInnerShape = RoundedCornerShape(24.dp)

/** Moved to `core.designsystem.EchoShapes.kt`; kept as an alias for old imports. */
typealias SquircleShape = com.spotify.clone.core.designsystem.SquircleShape

/**
 * Legacy glass presets. Glass is reserved for floating chrome; they now map onto [EchoMaterialKind].
 */
@Deprecated("Use EchoMaterialKind")
enum class LiquidGlassPreset {
    BottomNavigation,
    MiniPlayer,
    PlayerControls,
    FloatingControls,
    Header,
    Card,
    ModalSheet,
}

private fun LiquidGlassPreset.toKind(): EchoMaterialKind = when (this) {
    LiquidGlassPreset.BottomNavigation, LiquidGlassPreset.MiniPlayer -> EchoMaterialKind.Chrome
    LiquidGlassPreset.Header -> EchoMaterialKind.Bar
    LiquidGlassPreset.PlayerControls -> EchoMaterialKind.OnArt
    LiquidGlassPreset.FloatingControls -> EchoMaterialKind.Chrome
    LiquidGlassPreset.Card, LiquidGlassPreset.ModalSheet -> EchoMaterialKind.Thick
}

@Deprecated("Use rememberEchoBlurCapable()", ReplaceWith("rememberEchoBlurCapable()"))
@Composable
fun isDeviceGlassCapable(): Boolean = rememberEchoBlurCapable()

@Deprecated("Use LocalEchoReduceTransparency / rememberEchoBlurCapable()")
@Composable
fun isLiquidGlassSupported(): Boolean =
    LocalLiquidGlassEnabled.current && !LocalEchoReduceTransparency.current && rememberEchoBlurCapable()

/**
 * Chrome containers are now opaque (translucent-without-blur was the "text bleeds through"
 * defect). The blur itself comes from [Modifier.echoMaterial].
 */
@Deprecated("Use Modifier.echoMaterial; containers stay opaque")
@Composable
fun liquidGlassContainerColor(
    fallbackColor: Color,
    enabled: Boolean = LocalLiquidGlassEnabled.current,
    preset: LiquidGlassPreset = LiquidGlassPreset.FloatingControls,
): Color = fallbackColor

/**
 * Legacy chrome modifier: clip + material (blur when a backdrop exists, otherwise opaque
 * fallback) + hairline, with the light-theme-only mini-player shadow.
 */
@Deprecated("Use Modifier.echoMaterial", ReplaceWith("echoMaterial(kind, shape)"))
@Composable
fun Modifier.liquidGlassChrome(
    shape: Shape,
    enabled: Boolean = LocalLiquidGlassEnabled.current,
    preset: LiquidGlassPreset = LiquidGlassPreset.FloatingControls,
): Modifier {
    val withShadow = when (preset) {
        LiquidGlassPreset.BottomNavigation, LiquidGlassPreset.MiniPlayer -> this.echoChromeShadow(shape)
        else -> this
    }
    return withShadow.echoMaterial(preset.toKind(), shape)
}

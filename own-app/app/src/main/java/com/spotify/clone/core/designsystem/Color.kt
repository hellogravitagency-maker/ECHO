package com.spotify.clone.core.designsystem

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor

// ==========================================
// ECHO Apple Monochrome colour primitives.
// Raw literals live ONLY in this file (and EchoColors.kt). Screens read Echo.colors.*.
// ==========================================

/** Neutral surface + text primitives shared by EchoColors (light and dark). */
internal object EchoPalette {
    // Light (Pure Apple White theme)
    val LightBg = Color(0xFFFFFFFF)
    val LightBgGrouped = Color(0xFFF2F2F7)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceRaised = Color(0xFFFFFFFF)
    val LightFill = Color(0x14787880)
    val LightFillPressed = Color(0x0D000000)
    val LightSeparator = Color(0x263C3C43)
    val LightTextPrimary = Color(0xFF000000)
    val LightTextSecondary = Color(0xFF6E6E73)
    val LightTextTertiary = Color(0xFF8E8E93)
    val LightLowest = Color(0xFFFFFFFF)
    val LightLow = Color(0xFFF7F7FA)
    val LightContainer = Color(0xFFF2F2F7)
    val LightHigh = Color(0xFFE5E5EA)
    val LightHighest = Color(0xFFD1D1D6)
    val LightScrim = Color(0x66000000)
    val LightLove = Color(0xFFD70040)
    val LightDanger = Color(0xFFC62828)
    val LightSuccess = Color(0xFF1B8148)

    // Dark (True OLED Black theme)
    val DarkBg = Color(0xFF000000)
    val DarkBgGrouped = Color(0xFF000000)
    val DarkSurface = Color(0xFF1C1C1E)
    val DarkSurfaceRaised = Color(0xFF2C2C2E)
    val DarkFill = Color(0x2E787880)
    val DarkFillPressed = Color(0x14FFFFFF)
    val DarkSeparator = Color(0x24FFFFFF)
    val DarkTextPrimary = Color(0xFFFFFFFF)
    val DarkTextSecondary = Color(0xFFA1A1A6)
    val DarkTextTertiary = Color(0xFF8E8E93)
    val DarkLowest = Color(0xFF000000)
    val DarkLow = Color(0xFF0C0C0E)
    val DarkContainer = Color(0xFF1C1C1E)
    val DarkHigh = Color(0xFF2C2C2E)
    val DarkHighest = Color(0xFF3A3A3C)
    val DarkScrim = Color(0xA6000000)
    val DarkLove = Color(0xFFFF5A7A)
    val DarkDanger = Color(0xFFFF6B6B)
    val DarkSuccess = Color(0xFF34C759)
}

/**
 * Category / mood tints: neutral Apple monochrome shades for legacy category constructors.
 * Tiles are flat (no gradient).
 */
object EchoTints {
    val Indigo = Color(0xFF1C1C1E)
    val Rose = Color(0xFF2C2C2E)
    val Coral = Color(0xFF3A3A3C)
    val Amber = Color(0xFF48484A)
    val Moss = Color(0xFF2C2C2E)
    val Teal = Color(0xFF1C1C1E)
    val Azure = Color(0xFF3A3A3C)
    val Violet = Color(0xFF2C2C2E)
    val Plum = Color(0xFF1C1C1E)
    val Slate = Color(0xFF48484A)

    val all: List<Color> = listOf(Indigo, Rose, Coral, Amber, Moss, Teal, Azure, Violet, Plum, Slate)

    /** Stable pick by key so a given mood or genre always gets the same tint. */
    fun forKey(key: String): Color = all[(key.hashCode() and Int.MAX_VALUE) % all.size]
}

// Legacy brand token aliases (strictly monochrome; no colorful gradients).
val EchoPrismRose = Color(0xFF2C2C2E)
val EchoPrismLavender = Color(0xFF48484A)
val EchoPrismSky = Color(0xFF8E8E93)
val EchoPrismAqua = Color(0xFFD1D1D6)
val EchoPrismPrimary = Color(0xFF000000)
val EchoPrismPrimaryPressed = Color(0xFF1C1C1E)

val EchoPrismGradientColors = listOf(
    Color(0xFF000000),
    Color(0xFF000000),
)

fun echoPrismBrush(): Brush = SolidColor(EchoPalette.LightTextPrimary)

// ---- Legacy aliases (kept so unmigrated screens compile; values now follow the Calm tokens) ----
val EchoAccentCoral = EchoPalette.LightLove
val EchoAccentOrange = Color(0xFFFF6B35)
val EchoAccentBlue = EchoTints.Azure
val EchoAccentMint = Color(0xFF10B981)
val EchoAccentIndigo = EchoTints.Indigo

val EchoLightBackground = EchoPalette.LightBg
val EchoLightGroupedBg = EchoPalette.LightBgGrouped
val EchoLightSurface = EchoPalette.LightSurface
val EchoLightCard = EchoPalette.LightContainer
val EchoLightElevated = EchoPalette.LightHigh
val EchoLightBorder = Color(0xFFD8D8DC)

val EchoTextPrimaryLight = EchoPalette.LightTextPrimary
val EchoTextSecondaryLight = EchoPalette.LightTextSecondary
val EchoTextMutedLight = EchoPalette.LightTextTertiary

val EchoDarkBackground = EchoPalette.DarkBg
val EchoDarkSurface = EchoPalette.DarkSurface
val EchoDarkElevated = EchoPalette.DarkHigh
val EchoDarkBorder = Color(0xFF38383A)

val EchoTextPrimaryDark = EchoPalette.DarkTextPrimary
val EchoTextSecondaryDark = EchoPalette.DarkTextSecondary
val EchoTextMutedDark = EchoPalette.DarkTextTertiary

val EchoOrange = EchoAccentOrange
val EchoLavender = EchoPrismLavender
val EchoCoral = EchoPrismRose

val CategoryPop = EchoTints.Violet
val CategoryHipHop = EchoTints.Rose
val CategoryRock = EchoTints.Coral
val CategoryIndie = EchoTints.Teal
val CategoryDance = EchoTints.Azure
val CategoryMood = EchoTints.Plum
val CategoryPodcasts = EchoTints.Slate
val CategoryDiscover = EchoTints.Moss

/**
 * Legacy surface container ladder + accent container tokens (per-theme). Kept for
 * [AppThemeOption.tokens]; new code reads [EchoColors].
 */
data class ExpressiveSurfaceTokens(
    val primaryContainerLight: Color,
    val onPrimaryContainerLight: Color,
    val secondaryLight: Color,
    val secondaryContainerLight: Color,
    val onSecondaryContainerLight: Color,
    val tertiaryLight: Color,
    val tertiaryContainerLight: Color,
    val onTertiaryContainerLight: Color,
    val surfaceLowestLight: Color,
    val surfaceLowLight: Color,
    val surfaceContainerLight: Color,
    val surfaceHighLight: Color,
    val surfaceHighestLight: Color,
    val outlineVariantLight: Color,

    val primaryContainerDark: Color,
    val onPrimaryContainerDark: Color,
    val secondaryDark: Color,
    val secondaryContainerDark: Color,
    val onSecondaryContainerDark: Color,
    val tertiaryDark: Color,
    val tertiaryContainerDark: Color,
    val onTertiaryContainerDark: Color,
    val surfaceLowestDark: Color,
    val surfaceLowDark: Color,
    val surfaceContainerDark: Color,
    val surfaceHighDark: Color,
    val surfaceHighestDark: Color,
    val outlineVariantDark: Color
)

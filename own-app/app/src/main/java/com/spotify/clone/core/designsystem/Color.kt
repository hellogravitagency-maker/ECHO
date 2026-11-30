package com.spotify.clone.core.designsystem

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// ==========================================
// ECHO "Calm" colour primitives.
// Raw literals live ONLY in this file (and EchoColors.kt). Screens read Echo.colors.*.
// ==========================================

/** Neutral surface + text primitives shared by EchoColors (light and dark). */
internal object EchoPalette {
    // Light
    val LightBg = Color(0xFFFFFFFF)
    val LightBgGrouped = Color(0xFFF2F2F7)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceRaised = Color(0xFFFFFFFF)
    val LightFill = Color(0x1F787880)
    val LightFillPressed = Color(0x0F000000)
    val LightSeparator = Color(0x333C3C43)
    val LightTextPrimary = Color(0xFF1D1D1F)
    val LightTextSecondary = Color(0xFF6E6E73)
    val LightTextTertiary = Color(0xFF8E8E93)
    val LightLowest = Color(0xFFFFFFFF)
    val LightLow = Color(0xFFF7F7FA)
    val LightContainer = Color(0xFFF2F2F7)
    val LightHigh = Color(0xFFEBEBF0)
    val LightHighest = Color(0xFFE5E5EA)
    val LightScrim = Color(0x66000000)
    val LightLove = Color(0xFFD70040)
    val LightDanger = Color(0xFFC62828)
    val LightSuccess = Color(0xFF1B8148)

    // Dark (true black canvas)
    val DarkBg = Color(0xFF000000)
    val DarkBgGrouped = Color(0xFF000000)
    val DarkSurface = Color(0xFF1C1C1E)
    val DarkSurfaceRaised = Color(0xFF2C2C2E)
    val DarkFill = Color(0x3D787880)
    val DarkFillPressed = Color(0x14FFFFFF)
    val DarkSeparator = Color(0x1FFFFFFF)
    val DarkTextPrimary = Color(0xFFF5F5F7)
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
 * Category / mood tints: the single source for Search browse tiles, Moods and Genres.
 * All are >= 4.5:1 against white text. Tiles are flat (no gradient).
 */
object EchoTints {
    val Indigo = Color(0xFF5B45E6)
    val Rose = Color(0xFFC23A5E)
    val Coral = Color(0xFFC24A2A)
    val Amber = Color(0xFFA86400)
    val Moss = Color(0xFF3F7D4E)
    val Teal = Color(0xFF0B7A87)
    val Azure = Color(0xFF2B67D1)
    val Violet = Color(0xFF8A43BF)
    val Plum = Color(0xFF9B3A8C)
    val Slate = Color(0xFF566275)

    val all: List<Color> = listOf(Indigo, Rose, Coral, Amber, Moss, Teal, Azure, Violet, Plum, Slate)

    /** Stable pick by key so a given mood or genre always gets the same tint. */
    fun forKey(key: String): Color = all[(key.hashCode() and Int.MAX_VALUE) % all.size]
}

// Prism gradient survives only in brand moments (avatar, splash, Sound Capsule hero).
val EchoPrismRose = Color(0xFFFF6B9D)
val EchoPrismLavender = Color(0xFFA78BFA)
val EchoPrismSky = Color(0xFF60A5FA)
val EchoPrismAqua = Color(0xFF2DD4BF)
val EchoPrismPrimary = Color(0xFF5B45E6)
val EchoPrismPrimaryPressed = Color(0xFF4A37C4)

val EchoPrismGradientColors = listOf(
    EchoPrismRose,
    EchoPrismLavender,
    EchoPrismSky,
    EchoPrismAqua
)

fun echoPrismBrush(): Brush = Brush.linearGradient(EchoPrismGradientColors)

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

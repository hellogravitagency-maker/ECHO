package com.spotify.clone.core.designsystem

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// ==========================================
// ECHO — Material 3 Expressive Color System
// Vibrant emotional chromatic ramps + full tonal surface containers
// ==========================================

val EchoPrismRose = Color(0xFFFF6B9D)
val EchoPrismLavender = Color(0xFFA78BFA)
val EchoPrismSky = Color(0xFF60A5FA)
val EchoPrismAqua = Color(0xFF2DD4BF)
val EchoPrismPrimary = Color(0xFF6750A4)
val EchoPrismPrimaryPressed = Color(0xFF4F378B)

val EchoPrismGradientColors = listOf(
    EchoPrismRose,
    EchoPrismLavender,
    EchoPrismSky,
    EchoPrismAqua
)

fun echoPrismBrush(): Brush = Brush.linearGradient(EchoPrismGradientColors)

val EchoAccentCoral = Color(0xFFE11D48)      // Semantic love / error highlight
val EchoAccentOrange = Color(0xFFFF6B35)
val EchoAccentBlue = Color(0xFF2563EB)
val EchoAccentMint = Color(0xFF10B981)
val EchoAccentIndigo = Color(0xFF6750A4)

// Light Mode Apple-Crisp Surface Hierarchy (Pure white canvas + subtle cool/warm grouped layers)
val EchoLightBackground = Color(0xFFFFFFFF)
val EchoLightGroupedBg = Color(0xFFF5F5F7)
val EchoLightSurface = Color(0xFFFFFFFF)
val EchoLightCard = Color(0xFFF2F2F7)
val EchoLightElevated = Color(0xFFEAEAF0)
val EchoLightBorder = Color(0xFFDCDCE2)

val EchoTextPrimaryLight = Color(0xFF141418)
val EchoTextSecondaryLight = Color(0xFF565560)
val EchoTextMutedLight = Color(0xFF83828E)

// Dark Mode Apple-Crisp Surface Hierarchy (True Obsidian & Carbon Layers)
val EchoDarkBackground = Color(0xFF000000)
val EchoDarkSurface = Color(0xFF111114)
val EchoDarkElevated = Color(0xFF1C1C1E)
val EchoDarkBorder = Color(0xFF2C2C30)

val EchoTextPrimaryDark = Color(0xFFF8F8FC)
val EchoTextSecondaryDark = Color(0xFFC0C0CA)
val EchoTextMutedDark = Color(0xFF8E8E98)

// Compatibility aliases for retained subcomponents
val EchoOrange = EchoAccentOrange
val EchoLavender = EchoPrismLavender
val EchoCoral = EchoPrismRose

// Expressive Category Discovery Tones (Rich Duotone Tonal Ramp)
val CategoryPop = Color(0xFF7E57C2)
val CategoryHipHop = Color(0xFFE0406A)
val CategoryRock = Color(0xFFD84315)
val CategoryIndie = Color(0xFF00897B)
val CategoryDance = Color(0xFF5C6BC0)
val CategoryMood = Color(0xFF8E24AA)
val CategoryPodcasts = Color(0xFF1E88E5)
val CategoryDiscover = Color(0xFF00ACC1)

/**
 * Full Material 3 Expressive surface container ladder and chromatic accent container tokens.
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

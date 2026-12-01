package com.spotify.clone.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/**
 * Single accessor for every ECHO design token.
 *
 * ```
 * Text("Hi", color = Echo.colors.textPrimary, style = Echo.type.body)
 * ```
 */
object Echo {
    val colors: EchoColors
        @Composable @ReadOnlyComposable get() = LocalEchoColors.current
    val type: EchoType
        @Composable @ReadOnlyComposable get() = LocalEchoType.current
    val spacing = EchoSpacing
    val radius = EchoRadius
    val shapes = EchoShapes
    val motion = EchoMotion
    val insets = EchoInsets
}

/** ECHO colour tokens (spec 3.1). Light and dark are equal citizens. */
@Immutable
data class EchoColors(
    val isDark: Boolean,
    /** Plain screens. True black in dark. */
    val bg: Color,
    /** Settings and inset-grouped screens. */
    val bgGrouped: Color,
    /** Grouped cell, sheet container, dialog. */
    val surface: Color,
    /** Mini-player fallback, popover, menu, sheet-on-sheet. */
    val surfaceRaised: Color,
    /** Search field, chip, segmented container, skeleton block. */
    val fill: Color,
    /** Pressed row / cell highlight. */
    val fillPressed: Color,
    /** Hairline (0.5 dp). */
    val separator: Color,
    /** [separator] composited over [bg]; for APIs that need an opaque colour. */
    val separatorOpaque: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    /** Placeholders, chevrons, disabled only. Never essential text. */
    val textTertiary: Color,
    /** Interactive, "now playing", selected. */
    val accent: Color,
    val onAccent: Color,
    /** Tinted button, selected chip, AI-DJ card. */
    val accentFill: Color,
    /** Favourite heart only. */
    val love: Color,
    val danger: Color,
    val success: Color,
    val scrim: Color,
    // Surface ladder (M3 container roles)
    val surfaceLowest: Color,
    val surfaceLow: Color,
    val surfaceContainer: Color,
    val surfaceHigh: Color,
    val surfaceHighest: Color,
) {
    /** Scrim for text over artwork: uniform translucent black, no gradient. */
    val onArtScrim: Brush
        get() = SolidColor(Color.Black.copy(alpha = 0.36f))

    /** Text/icon colours that are always legible on artwork or video. */
    val onArt: Color get() = Color.White
    val onArtSecondary: Color get() = Color.White.copy(alpha = 0.72f)
}

val LocalEchoColors = compositionLocalOf { echoColorsFor(false, EchoAccent.Default.spec) }

// --------------------------------------------------------------------------------------------
// Accent
// --------------------------------------------------------------------------------------------

@Immutable
data class EchoAccentSpec(
    val light: Color,
    val dark: Color,
    val onLight: Color,
    val onDark: Color,
)

/**
 * Monochrome & neutral Apple-grade presets for light (white) and dark (black) themes.
 * Ids are persisted (see [ThemeManager.accentId]).
 */
enum class EchoAccent(
    val id: String,
    val label: String,
    val spec: EchoAccentSpec,
) {
    Graphite("graphite", "Monochrome", EchoAccentSpec(Color(0xFF000000), Color(0xFFFFFFFF), Color(0xFFFFFFFF), Color(0xFF000000))),
    Indigo("indigo", "Obsidian", EchoAccentSpec(Color(0xFF1C1C1E), Color(0xFFF5F5F7), Color(0xFFFFFFFF), Color(0xFF000000))),
    Rose("rose", "Charcoal", EchoAccentSpec(Color(0xFF2C2C2E), Color(0xFFE5E5EA), Color(0xFFFFFFFF), Color(0xFF000000))),
    Teal("teal", "Slate", EchoAccentSpec(Color(0xFF3A3A3C), Color(0xFFD1D1D6), Color(0xFFFFFFFF), Color(0xFF000000))),
    Amber("amber", "Titanium", EchoAccentSpec(Color(0xFF48484A), Color(0xFFC7C7CC), Color(0xFFFFFFFF), Color(0xFF000000)));

    companion object {
        val Default = Graphite
        fun fromId(id: String?): EchoAccent? = entries.firstOrNull { it.id == id }
    }
}

private fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    val hi = maxOf(la, lb)
    val lo = minOf(la, lb)
    return (hi + 0.05f) / (lo + 0.05f)
}

/** Readable foreground for a filled accent (white or near-black). */
fun echoContrastOn(background: Color): Color =
    if (background.luminance() > 0.52f) Color(0xFF1A1822) else Color(0xFFFFFFFF)

/**
 * User-picked accent. Light theme uses the colour (darkened until it reaches 4.5:1 on white),
 * dark theme lightens it by +18% HSL lightness.
 */
fun echoCustomAccentSpec(color: Color): EchoAccentSpec {
    val hsl = colorToHsl(color)
    var l = hsl[2]
    var light = color
    var guard = 0
    while (contrastRatio(light, Color.White) < 4.5f && l > 0.1f && guard++ < 40) {
        l -= 0.02f
        light = hslToColor(hsl[0], hsl[1], l)
    }
    var dl = (hsl[2] + 0.18f).coerceAtMost(0.92f)
    var dark = hslToColor(hsl[0], hsl[1], dl)
    var darkGuard = 0
    while (contrastRatio(dark, EchoPalette.DarkBg) < 4.5f && dl < 0.94f && darkGuard++ < 40) {
        dl = (dl + 0.02f).coerceAtMost(0.94f)
        dark = hslToColor(hsl[0], hsl[1], dl)
    }
    return EchoAccentSpec(light, dark, echoContrastOn(light), echoContrastOn(dark))
}

// --------------------------------------------------------------------------------------------
// Factories
// --------------------------------------------------------------------------------------------

fun echoColorsFor(isDark: Boolean, accent: EchoAccentSpec): EchoColors {
    val P = EchoPalette
    return if (isDark) {
        val a = accent.dark
        EchoColors(
            isDark = true,
            bg = P.DarkBg,
            bgGrouped = P.DarkBgGrouped,
            surface = P.DarkSurface,
            surfaceRaised = P.DarkSurfaceRaised,
            fill = P.DarkFill,
            fillPressed = P.DarkFillPressed,
            separator = P.DarkSeparator,
            separatorOpaque = P.DarkSeparator.compositeOver(P.DarkBg),
            textPrimary = P.DarkTextPrimary,
            textSecondary = P.DarkTextSecondary,
            textTertiary = P.DarkTextTertiary,
            accent = a,
            onAccent = accent.onDark,
            accentFill = lerp(P.DarkBg, a, 0.16f),
            love = P.DarkLove,
            danger = P.DarkDanger,
            success = P.DarkSuccess,
            scrim = P.DarkScrim,
            surfaceLowest = P.DarkLowest,
            surfaceLow = P.DarkLow,
            surfaceContainer = P.DarkContainer,
            surfaceHigh = P.DarkHigh,
            surfaceHighest = P.DarkHighest,
        )
    } else {
        val a = accent.light
        EchoColors(
            isDark = false,
            bg = P.LightBg,
            bgGrouped = P.LightBgGrouped,
            surface = P.LightSurface,
            surfaceRaised = P.LightSurfaceRaised,
            fill = P.LightFill,
            fillPressed = P.LightFillPressed,
            separator = P.LightSeparator,
            separatorOpaque = P.LightSeparator.compositeOver(P.LightBg),
            textPrimary = P.LightTextPrimary,
            textSecondary = P.LightTextSecondary,
            textTertiary = P.LightTextTertiary,
            accent = a,
            onAccent = accent.onLight,
            accentFill = lerp(P.LightBg, a, 0.07f),
            love = P.LightLove,
            danger = P.LightDanger,
            success = P.LightSuccess,
            scrim = P.LightScrim,
            surfaceLowest = P.LightLowest,
            surfaceLow = P.LightLow,
            surfaceContainer = P.LightContainer,
            surfaceHigh = P.LightHigh,
            surfaceHighest = P.LightHighest,
        )
    }
}

/**
 * Always-dark palette for Now Playing. Surfaces are derived from the artwork colour mixed toward
 * black until luminance <= 0.12, so white text always passes. [artTint] null = neutral dark.
 * Other packages call this with the dominant artwork colour; no theme setting affects it.
 */
fun echoImmersiveColors(artTint: Color?, accent: EchoAccentSpec = EchoAccent.Default.spec): EchoColors {
    val base = echoColorsFor(true, accent)
    val bg = echoImmersiveBackground(artTint)
    val lift = Color.White
    val tintedAccent = artTint?.let {
        val hsl = colorToHsl(it)
        hslToColor(hsl[0], hsl[1].coerceAtLeast(0.35f), 0.78f)
    } ?: base.accent
    return base.copy(
        bg = bg,
        bgGrouped = bg,
        surface = lerp(bg, lift, 0.08f),
        surfaceRaised = lerp(bg, lift, 0.14f),
        fill = lift.copy(alpha = 0.16f),
        fillPressed = lift.copy(alpha = 0.10f),
        separator = lift.copy(alpha = 0.16f),
        separatorOpaque = lerp(bg, lift, 0.16f),
        textPrimary = Color.White,
        textSecondary = Color.White.copy(alpha = 0.72f),
        textTertiary = Color.White.copy(alpha = 0.50f),
        accent = tintedAccent,
        onAccent = echoContrastOn(tintedAccent),
        accentFill = lift.copy(alpha = 0.18f),
        surfaceLowest = bg,
        surfaceLow = lerp(bg, lift, 0.04f),
        surfaceContainer = lerp(bg, lift, 0.08f),
        surfaceHigh = lerp(bg, lift, 0.12f),
        surfaceHighest = lerp(bg, lift, 0.16f),
    )
}

/** Artwork colour mixed toward black until its luminance is <= 0.12. */
fun echoImmersiveBackground(artTint: Color?): Color {
    val neutral = Color(0xFF121214)
    val src = artTint?.copy(alpha = 1f) ?: return neutral
    var t = 0f
    var c = src
    while (c.luminance() > 0.12f && t < 0.95f) {
        t += 0.05f
        c = lerp(src, Color.Black, t)
    }
    return c
}

/** Solid dark backdrop for legacy immersive callers (no gradient). */
fun echoImmersiveBackdropBrush(artTint: Color?): Brush {
    return SolidColor(echoImmersiveBackground(artTint))
}

// --------------------------------------------------------------------------------------------
// Material 3 mapping (stock widgets follow the same tokens)
// --------------------------------------------------------------------------------------------

fun EchoColors.toMaterialColorScheme(): ColorScheme {
    return if (isDark) {
        darkColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = accentFill,
            onPrimaryContainer = accent,
            secondary = textSecondary,
            onSecondary = bg,
            secondaryContainer = surfaceHigh,
            onSecondaryContainer = textPrimary,
            tertiary = accent,
            onTertiary = onAccent,
            tertiaryContainer = accentFill,
            onTertiaryContainer = accent,
            background = bg,
            onBackground = textPrimary,
            surface = bg,
            onSurface = textPrimary,
            surfaceVariant = surfaceHigh,
            onSurfaceVariant = textSecondary,
            surfaceTint = bg,
            inverseSurface = textPrimary,
            inverseOnSurface = bg,
            inversePrimary = accent,
            error = danger,
            onError = Color.White,
            errorContainer = danger.copy(alpha = 0.22f).compositeOver(bg),
            onErrorContainer = danger,
            outline = separatorOpaque,
            outlineVariant = separatorOpaque,
            scrim = scrim,
            surfaceContainerLowest = surfaceLowest,
            surfaceContainerLow = surfaceLow,
            surfaceContainer = surfaceContainer,
            surfaceContainerHigh = surfaceHigh,
            surfaceContainerHighest = surfaceHighest,
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = accentFill,
            onPrimaryContainer = accent,
            secondary = textSecondary,
            onSecondary = bg,
            secondaryContainer = surfaceHigh,
            onSecondaryContainer = textPrimary,
            tertiary = accent,
            onTertiary = onAccent,
            tertiaryContainer = accentFill,
            onTertiaryContainer = accent,
            background = bg,
            onBackground = textPrimary,
            surface = bg,
            onSurface = textPrimary,
            surfaceVariant = surfaceHigh,
            onSurfaceVariant = textSecondary,
            surfaceTint = bg,
            inverseSurface = textPrimary,
            inverseOnSurface = bg,
            inversePrimary = accent,
            error = danger,
            onError = Color.White,
            errorContainer = danger.copy(alpha = 0.14f).compositeOver(bg),
            onErrorContainer = danger,
            outline = separatorOpaque,
            outlineVariant = separatorOpaque,
            scrim = scrim,
            surfaceContainerLowest = surfaceLowest,
            surfaceContainerLow = surfaceLow,
            surfaceContainer = surfaceContainer,
            surfaceContainerHigh = surfaceHigh,
            surfaceContainerHighest = surfaceHighest,
        )
    }
}

// --------------------------------------------------------------------------------------------
// Smooth light/dark/accent transitions (no abrupt brightness jumps)
// --------------------------------------------------------------------------------------------

private fun lerpColors(a: EchoColors, b: EchoColors, t: Float): EchoColors = EchoColors(
    isDark = if (t < 0.5f) a.isDark else b.isDark,
    bg = lerp(a.bg, b.bg, t),
    bgGrouped = lerp(a.bgGrouped, b.bgGrouped, t),
    surface = lerp(a.surface, b.surface, t),
    surfaceRaised = lerp(a.surfaceRaised, b.surfaceRaised, t),
    fill = lerp(a.fill, b.fill, t),
    fillPressed = lerp(a.fillPressed, b.fillPressed, t),
    separator = lerp(a.separator, b.separator, t),
    separatorOpaque = lerp(a.separatorOpaque, b.separatorOpaque, t),
    textPrimary = lerp(a.textPrimary, b.textPrimary, t),
    textSecondary = lerp(a.textSecondary, b.textSecondary, t),
    textTertiary = lerp(a.textTertiary, b.textTertiary, t),
    accent = lerp(a.accent, b.accent, t),
    onAccent = lerp(a.onAccent, b.onAccent, t),
    accentFill = lerp(a.accentFill, b.accentFill, t),
    love = lerp(a.love, b.love, t),
    danger = lerp(a.danger, b.danger, t),
    success = lerp(a.success, b.success, t),
    scrim = lerp(a.scrim, b.scrim, t),
    surfaceLowest = lerp(a.surfaceLowest, b.surfaceLowest, t),
    surfaceLow = lerp(a.surfaceLow, b.surfaceLow, t),
    surfaceContainer = lerp(a.surfaceContainer, b.surfaceContainer, t),
    surfaceHigh = lerp(a.surfaceHigh, b.surfaceHigh, t),
    surfaceHighest = lerp(a.surfaceHighest, b.surfaceHighest, t),
)

/** Cross-fades between palettes with one progress value (instant when [reducedMotion]). */
@Composable
fun rememberAnimatedEchoColors(target: EchoColors, reducedMotion: Boolean): EchoColors {
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(target, reducedMotion) {
        if (target == to) return@LaunchedEffect
        val shown = if (progress.value >= 1f) to else lerpColors(from, to, progress.value)
        from = shown
        to = target
        if (reducedMotion) {
            progress.snapTo(1f)
        } else {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(240))
        }
    }
    val p = progress.value
    return if (p >= 1f) to else lerpColors(from, to, p)
}

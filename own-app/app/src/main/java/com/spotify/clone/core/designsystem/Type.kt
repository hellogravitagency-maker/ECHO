@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package com.spotify.clone.core.designsystem

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.spotify.clone.R

/**
 * Inter Variable (SIL OFL 1.1, see assets/licenses/Inter-OFL.txt), res/font/inter_variable.ttf.
 * Axes: wght 100-900, opsz 14-32. Indic scripts fall back to the system font automatically
 * because Inter has no glyphs for them.
 */
private val interFamilyCache = HashMap<String, FontFamily>()

private fun interFont(slot: FontWeight, wght: Int, opticalSize: Float): Font = Font(
    R.font.inter_variable,
    weight = slot,
    variationSettings = FontVariation.Settings(
        FontVariation.weight(wght.coerceIn(100, 900)),
        FontVariation.Setting("opsz", opticalSize.coerceIn(14f, 32f)),
    ),
)

/** Family mapping the usual weight slots to wght values at one optical size. */
private fun interFamily(opticalSize: Float): FontFamily {
    val key = "std:${opticalSize.toInt()}"
    return synchronized(interFamilyCache) {
        interFamilyCache.getOrPut(key) {
            FontFamily(
                interFont(FontWeight.Normal, 400, opticalSize),
                interFont(FontWeight.Medium, 500, opticalSize),
                interFont(FontWeight.SemiBold, 600, opticalSize),
                interFont(FontWeight.Bold, 700, opticalSize),
            )
        }
    }
}

const val BOLD_FONT_BOOST = 120f
const val REGULAR_FONT_TRIM = -60f

/** Lyrics families: full weight ladder at a fixed optical size. [boost] shifts wght upward. */
private fun lyricsFamily(base: Int, opticalSize: Float, boost: Int): FontFamily {
    val key = "lyr:$base:${opticalSize.toInt()}:$boost"
    return synchronized(interFamilyCache) {
        interFamilyCache.getOrPut(key) {
            fun f(slot: FontWeight, wght: Int) = interFont(slot, wght + boost, opticalSize)
            FontFamily(
                f(FontWeight.Normal, base - 200),
                f(FontWeight.SemiBold, base - 80),
                f(FontWeight.Bold, base),
                f(FontWeight.ExtraBold, base + 80),
                f(FontWeight.Black, base + 130),
            )
        }
    }
}

fun lyricsLeadFontFamily(bold: Boolean): FontFamily = lyricsFamily(700, 32f, if (bold) 60 else 0)
fun lyricsBackingFontFamily(bold: Boolean): FontFamily = lyricsFamily(600, 24f, if (bold) 60 else 0)
fun lyricsSubLineFontFamily(bold: Boolean): FontFamily = lyricsFamily(560, 16f, if (bold) 60 else 0)

// --------------------------------------------------------------------------------------------
// Roles (spec 3.2)
// --------------------------------------------------------------------------------------------

@Immutable
data class EchoType(
    /** Stats hero numerals only (tabular). */
    val display: TextStyle,
    /** Screen titles (collapse on scroll). */
    val largeTitle: TextStyle,
    /** Detail-page title, onboarding title. */
    val title1: TextStyle,
    /** Shelf header, sheet hero. */
    val title2: TextStyle,
    /** Feature-card title, NP artist. */
    val title3: TextStyle,
    /** Buttons, nav bar title, row emphasis. */
    val headline: TextStyle,
    /** Row title (use 500), long text. */
    val body: TextStyle,
    /** Secondary paragraphs. */
    val callout: TextStyle,
    /** Row subtitle, card title (500). */
    val subhead: TextStyle,
    /** Captions, footers, metadata. */
    val footnote: TextStyle,
    /** Badges, eyebrow (caps +0.5 tracking). */
    val caption1: TextStyle,
    /** Tab labels. */
    val caption2: TextStyle,
    /** NP track title (marquee). */
    val nowPlayingTitle: TextStyle,
    /** Active and inactive lyric lines. */
    val lyric: TextStyle,
    /** Backing vocals. */
    val lyricBacking: TextStyle,
    /** Translation / romanisation. */
    val lyricSub: TextStyle,
)

/** wght +100 up to 700. */
fun TextStyle.emphasized(): TextStyle {
    val w = (fontWeight?.weight ?: 400)
    return copy(fontWeight = FontWeight((w + 100).coerceAtMost(700)))
}

fun TextStyle.tabularFigures(): TextStyle = copy(fontFeatureSettings = "tnum")
fun TextStyle.tabular(): TextStyle = tabularFigures()

/** Eyebrow / grouped-list header: caption1 with +0.5 tracking (use with uppercase text). */
fun TextStyle.eyebrow(): TextStyle = copy(letterSpacing = 0.5.sp)

private fun boldStep(w: Int, bold: Boolean): Int = if (!bold) w else when (w) {
    400 -> 500
    500 -> 600
    600 -> 700
    else -> w
}

private fun style(
    useInter: Boolean,
    bold: Boolean,
    size: Float,
    weight: Int,
    tracking: Float,
    lineHeight: Float,
    opsz: Float = size,
): TextStyle {
    val w = boldStep(weight, bold)
    return TextStyle(
        fontFamily = if (useInter) interFamily(opsz.coerceIn(14f, 32f)) else FontFamily.Default,
        fontWeight = FontWeight(w),
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
        letterSpacing = tracking.sp,
        color = Color.Unspecified,
    )
}

fun buildEchoType(useInter: Boolean = true, bold: Boolean = false): EchoType {
    fun s(size: Float, w: Int, tr: Float, lh: Float, opsz: Float = size) =
        style(useInter, bold, size, w, tr, lh, opsz)
    return EchoType(
        display = s(48f, 700, -1.00f, 52f),
        largeTitle = s(34f, 700, -0.74f, 41f),
        title1 = s(28f, 700, -0.59f, 34f),
        title2 = s(22f, 600, -0.40f, 28f),
        title3 = s(20f, 600, -0.33f, 25f),
        headline = s(17f, 600, -0.22f, 22f),
        body = s(17f, 400, -0.22f, 22f),
        callout = s(16f, 400, -0.18f, 21f),
        subhead = s(15f, 400, -0.13f, 20f),
        footnote = s(13f, 400, -0.04f, 18f),
        caption1 = s(12f, 500, 0.00f, 16f),
        caption2 = s(11f, 500, 0.05f, 13f),
        nowPlayingTitle = s(24f, 700, -0.50f, 29f),
        lyric = s(32f, 700, -0.60f, 40f),
        lyricBacking = s(22f, 600, -0.40f, 28f),
        lyricSub = s(15f, 500, -0.13f, 20f),
    )
}

private fun EchoType.toMaterialTypography(): Typography = Typography(
    displayLarge = display,
    displayMedium = largeTitle,
    displaySmall = title1,
    headlineLarge = title2,
    headlineMedium = title3,
    headlineSmall = headline,
    titleLarge = title2,
    titleMedium = headline,
    titleSmall = subhead.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = body,
    bodyMedium = subhead,
    bodySmall = footnote,
    labelLarge = subhead.copy(fontWeight = FontWeight.SemiBold),
    labelMedium = footnote.copy(fontWeight = FontWeight.SemiBold),
    labelSmall = caption1,
)

private val EchoTypeRegular: EchoType by lazy { buildEchoType(useInter = true, bold = false) }
private val EchoTypeBold: EchoType by lazy { buildEchoType(useInter = true, bold = true) }
private val EchoTypeSystem: EchoType by lazy { buildEchoType(useInter = false, bold = false) }
private val EchoTypeSystemBold: EchoType by lazy { buildEchoType(useInter = false, bold = true) }

/** Role set for the user's font settings: [useAppFont] on = Inter, off = system font. */
fun echoTypeFor(useAppFont: Boolean, bold: Boolean): EchoType = when {
    useAppFont && bold -> EchoTypeBold
    useAppFont -> EchoTypeRegular
    bold -> EchoTypeSystemBold
    else -> EchoTypeSystem
}

fun echoTypographyFor(useAppFont: Boolean, bold: Boolean): Typography =
    echoTypeFor(useAppFont, bold).toMaterialTypography()

val LocalEchoType = compositionLocalOf { echoTypeFor(useAppFont = true, bold = false) }

// ---- Legacy M3 typography values (kept compiling) ----
val EchoTypography: Typography by lazy { echoTypographyFor(useAppFont = true, bold = false) }
val EchoBoldTypography: Typography by lazy { echoTypographyFor(useAppFont = true, bold = true) }
val SystemTypography: Typography by lazy { echoTypographyFor(useAppFont = false, bold = false) }
val SystemBoldTypography: Typography by lazy { echoTypographyFor(useAppFont = false, bold = true) }

@Deprecated("Brand leak; use EchoTypography or Echo.type", ReplaceWith("EchoTypography"))
val SpotifyTypography: Typography get() = EchoTypography

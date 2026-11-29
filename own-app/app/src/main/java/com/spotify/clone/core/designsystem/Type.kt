@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package com.spotify.clone.core.designsystem

import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.spotify.clone.R

/**
 * Google Sans Flex variable font bundled in res/font/google_sans_flex.ttf,
 * matching LastWave's optical-size, width, weight, and roundness axis tuning.
 */
private fun gsFlex(
    weight: Float,
    width: Float = 100f,
    round: Float = 0f,
    opticalSize: Float,
    grade: Float = 0f,
): FontFamily = FontFamily(
    Font(
        R.font.google_sans_flex,
        weight = when {
            weight >= 700f -> FontWeight.Bold
            weight >= 600f -> FontWeight.SemiBold
            weight >= 500f -> FontWeight.Medium
            else -> FontWeight.Normal
        },
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight.toInt().coerceIn(1, 1000)),
            FontVariation.width(width),
            FontVariation.Setting("ROND", round),
            FontVariation.Setting("opsz", opticalSize),
            FontVariation.Setting("GRAD", grade),
        ),
    ),
)

const val BOLD_FONT_BOOST = 120f
const val REGULAR_FONT_TRIM = -60f

private fun lyricsFamilyWithWeights(
    boldWeight: Float,
    extraBoldWeight: Float,
    width: Float = 100f,
    opticalSize: Float,
): FontFamily = FontFamily(
    Font(
        R.font.google_sans_flex,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight((boldWeight - 200f).toInt().coerceIn(1, 1000)),
            FontVariation.width(width),
            FontVariation.Setting("ROND", 0f),
            FontVariation.Setting("opsz", opticalSize),
        ),
    ),
    Font(
        R.font.google_sans_flex,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(
            FontVariation.weight((boldWeight - 80f).toInt().coerceIn(1, 1000)),
            FontVariation.width(width),
            FontVariation.Setting("ROND", 0f),
            FontVariation.Setting("opsz", opticalSize),
        ),
    ),
    Font(
        R.font.google_sans_flex,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(boldWeight.toInt().coerceIn(1, 1000)),
            FontVariation.width(width),
            FontVariation.Setting("ROND", 0f),
            FontVariation.Setting("opsz", opticalSize),
        ),
    ),
    Font(
        R.font.google_sans_flex,
        weight = FontWeight.ExtraBold,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(extraBoldWeight.toInt().coerceIn(1, 1000)),
            FontVariation.width(width),
            FontVariation.Setting("ROND", 0f),
            FontVariation.Setting("opsz", opticalSize),
        ),
    ),
    Font(
        R.font.google_sans_flex,
        weight = FontWeight.Black,
        variationSettings = FontVariation.Settings(
            FontVariation.weight((extraBoldWeight + 50f).toInt().coerceIn(1, 1000)),
            FontVariation.width(width),
            FontVariation.Setting("ROND", 0f),
            FontVariation.Setting("opsz", opticalSize),
        ),
    ),
)

private val LyricsLeadFontFamily: FontFamily = lyricsFamilyWithWeights(760f, 850f, opticalSize = 40f)
private val LyricsBackingFontFamily: FontFamily = lyricsFamilyWithWeights(700f, 780f, opticalSize = 24f)
private val LyricsSubLineFontFamily: FontFamily = gsFlex(560f, opticalSize = 16f)
private val LyricsLeadBoldFontFamily: FontFamily = lyricsFamilyWithWeights(
    (760f + BOLD_FONT_BOOST).coerceAtMost(1000f),
    (850f + BOLD_FONT_BOOST).coerceAtMost(1000f),
    opticalSize = 40f,
)
private val LyricsBackingBoldFontFamily: FontFamily = lyricsFamilyWithWeights(
    (700f + BOLD_FONT_BOOST).coerceAtMost(1000f),
    (780f + BOLD_FONT_BOOST).coerceAtMost(1000f),
    opticalSize = 24f,
)
private val LyricsSubLineBoldFontFamily: FontFamily = gsFlex(
    (560f + BOLD_FONT_BOOST).coerceAtMost(1000f),
    opticalSize = 16f,
)

fun lyricsLeadFontFamily(bold: Boolean): FontFamily = if (bold) LyricsLeadBoldFontFamily else LyricsLeadFontFamily
fun lyricsBackingFontFamily(bold: Boolean): FontFamily = if (bold) LyricsBackingBoldFontFamily else LyricsBackingFontFamily
fun lyricsSubLineFontFamily(bold: Boolean): FontFamily = if (bold) LyricsSubLineBoldFontFamily else LyricsSubLineFontFamily

private fun buildEchoTypography(boost: Float): Typography = Typography(
    displayLarge = TextStyle(
        fontFamily = gsFlex((740f + boost).coerceAtMost(1000f), 102f, 12f, 57f),
        fontWeight = if (boost > 0f) FontWeight.ExtraBold else FontWeight.Bold,
        fontSize = 57.sp,
        lineHeight = 62.sp,
        letterSpacing = (-0.8).sp,
        color = Color.Unspecified,
    ),
    displayMedium = TextStyle(
        fontFamily = gsFlex((720f + boost).coerceAtMost(1000f), 102f, 10f, 45f),
        fontWeight = if (boost > 0f) FontWeight.ExtraBold else FontWeight.Bold,
        fontSize = 42.sp,
        lineHeight = 48.sp,
        letterSpacing = (-0.6).sp,
        color = Color.Unspecified,
    ),
    displaySmall = TextStyle(
        fontFamily = gsFlex((700f + boost).coerceAtMost(1000f), 102f, 8f, 36f),
        fontWeight = if (boost > 0f) FontWeight.ExtraBold else FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.45).sp,
        color = Color.Unspecified,
    ),
    headlineLarge = TextStyle(
        fontFamily = gsFlex((720f + boost).coerceAtMost(1000f), 101f, 8f, 32f),
        fontWeight = if (boost > 0f) FontWeight.ExtraBold else FontWeight.Bold,
        fontSize = 31.sp,
        lineHeight = 37.sp,
        letterSpacing = (-0.4).sp,
        color = Color.Unspecified,
    ),
    headlineMedium = TextStyle(
        fontFamily = gsFlex((700f + boost).coerceAtMost(1000f), 101f, 6f, 28f),
        fontWeight = if (boost > 0f) FontWeight.ExtraBold else FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.3).sp,
        color = Color.Unspecified,
    ),
    headlineSmall = TextStyle(
        fontFamily = gsFlex((680f + boost).coerceAtMost(1000f), 100f, 6f, 24f),
        fontWeight = if (boost > 0f) FontWeight.Bold else FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.25).sp,
        color = Color.Unspecified,
    ),
    titleLarge = TextStyle(
        fontFamily = gsFlex((640f + boost).coerceAtMost(1000f), 100f, 4f, 22f),
        fontWeight = if (boost > 0f) FontWeight.Bold else FontWeight.SemiBold,
        fontSize = 21.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp,
        color = Color.Unspecified,
    ),
    titleMedium = TextStyle(
        fontFamily = gsFlex((600f + boost).coerceAtMost(1000f), 100f, 4f, 16f),
        fontWeight = if (boost > 0f) FontWeight.Bold else FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.1).sp,
        color = Color.Unspecified,
    ),
    titleSmall = TextStyle(
        fontFamily = gsFlex((580f + boost).coerceAtMost(1000f), 100f, 2f, 14f),
        fontWeight = if (boost > 0f) FontWeight.SemiBold else FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
        color = Color.Unspecified,
    ),
    bodyLarge = TextStyle(
        fontFamily = gsFlex((440f + boost).coerceAtMost(1000f), 100f, 0f, 16f),
        fontWeight = if (boost > 0f) FontWeight.Medium else FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 23.sp,
        letterSpacing = 0.sp,
        color = Color.Unspecified,
    ),
    bodyMedium = TextStyle(
        fontFamily = gsFlex((430f + boost).coerceAtMost(1000f), 100f, 0f, 15f),
        fontWeight = if (boost > 0f) FontWeight.Medium else FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        letterSpacing = 0.sp,
        color = Color.Unspecified,
    ),
    bodySmall = TextStyle(
        fontFamily = gsFlex((420f + boost).coerceAtMost(1000f), 100f, 0f, 13f),
        fontWeight = if (boost > 0f) FontWeight.Medium else FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.sp,
        color = Color.Unspecified,
    ),
    labelLarge = TextStyle(
        fontFamily = gsFlex((640f + boost).coerceAtMost(1000f), 100f, 8f, 14f),
        fontWeight = if (boost > 0f) FontWeight.Bold else FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.1.sp,
        color = Color.Unspecified,
    ),
    labelMedium = TextStyle(
        fontFamily = gsFlex((620f + boost).coerceAtMost(1000f), 100f, 6f, 12f),
        fontWeight = if (boost > 0f) FontWeight.Bold else FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp,
        color = Color.Unspecified,
    ),
    labelSmall = TextStyle(
        fontFamily = gsFlex((600f + boost).coerceAtMost(1000f), 100f, 6f, 11f),
        fontWeight = if (boost > 0f) FontWeight.Bold else FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.1.sp,
        color = Color.Unspecified,
    ),
)

val EchoTypography: Typography = buildEchoTypography(REGULAR_FONT_TRIM)
val EchoBoldTypography: Typography = buildEchoTypography(BOLD_FONT_BOOST)

val SystemTypography: Typography = Typography(
    displayLarge = EchoTypography.displayLarge.copy(fontFamily = FontFamily.Default),
    displayMedium = EchoTypography.displayMedium.copy(fontFamily = FontFamily.Default),
    displaySmall = EchoTypography.displaySmall.copy(fontFamily = FontFamily.Default),
    headlineLarge = EchoTypography.headlineLarge.copy(fontFamily = FontFamily.Default),
    headlineMedium = EchoTypography.headlineMedium.copy(fontFamily = FontFamily.Default),
    headlineSmall = EchoTypography.headlineSmall.copy(fontFamily = FontFamily.Default),
    titleLarge = EchoTypography.titleLarge.copy(fontFamily = FontFamily.Default),
    titleMedium = EchoTypography.titleMedium.copy(fontFamily = FontFamily.Default),
    titleSmall = EchoTypography.titleSmall.copy(fontFamily = FontFamily.Default),
    bodyLarge = EchoTypography.bodyLarge.copy(fontFamily = FontFamily.Default),
    bodyMedium = EchoTypography.bodyMedium.copy(fontFamily = FontFamily.Default),
    bodySmall = EchoTypography.bodySmall.copy(fontFamily = FontFamily.Default),
    labelLarge = EchoTypography.labelLarge.copy(fontFamily = FontFamily.Default),
    labelMedium = EchoTypography.labelMedium.copy(fontFamily = FontFamily.Default),
    labelSmall = EchoTypography.labelSmall.copy(fontFamily = FontFamily.Default),
)

val SystemBoldTypography: Typography = Typography(
    displayLarge = EchoBoldTypography.displayLarge.copy(fontFamily = FontFamily.Default),
    displayMedium = EchoBoldTypography.displayMedium.copy(fontFamily = FontFamily.Default),
    displaySmall = EchoBoldTypography.displaySmall.copy(fontFamily = FontFamily.Default),
    headlineLarge = EchoBoldTypography.headlineLarge.copy(fontFamily = FontFamily.Default),
    headlineMedium = EchoBoldTypography.headlineMedium.copy(fontFamily = FontFamily.Default),
    headlineSmall = EchoBoldTypography.headlineSmall.copy(fontFamily = FontFamily.Default),
    titleLarge = EchoBoldTypography.titleLarge.copy(fontFamily = FontFamily.Default),
    titleMedium = EchoBoldTypography.titleMedium.copy(fontFamily = FontFamily.Default),
    titleSmall = EchoBoldTypography.titleSmall.copy(fontFamily = FontFamily.Default),
    bodyLarge = EchoBoldTypography.bodyLarge.copy(fontFamily = FontFamily.Default),
    bodyMedium = EchoBoldTypography.bodyMedium.copy(fontFamily = FontFamily.Default),
    bodySmall = EchoBoldTypography.bodySmall.copy(fontFamily = FontFamily.Default),
    labelLarge = EchoBoldTypography.labelLarge.copy(fontFamily = FontFamily.Default),
    labelMedium = EchoBoldTypography.labelMedium.copy(fontFamily = FontFamily.Default),
    labelSmall = EchoBoldTypography.labelSmall.copy(fontFamily = FontFamily.Default),
)

fun TextStyle.tabularFigures(): TextStyle = copy(fontFeatureSettings = "tnum")

val SpotifyTypography = EchoTypography

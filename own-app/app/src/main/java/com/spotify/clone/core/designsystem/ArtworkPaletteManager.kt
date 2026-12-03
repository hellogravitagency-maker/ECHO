package com.spotify.clone.core.designsystem

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * On-device artwork palette (no server): a vibrant swatch and tones derived from it.
 * The Now Playing backdrop and lyrics ink come from [immersiveBackground] and [lyricsActive], which keep
 * white-on-background contrast above the accessibility floor.
 */
data class ArtworkColors(
    val dominant: Color,
    val vibrantAccent: Color,
    val ambientGlow: Color,
    val backgroundTop: Color,
    val backgroundMid: Color,
    val backgroundBottom: Color
) {
    /** True when the vibrant accent is light enough that dark ink reads safely on top. */
    fun isLightSurfaceSafe(): Boolean = vibrantAccent.luminance() > 0.45f

    fun safeLightBackdropTop(baseLight: Color = Color.White): Color = lerp(baseLight, vibrantAccent, 0.18f)

    fun safeLightBackdropMid(baseLight: Color = Color.White): Color = lerp(baseLight, vibrantAccent, 0.08f)

    fun contentOnBackground(isDarkMode: Boolean): Color = if (isDarkMode) Color.White else Color.Black

    fun secondaryContentOnBackground(isDarkMode: Boolean): Color =
        if (isDarkMode) Color.White.copy(alpha = 0.72f) else Color.Black.copy(alpha = 0.64f)

    /** Dominant colour mixed toward black until luminance <= 0.12 (white text passes 4.5:1 on it). */
    fun immersiveBackground(): Color = echoImmersiveBackground(dominant)

    /** Top-to-bottom stops of the Now Playing backdrop: tinted, darker, black. */
    fun immersiveStops(): List<Color> {
        val top = immersiveBackground()
        return listOf(top, lerp(top, Color.Black, 0.55f), Color.Black)
    }

    /**
     * Colour of the active lyric line: the vibrant accent lightened until it reaches [minContrast]:1
     * against [immersiveBackground] (white is the ceiling, and white itself clears 6:1).
     */
    fun lyricsActive(minContrast: Float = LYRICS_MIN_CONTRAST): Color {
        val bg = immersiveBackground()
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(vibrantAccent.toArgbInt(), hsv)
        var value = hsv[2].coerceAtLeast(0.7f)
        var sat = hsv[1].coerceAtMost(0.55f)
        repeat(12) {
            val c = Color(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], sat, value)))
            if (contrast(c, bg) >= minContrast) return c
            value = (value + 0.05f).coerceAtMost(1f)
            sat = (sat - 0.06f).coerceAtLeast(0f)
        }
        return Color.White
    }

    companion object {
        const val LYRICS_MIN_CONTRAST = 4.5f

        val Default = fromTint(EchoTints.Indigo)

        fun fromTint(tint: Color): ArtworkColors = ArtworkColors(
            dominant = tint,
            vibrantAccent = tint,
            ambientGlow = tint.copy(alpha = 0.85f),
            backgroundTop = lerp(tint, Color.Black, 0.62f),
            backgroundMid = lerp(tint, Color.Black, 0.84f),
            backgroundBottom = Color.Black
        )

        /** WCAG contrast ratio between two opaque colours. */
        fun contrast(a: Color, b: Color): Float {
            val la = a.luminance()
            val lb = b.luminance()
            return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
        }
    }
}

private fun Color.toArgbInt(): Int =
    android.graphics.Color.argb((alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())

object ArtworkPaletteManager {
    private val cache = LruCache<String, ArtworkColors>(128)

    /** Memory cache, then a bitmap read at 48 px; falls back to a stable tint derived from the track. */
    suspend fun resolvePalette(context: Context, track: Track?): ArtworkColors {
        if (track == null) return ArtworkColors.Default

        val cacheKey = track.coverArtUrl.ifBlank { track.id }
        cache.get(cacheKey)?.let { return it }

        val heuristic = deriveHeuristicPalette(track)
        if (track.coverArtUrl.isBlank()) {
            cache.put(cacheKey, heuristic)
            return heuristic
        }

        return withContext(Dispatchers.IO) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(track.coverArtUrl)
                    .allowHardware(false)
                    .size(48, 48)
                    .build()
                val bitmap = (context.imageLoader.execute(request) as? SuccessResult)?.drawable?.toBitmap()
                if (bitmap != null) {
                    val extracted = extractFromBitmap(bitmap)
                    cache.put(cacheKey, extracted)
                    extracted
                } else {
                    heuristic
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                heuristic
            }
        }
    }

    private fun extractFromBitmap(bitmap: Bitmap): ArtworkColors {
        val scaled = Bitmap.createScaledBitmap(bitmap, 24, 24, false)
        val hsv = FloatArray(3)
        var bestScore = 0f
        var best = 0
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var n = 0
        try {
            for (x in 0 until scaled.width) for (y in 0 until scaled.height) {
                val pixel = scaled.getPixel(x, y)
                val r = android.graphics.Color.red(pixel)
                val g = android.graphics.Color.green(pixel)
                val b = android.graphics.Color.blue(pixel)
                android.graphics.Color.RGBToHSV(r, g, b, hsv)
                // Skip near-black, near-white and grey pixels when choosing the vibrant swatch.
                if (hsv[2] in 0.18f..0.92f && hsv[1] > 0.22f) {
                    val score = hsv[1] * 0.7f + hsv[2] * 0.3f
                    if (score > bestScore) {
                        bestScore = score
                        best = pixel
                    }
                }
                sumR += r
                sumG += g
                sumB += b
                n++
            }
        } finally {
            if (scaled != bitmap) scaled.recycle()
        }
        val tint = if (bestScore > 0f) {
            Color(best or 0xFF000000.toInt())
        } else if (n > 0) {
            Color((sumR / n).toInt().coerceIn(30, 220), (sumG / n).toInt().coerceIn(30, 220), (sumB / n).toInt().coerceIn(30, 220))
        } else {
            EchoTints.Indigo
        }
        return ArtworkColors.fromTint(tint)
    }

    /** Instant, stable fallback while artwork loads (or when none exists): one [EchoTints] pair per track. */
    fun deriveHeuristicPalette(track: Track): ArtworkColors =
        ArtworkColors.fromTint(EchoTints.forKey("${track.title}|${track.artistName}"))
}

private const val PALETTE_FADE_MS = 600

/** Extracts the palette for [track] and cross-fades between albums over 600 ms. */
@Composable
fun rememberAnimatedArtworkColors(track: Track?): ArtworkColors {
    val context = LocalContext.current
    var palette by remember(track?.id) {
        mutableStateOf(if (track != null) ArtworkPaletteManager.deriveHeuristicPalette(track) else ArtworkColors.Default)
    }
    LaunchedEffect(track?.id, track?.coverArtUrl) {
        palette = ArtworkPaletteManager.resolvePalette(context, track)
    }

    val spec = tween<Color>(PALETTE_FADE_MS, easing = EchoMotion.EaseOutStrong)
    val dominant by animateColorAsState(palette.dominant, spec, label = "art_dom")
    val accent by animateColorAsState(palette.vibrantAccent, spec, label = "art_accent")
    val glow by animateColorAsState(palette.ambientGlow, spec, label = "art_glow")
    val top by animateColorAsState(palette.backgroundTop, spec, label = "art_top")
    val mid by animateColorAsState(palette.backgroundMid, spec, label = "art_mid")

    return remember(dominant, accent, glow, top, mid) {
        ArtworkColors(dominant, accent, glow, top, mid, Color.Black)
    }
}

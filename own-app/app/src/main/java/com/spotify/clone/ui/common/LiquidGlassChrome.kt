package com.spotify.clone.ui.common

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.designsystem.LocalIsDarkTheme
import com.spotify.clone.core.designsystem.LocalLiquidGlassEnabled

/** Shared expressive shapes mirroring LastWave's Shape.kt. */
val ExpressivePillShape = RoundedCornerShape(50)
val ExpressiveHeroShape = RoundedCornerShape(32.dp)
val ListContainerShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
val TrackRowShape = RoundedCornerShape(18.dp)
val ArtworkShape = RoundedCornerShape(14.dp)
val BadgePillShape = CircleShape
val StatPillShape = RoundedCornerShape(20.dp)
val HeroInnerShape = RoundedCornerShape(24.dp)

/**
 * Continuous-curvature squircle (G2 superellipse) implementing [CornerBasedShape].
 */
class SquircleShape(
    topStart: CornerSize,
    topEnd: CornerSize,
    bottomEnd: CornerSize,
    bottomStart: CornerSize,
) : CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart) {

    constructor(radius: Dp) : this(
        CornerSize(radius),
        CornerSize(radius),
        CornerSize(radius),
        CornerSize(radius),
    )

    constructor(percent: Int = 50) : this(
        CornerSize(percent),
        CornerSize(percent),
        CornerSize(percent),
        CornerSize(percent),
    )

    override fun copy(
        topStart: CornerSize,
        topEnd: CornerSize,
        bottomEnd: CornerSize,
        bottomStart: CornerSize,
    ): CornerBasedShape = SquircleShape(topStart, topEnd, bottomEnd, bottomStart)

    override fun createOutline(
        size: Size,
        topStart: Float,
        topEnd: Float,
        bottomEnd: Float,
        bottomStart: Float,
        layoutDirection: LayoutDirection,
    ): Outline {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return Outline.Rectangle(Rect.Zero)

        val isLtr = layoutDirection == LayoutDirection.Ltr
        val tl = if (isLtr) topStart else topEnd
        val tr = if (isLtr) topEnd else topStart
        val br = if (isLtr) bottomEnd else bottomStart
        val bl = if (isLtr) bottomStart else bottomEnd

        if (tl <= 0f && tr <= 0f && br <= 0f && bl <= 0f) {
            return Outline.Rectangle(Rect(0f, 0f, w, h))
        }

        return Outline.Generic(createSquirclePath(w, h, tl, tr, br, bl))
    }
}

private fun createSquirclePath(
    w: Float,
    h: Float,
    tlRadius: Float,
    trRadius: Float,
    brRadius: Float,
    blRadius: Float,
): Path {
    val path = Path()
    val maxRadius = minOf(w, h) / 2f
    val tl = tlRadius.coerceIn(0f, maxRadius)
    val tr = trRadius.coerceIn(0f, maxRadius)
    val br = brRadius.coerceIn(0f, maxRadius)
    val bl = blRadius.coerceIn(0f, maxRadius)

    val k = 1.528665f
    var lTl = tl * k
    var lTr = tr * k
    var lBr = br * k
    var lBl = bl * k

    val maxWTop = lTl + lTr
    if (maxWTop > w && maxWTop > 0f) {
        val s = w / maxWTop; lTl *= s; lTr *= s
    }
    val maxWBottom = lBl + lBr
    if (maxWBottom > w && maxWBottom > 0f) {
        val s = w / maxWBottom; lBl *= s; lBr *= s
    }
    val maxHLeft = lTl + lBl
    if (maxHLeft > h && maxHLeft > 0f) {
        val s = h / maxHLeft; lTl *= s; lBl *= s
    }
    val maxHRight = lTr + lBr
    if (maxHRight > h && maxHRight > 0f) {
        val s = h / maxHRight; lTr *= s; lBr *= s
    }

    path.moveTo(lTl, 0f)
    path.lineTo(w - lTr, 0f)
    if (lTr > 0.001f) {
        path.cubicTo(
            w - lTr * (1f - 0.712053f), 0f,
            w - lTr * (1f - 0.566789f), lTr * 0.030183f,
            w - lTr * (1f - 0.455953f), lTr * 0.087377f,
        )
        path.cubicTo(
            w - lTr * (1f - 0.345118f), lTr * 0.144571f,
            w - lTr * (1f - 0.242846f), lTr * 0.242846f,
            w - lTr * (1f - 0.144571f), lTr * 0.345118f,
        )
        path.cubicTo(
            w - lTr * (1f - 0.087377f), lTr * 0.455953f,
            w - lTr * 0.030183f, lTr * (1f - 0.566789f),
            w, lTr * (1f - 0.712053f),
        )
        path.lineTo(w, lTr)
    } else {
        path.lineTo(w, 0f)
        path.lineTo(w, lTr)
    }
    path.lineTo(w, h - lBr)
    if (lBr > 0.001f) {
        path.cubicTo(
            w, h - lBr * (1f - 0.712053f),
            w - lBr * 0.030183f, h - lBr * (1f - 0.566789f),
            w - lBr * 0.087377f, h - lBr * (1f - 0.455953f),
        )
        path.cubicTo(
            w - lBr * 0.144571f, h - lBr * (1f - 0.345118f),
            w - lBr * 0.242846f, h - lBr * (1f - 0.242846f),
            w - lBr * 0.345118f, h - lBr * (1f - 0.144571f),
        )
        path.cubicTo(
            w - lBr * 0.455953f, h - lBr * (1f - 0.087377f),
            w - lBr * (1f - 0.566789f), h - lBr * 0.030183f,
            w - lBr * (1f - 0.712053f), h,
        )
        path.lineTo(w - lBr, h)
    } else {
        path.lineTo(w, h)
        path.lineTo(w - lBr, h)
    }
    path.lineTo(lBl, h)
    if (lBl > 0.001f) {
        path.cubicTo(
            lBl * (1f - 0.712053f), h,
            lBl * (1f - 0.566789f), h - lBl * 0.030183f,
            lBl * (1f - 0.455953f), h - lBl * 0.087377f,
        )
        path.cubicTo(
            lBl * (1f - 0.345118f), h - lBl * 0.144571f,
            lBl * (1f - 0.242846f), h - lBl * 0.242846f,
            lBl * (1f - 0.144571f), h - lBl * 0.345118f,
        )
        path.cubicTo(
            lBl * (1f - 0.087377f), h - lBl * 0.455953f,
            lBl * 0.030183f, h - lBl * (1f - 0.566789f),
            0f, h - lBl * (1f - 0.712053f),
        )
        path.lineTo(0f, h - lBl)
    } else {
        path.lineTo(0f, h)
        path.lineTo(0f, h - lBl)
    }
    path.lineTo(0f, lTl)
    if (lTl > 0.001f) {
        path.cubicTo(
            0f, lTl * (1f - 0.712053f),
            lTl * 0.030183f, lTl * (1f - 0.566789f),
            lTl * 0.087377f, lTl * (1f - 0.455953f),
        )
        path.cubicTo(
            lTl * 0.144571f, lTl * (1f - 0.345118f),
            lTl * 0.242846f, lTl * (1f - 0.242846f),
            lTl * 0.345118f, lTl * (1f - 0.144571f),
        )
        path.cubicTo(
            lTl * 0.455953f, lTl * (1f - 0.087377f),
            lTl * (1f - 0.566789f), lTl * 0.030183f,
            lTl * (1f - 0.712053f), 0f,
        )
        path.lineTo(lTl, 0f)
    } else {
        path.lineTo(0f, 0f)
        path.lineTo(lTl, 0f)
    }
    path.close()
    return path
}

/**
 * Matches LastWave's LiquidGlassPreset: glass is reserved strictly for floating chrome,
 * while sheets/cards stay solid tonal surfaces for readability.
 */
enum class LiquidGlassPreset {
    BottomNavigation,
    MiniPlayer,
    PlayerControls,
    FloatingControls,
    Header,
    Card,
    ModalSheet,
}

@Composable
fun isDeviceGlassCapable(): Boolean {
    val view = LocalView.current
    if (view.isInEditMode) return false
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    if (!view.isHardwareAccelerated) return false
    val context = LocalContext.current
    val am = remember(context) {
        runCatching { context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager }.getOrNull()
    }
    return am?.isLowRamDevice != true
}

@Composable
fun isLiquidGlassSupported(): Boolean =
    LocalLiquidGlassEnabled.current && isDeviceGlassCapable()

@Composable
fun liquidGlassContainerColor(
    fallbackColor: Color,
    enabled: Boolean = LocalLiquidGlassEnabled.current,
    preset: LiquidGlassPreset = LiquidGlassPreset.FloatingControls,
): Color {
    val glass = enabled && isDeviceGlassCapable()
    if (!glass) return fallbackColor
    val isDark = LocalIsDarkTheme.current
    return when (preset) {
        LiquidGlassPreset.BottomNavigation -> fallbackColor.copy(alpha = if (isDark) 0.91f else 0.95f)
        LiquidGlassPreset.MiniPlayer -> fallbackColor.copy(alpha = if (isDark) 0.93f else 0.95f)
        LiquidGlassPreset.FloatingControls -> fallbackColor.copy(alpha = if (isDark) 0.86f else 0.92f)
        LiquidGlassPreset.Header -> fallbackColor.copy(alpha = if (isDark) 0.88f else 0.94f)
        LiquidGlassPreset.PlayerControls -> fallbackColor.copy(alpha = if (isDark) 0.78f else 0.86f)
        LiquidGlassPreset.Card,
        LiquidGlassPreset.ModalSheet -> fallbackColor
    }
}

@Composable
fun Modifier.liquidGlassChrome(
    shape: Shape,
    enabled: Boolean = LocalLiquidGlassEnabled.current,
    preset: LiquidGlassPreset = LiquidGlassPreset.FloatingControls,
): Modifier {
    val glass = enabled && isDeviceGlassCapable()
    if (!glass) return this
    val isDark = LocalIsDarkTheme.current
    val primary = MaterialTheme.colorScheme.primary
    val topSpec = Color.White.copy(alpha = if (isDark) 0.22f else 0.78f)
    val bottomSpec = Color.White.copy(alpha = if (isDark) 0.05f else 0.18f)
    val tintBrush = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (isDark) 0.06f else 0.18f),
            primary.copy(alpha = if (isDark) 0.04f else 0.02f),
            Color.Transparent,
        ),
    )
    val elevation = when (preset) {
        LiquidGlassPreset.BottomNavigation, LiquidGlassPreset.MiniPlayer -> 12.dp
        LiquidGlassPreset.Header -> 0.dp
        else -> 6.dp
    }
    val base = if (elevation > 0.dp) {
        this.shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = primary.copy(alpha = if (isDark) 0.14f else 0.08f),
            spotColor = Color.Black.copy(alpha = if (isDark) 0.36f else 0.14f),
        )
    } else {
        this
    }
    return base
        .clip(shape)
        .background(tintBrush, shape)
        .then(
            if (preset == LiquidGlassPreset.Header) {
                Modifier
            } else {
                Modifier.border(
                    width = 0.5.dp,
                    brush = Brush.verticalGradient(listOf(topSpec, bottomSpec)),
                    shape = shape,
                )
            },
        )
}

@file:Suppress("DEPRECATION")

package com.spotify.clone.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spotify.clone.R
import kotlin.math.abs

@Deprecated("Use LocalEchoReduceTransparency (inverse)")
val LocalLiquidGlassEnabled = staticCompositionLocalOf { true }

@Deprecated("Use EchoMaterial")
object LiquidGlassTokens {
    fun surfaceBrush(isDark: Boolean, tint: Color): Brush {
        val base = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
        return SolidColor(base.copy(alpha = if (isDark) 0.85f else 0.92f))
    }

    fun specularBorder(isDark: Boolean): Brush {
        return SolidColor(if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f))
    }
}

@Deprecated("Use Modifier.echoMaterial")
fun Modifier.liquidGlassSurface(
    isDark: Boolean,
    tint: Color,
    shape: Shape = RoundedCornerShape(24.dp),
    borderWidth: Dp = 1.dp
): Modifier = this
    .clip(shape)
    .background(LiquidGlassTokens.surfaceBrush(isDark, tint), shape)
    .border(borderWidth, LiquidGlassTokens.specularBorder(isDark), shape)

@Composable
@Deprecated("Dead code; use Modifier.echoMaterial")
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    content: @Composable () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background.red < 0.2f
    val tint = MaterialTheme.colorScheme.primary
    Surface(
        modifier = modifier.liquidGlassSurface(isDark = isDark, tint = tint, shape = shape),
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(0.5.dp, Color.White.copy(alpha = if (isDark) 0.18f else 0.45f))
    ) {
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HslColorPicker(
    initialColor: Color?,
    onColorSelected: (Color) -> Unit,
    @Suppress("UNUSED_PARAMETER") onPresetSelected: (AccentPreset) -> Unit = {},
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val startHsl = remember { colorToHsl(initialColor ?: EchoAccent.Default.spec.light) }
    var hue by remember { mutableFloatStateOf(startHsl[0]) }
    var saturation by remember { mutableFloatStateOf(startHsl[1]) }
    var lightness by remember { mutableFloatStateOf(startHsl[2]) }
    var lastEmitted by remember { mutableStateOf<Color?>(null) }

    LaunchedEffect(initialColor) {
        if (initialColor != null && initialColor != lastEmitted) {
            val synced = colorToHsl(initialColor)
            hue = synced[0]
            saturation = synced[1]
            lightness = synced[2]
        } else if (initialColor == null && lastEmitted != null) {
            val def = colorToHsl(EchoAccent.Default.spec.light)
            hue = def[0]
            saturation = def[1]
            lightness = def[2]
            lastEmitted = null
        }
    }

    val previewColor = hslToColor(hue, saturation, lightness)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(previewColor)
                        .border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.theme_custom_accent),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            TextButton(onClick = onReset) {
                Text(stringResource(R.string.action_reset))
            }
        }

        Text(
            text = stringResource(R.string.theme_accent_presets),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        val activeAccentId by ThemeManager.accentId.collectAsState()
        val activeCustom by ThemeManager.customAccentColor.collectAsState()
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            EchoAccent.entries.forEach { accent ->
                FilterChip(
                    selected = activeCustom == null && activeAccentId == accent.id,
                    // Presets are applied directly; onPresetSelected is kept for signature compatibility only.
                    onClick = { ThemeManager.setAccent(accent) },
                    label = { Text(accent.label) },
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(accent.spec.light)
                        )
                    }
                )
            }
        }

        HslSliderRow(
            label = stringResource(R.string.theme_hsl_hue),
            value = hue,
            valueRange = 0f..360f,
            accent = previewColor,
            onValueChange = {
                hue = it
                val chosen = hslToColor(hue, saturation, lightness)
                lastEmitted = chosen
                onColorSelected(chosen)
            }
        )
        HslSliderRow(
            label = stringResource(R.string.theme_hsl_saturation),
            value = saturation,
            valueRange = 0.1f..1f,
            accent = previewColor,
            onValueChange = {
                saturation = it
                val chosen = hslToColor(hue, saturation, lightness)
                lastEmitted = chosen
                onColorSelected(chosen)
            }
        )
        HslSliderRow(
            label = stringResource(R.string.theme_hsl_lightness),
            value = lightness,
            valueRange = 0.2f..0.85f,
            accent = previewColor,
            onValueChange = {
                lightness = it
                val chosen = hslToColor(hue, saturation, lightness)
                lastEmitted = chosen
                onColorSelected(chosen)
            }
        )
    }
}

@Composable
private fun HslSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    accent: Color,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent
            ),
            modifier = Modifier.height(32.dp)
        )
    }
}

fun hslToColor(h: Float, s: Float, l: Float): Color {
    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = l - c / 2f
    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        red = (r1 + m).coerceIn(0f, 1f),
        green = (g1 + m).coerceIn(0f, 1f),
        blue = (b1 + m).coerceIn(0f, 1f)
    )
}

fun colorToHsl(color: Color): FloatArray {
    val r = color.red
    val g = color.green
    val b = color.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val l = (max + min) / 2f
    if (max == min) return floatArrayOf(0f, 0f, l)
    val d = max - min
    val s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
    val h = when (max) {
        r -> ((g - b) / d + (if (g < b) 6f else 0f)) * 60f
        g -> ((b - r) / d + 2f) * 60f
        else -> ((r - g) / d + 4f) * 60f
    }
    return floatArrayOf(h, s, l)
}

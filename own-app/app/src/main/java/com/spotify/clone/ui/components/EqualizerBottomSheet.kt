package com.spotify.clone.ui.components

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.tabular
import com.spotify.clone.core.player.automix.AutoMixPreferences
import com.spotify.clone.core.settings.SettingsManager
import com.spotify.clone.ui.player.SignalPathDialog

data class EqPreset(
    val name: String,
    val bands: List<Float>
)

val EQ_PRESETS = listOf(
    EqPreset("Normal", listOf(0f, 0f, 0f, 0f, 0f)),
    EqPreset("Bass Booster", listOf(6f, 4f, 1f, 0f, 0f)),
    EqPreset("Vocal Booster", listOf(-2f, 0f, 5f, 4f, -1f)),
    EqPreset("Pop", listOf(-1f, 2f, 5f, 2f, -2f)),
    EqPreset("Rock", listOf(5f, 3f, -1f, 3f, 5f)),
    EqPreset("Electronic", listOf(4f, 3f, 0f, 2f, 4f)),
    EqPreset("Jazz", listOf(3f, 2f, -1f, 2f, 4f)),
    EqPreset("Classical", listOf(4f, 3f, 0f, 3f, 4f)),
    EqPreset("Treble Booster", listOf(0f, 0f, 0f, 4f, 7f)),
    EqPreset("Bass Reducer", listOf(-6f, -4f, -1f, 0f, 0f)),
    EqPreset("Harman AirPods Pro 2", listOf(2f, 1f, 0f, 2f, 3f)),
    EqPreset("Harman Sony XM5", listOf(-3f, -2f, 1f, 3f, 2f)),
    EqPreset("Harman HD650", listOf(4f, 1f, 0f, 1f, 2f)),
    EqPreset("Samsung Buds 2 Pro", listOf(1f, 0f, 1f, -1f, 2f))
)

val FREQ_LABELS = listOf("60 Hz", "230 Hz", "910 Hz", "3.6 kHz", "14 kHz")
private val FRIENDLY_BAND_NAMES = listOf("Deep Bass", "Warmth", "Vocals", "Presence", "Sparkle")

// Slider metrics (spec 5.8): 4 dp track, 28 dp thumb hit.
private val SliderTrack = 4.dp
private val SliderThumbHit = 28.dp
private val SliderThumbVisual = 24.dp
private val SliderThumbShadow = 2.dp

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
/** Shared slider: 4 dp track, 28 dp thumb hit, accent fill. [centered] fills out from the midpoint (dB sliders). */
@Composable
internal fun EchoSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    steps: Int = 0,
    centered: Boolean = false,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val c = Echo.colors
    val active: Color = if (enabled) c.accent else c.textTertiary
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        thumb = {
            Box(Modifier.size(SliderThumbHit), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(SliderThumbVisual)
                        .shadow(SliderThumbShadow, CircleShape)
                        .clip(CircleShape)
                        .background(c.onArt)
                        .border(Echo.spacing.hairline, c.separator, CircleShape),
                )
            }
        },
        track = { state ->
            val span = state.valueRange.endInclusive - state.valueRange.start
            val frac = ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f)
            val from = if (centered) minOf(frac, 0.5f) else 0f
            val to = if (centered) maxOf(frac, 0.5f) else frac
            BoxWithConstraints(Modifier.fillMaxWidth().height(SliderTrack).clip(Echo.shapes.pill).background(c.fill)) {
                Box(Modifier.offset(x = maxWidth * from).width(maxWidth * (to - from)).fillMaxHeight().background(active))
            }
        },
    )
}

/** Sound and audio sheet: everyday controls first, "Pro studio" entries as grouped rows. */
@Composable
fun EqualizerBottomSheet(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val c = Echo.colors

    val prefs: SharedPreferences = remember {
        context.getSharedPreferences("spotify_eq_prefs", Context.MODE_PRIVATE)
    }

    LaunchedEffect(Unit) {
        AutoMixPreferences.init(context)
    }

    val autoGenreEq by SettingsManager.autoGenreEq.collectAsState()
    val eqUpdateSignal by SettingsManager.eqUpdateSignal.collectAsState()
    val autoMixEnabled by AutoMixPreferences.enabled.collectAsState()

    var isEqEnabled by remember {
        mutableStateOf(prefs.getBoolean("eq_enabled", true))
    }
    var selectedPresetName by remember {
        mutableStateOf(
            if (autoGenreEq) prefs.getString("auto_eq_preset", null) ?: prefs.getString("eq_preset", "Normal") ?: "Normal"
            else prefs.getString("eq_preset", "Normal") ?: "Normal"
        )
    }

    val bandLevels = remember {
        mutableStateListOf<Float>().apply {
            val useAuto = autoGenreEq && prefs.contains("auto_eq_preset")
            val prefix = if (useAuto) "auto_band_" else "band_"
            val preset = EQ_PRESETS.find { it.name == selectedPresetName } ?: EQ_PRESETS.first()
            preset.bands.forEachIndexed { i, defaultVal ->
                add(prefs.getFloat("$prefix$i", defaultVal))
            }
        }
    }

    LaunchedEffect(autoGenreEq, eqUpdateSignal) {
        val useAuto = autoGenreEq && prefs.contains("auto_eq_preset")
        val prefix = if (useAuto) "auto_band_" else "band_"
        val activePreset = if (useAuto) {
            prefs.getString("auto_eq_preset", "Auto") ?: "Auto"
        } else {
            prefs.getString("eq_preset", "Normal") ?: "Normal"
        }
        selectedPresetName = activePreset
        val fallback = EQ_PRESETS.find { it.name == activePreset } ?: EQ_PRESETS.first()
        for (i in 0 until bandLevels.size) {
            bandLevels[i] = prefs.getFloat("$prefix$i", fallback.bands.getOrElse(i) { 0f })
        }
    }

    var showAdvancedEq by remember { mutableStateOf(false) }
    var showParametricEq by remember { mutableStateOf(false) }
    var showClarity by remember { mutableStateOf(false) }
    var showSignalPath by remember { mutableStateOf(false) }

    EchoSheet(onDismiss = onDismiss, title = "Sound & Audio") {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)) {
            EchoGroupSection(footer = if (isEqEnabled) "Preset: $selectedPresetName" else "Sound tuning paused") {
                switchRow(
                    title = "Equalizer",
                    checked = isEqEnabled,
                    onCheckedChange = { enabled ->
                        isEqEnabled = enabled
                        prefs.edit().putBoolean("eq_enabled", enabled).apply()
                        SettingsManager.notifyEqualizerChanged()
                    },
                )
                switchRow(
                    title = "Match Sound to Genre",
                    subtitle = "Automatically picks the best sound profile per song",
                    checked = autoGenreEq,
                    onCheckedChange = {
                        SettingsManager.setAutoGenreEq(it)
                        SettingsManager.notifyEqualizerChanged()
                    },
                )
                switchRow(
                    title = "Smooth Song Transitions",
                    subtitle = "Beat-matched crossfade between tracks",
                    checked = autoMixEnabled,
                    onCheckedChange = { AutoMixPreferences.setEnabled(it) },
                )
            }

            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)
            ) {
                EQ_PRESETS.forEach { preset ->
                    EchoChip(preset.name, selectedPresetName == preset.name && isEqEnabled, {
                        if (!isEqEnabled) return@EchoChip
                        if (autoGenreEq) SettingsManager.setAutoGenreEq(false)
                        selectedPresetName = preset.name
                        val editor = prefs.edit().putString("eq_preset", preset.name)
                        preset.bands.forEachIndexed { i, v ->
                            if (i < bandLevels.size) {
                                bandLevels[i] = v
                                editor.putFloat("band_$i", v)
                            }
                        }
                        editor.apply()
                        SettingsManager.notifyEqualizerChanged()
                    })
                }
            }

            EchoGroupSection(header = "Tone balance") {
                FREQ_LABELS.forEachIndexed { index, freqLabel ->
                    custom {
                        val level = bandLevels.getOrElse(index) { 0f }
                        val displayDb = when {
                            level > 0.4f -> "+${level.toInt()} dB"
                            level < -0.4f -> "${level.toInt()} dB"
                            else -> "0 dB"
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = Echo.spacing.s4),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.width(Echo.spacing.s10 + Echo.spacing.s2)) {
                                Text(
                                    FRIENDLY_BAND_NAMES.getOrElse(index) { freqLabel },
                                    style = Echo.type.subhead,
                                    color = if (isEqEnabled) c.textPrimary else c.textSecondary,
                                    maxLines = 1,
                                )
                                Text(freqLabel, style = Echo.type.caption1, color = c.textSecondary, maxLines = 1)
                            }
                            EchoSlider(
                                value = level,
                                onValueChange = { newLevel ->
                                    if (autoGenreEq) SettingsManager.setAutoGenreEq(false)
                                    bandLevels[index] = newLevel
                                    selectedPresetName = "Custom"
                                },
                                onValueChangeFinished = {
                                    val editor = prefs.edit().putString("eq_preset", "Custom")
                                    bandLevels.forEachIndexed { i, v -> editor.putFloat("band_$i", v) }
                                    editor.apply()
                                    SettingsManager.notifyEqualizerChanged()
                                },
                                valueRange = -12f..12f,
                                enabled = isEqEnabled,
                                centered = true,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                displayDb,
                                style = Echo.type.footnote.tabular(),
                                color = c.textSecondary,
                                maxLines = 1,
                                modifier = Modifier.width(Echo.spacing.s9),
                            )
                        }
                    }
                }
            }

            EchoGroupSection(header = "Pro studio") {
                row(Icons.Rounded.Equalizer, "15-Band Graphic EQ", subtitle = "Fine-tune 15 frequencies with custom presets", onClick = { showAdvancedEq = true })
                row(Icons.Rounded.Tune, "Parametric EQ & Headphones", subtitle = "Tailor sound for your headphone model", onClick = { showParametricEq = true })
                row(Icons.Rounded.AutoAwesome, "Clarity & Volume Leveling", subtitle = "Enhance detail and keep track volume consistent", onClick = { showClarity = true })
                row(Icons.Rounded.HighQuality, "How Audio Is Processed", subtitle = "Inspect your live audio output stages", onClick = { showSignalPath = true })
            }
        }
    }

    if (showAdvancedEq) AdvancedEqualizerSheet(onDismiss = { showAdvancedEq = false })
    if (showParametricEq) ParametricEqSheet(onDismiss = { showParametricEq = false })
    if (showClarity) ClaritySheet(onDismiss = { showClarity = false })
    if (showSignalPath) SignalPathDialog(onDismiss = { showSignalPath = false })
}

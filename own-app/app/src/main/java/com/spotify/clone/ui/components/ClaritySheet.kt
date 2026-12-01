package com.spotify.clone.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.media3.common.util.UnstableApi
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.tabular
import com.spotify.clone.core.player.dsp.ClarityPreset
import com.spotify.clone.core.player.dsp.ClarityProcessor
import com.spotify.clone.core.player.dsp.DspPreferences
import com.spotify.clone.core.player.dsp.LoudnessMode
import com.spotify.clone.core.player.dsp.LoudnessNormalizer
import com.spotify.clone.core.player.dsp.SignalPathInspector
import java.util.Locale

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun ClaritySheet(
    onDismiss: () -> Unit,
    clarityProcessor: ClarityProcessor? = null,
    loudnessNormalizer: LoudnessNormalizer? = null
) {
    val c = Echo.colors
    val clarity = remember(clarityProcessor) { clarityProcessor ?: ClarityProcessor() }
    val normalizer = remember(loudnessNormalizer) { loudnessNormalizer ?: LoudnessNormalizer() }

    val isEnabled by clarity.enabled.collectAsState()
    val selectedPreset by clarity.preset.collectAsState()
    val wetDry by clarity.wetDry.collectAsState()

    val loudnessMode by normalizer.mode.collectAsState()
    val loudnessPreamp by normalizer.preampDb.collectAsState()
    val normalizerLufs by normalizer.measuredLufs.collectAsState()
    val signalPath by SignalPathInspector.signalPath.collectAsState()
    val measuredLufs = if (loudnessNormalizer != null) normalizerLufs else signalPath.measuredLufs
    val karaokeVocalVol by DspPreferences.karaokeVocalVolume.collectAsState()

    EchoSheet(onDismiss = onDismiss, title = "Clarity & Volume Leveling") {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)) {
            EchoGroupSection(footer = "Crisper vocals, balanced bass, and steady volume") {
                switchRow(Icons.Filled.AutoAwesome, "Clarity", checked = isEnabled, onCheckedChange = { clarity.setEnabled(it) })
            }

            EchoGroupSection(header = "Clarity profile") {
                ClarityPreset.entries.forEach { preset ->
                    val isSelected = selectedPreset == preset
                    row(
                        title = preset.displayName,
                        subtitle = preset.description,
                        onClick = if (isEnabled) ({ clarity.setPreset(preset) }) else null,
                        trailing = if (isSelected) {
                            { Icon(Icons.Filled.Check, contentDescription = "Selected", tint = c.accent, modifier = Modifier.padding(start = Echo.spacing.s2)) }
                        } else null,
                    )
                }
            }

            EchoGroupSection(header = "Effect strength", footer = "Blend between original audio and studio-enhanced clarity") {
                custom {
                    SliderRow("Strength", "${(wetDry * 100).toInt()}%", wetDry, 0f..1f, isEnabled) { clarity.setWetDry(it) }
                }
            }

            EchoGroupSection(header = "Steady volume leveling", footer = String.format(Locale.US, "Measured %.1f LUFS", measuredLufs)) {
                custom {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Echo.spacing.s4),
                        horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = c.accent)
                        LoudnessMode.entries.forEach { mode ->
                            EchoChip(mode.displayName, loudnessMode == mode, { normalizer.setMode(mode) })
                        }
                    }
                }
                custom {
                    SliderRow("Gain", String.format(Locale.US, "%+.1f dB", loudnessPreamp), loudnessPreamp, -12f..12f, true, centered = true) { normalizer.setPreampDb(it) }
                }
            }

            EchoGroupSection(header = "Karaoke") {
                custom {
                    SliderRow(
                        "Vocals",
                        if (karaokeVocalVol >= 0.99f) "Original" else "${(karaokeVocalVol * 100).toInt()}%",
                        karaokeVocalVol,
                        0f..1f,
                        true,
                    ) { DspPreferences.setKaraokeVocalVolume(it) }
                }
            }
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    centered: Boolean = false,
    onValueChange: (Float) -> Unit,
) {
    val c = Echo.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = Echo.spacing.s4), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Echo.type.subhead, color = c.textPrimary, maxLines = 1, modifier = Modifier.width(Echo.spacing.s9 + Echo.spacing.s2))
        EchoSlider(value, onValueChange, range, Modifier.weight(1f), enabled = enabled, centered = centered)
        Text(valueText, style = Echo.type.footnote.tabular(), color = c.textSecondary, maxLines = 1, modifier = Modifier.width(Echo.spacing.s10 + Echo.spacing.s2))
    }
}

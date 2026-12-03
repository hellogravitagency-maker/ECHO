package com.spotify.clone.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import com.spotify.clone.core.designsystem.Echo
import java.util.Locale
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoActionPair
import com.spotify.clone.core.designsystem.EchoAlert
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.tabular
import com.spotify.clone.core.player.dsp.AdvancedEqualizer

@Composable
fun AdvancedEqualizerSheet(
    onDismiss: () -> Unit,
    equalizer: AdvancedEqualizer? = null
) {
    val context = LocalContext.current
    val eq = remember(equalizer) { equalizer ?: AdvancedEqualizer(context) }
    val c = Echo.colors

    val isEnabled by eq.enabled.collectAsState()
    val selectedPreset by eq.selectedPreset.collectAsState()
    val bands by eq.bands.collectAsState()
    val customPresets by eq.customPresets.collectAsState()

    var showSaveDialog by remember { mutableStateOf(false) }
    var newPresetName by remember { mutableStateOf("") }

    val allPresets = remember(customPresets) { AdvancedEqualizer.BUILT_IN_PRESETS + customPresets }
    val selectedCustom = allPresets.firstOrNull { it.name == selectedPreset && it.isCustom }

    EchoSheet(onDismiss = onDismiss, title = "15-Band Graphic EQ") {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)) {
            EchoGroupSection(footer = "Fine-grained tone control, 25 Hz to 16 kHz") {
                switchRow(title = "Equalizer", checked = isEnabled, onCheckedChange = { eq.setEnabled(it) })
            }

            val lineColor = if (isEnabled) c.accent else c.textTertiary
            val gridColor = c.separator
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(Echo.spacing.s10 + Echo.spacing.s5 + Echo.spacing.s4)
                    .clip(Echo.shapes.squircle(Echo.radius.r16))
                    .background(c.fill)
                    .padding(horizontal = Echo.spacing.s3, vertical = Echo.spacing.s2)
            ) {
                val midY = size.height / 2f
                drawLine(gridColor, Offset(0f, midY), Offset(size.width, midY), strokeWidth = 1.5f)
                if (bands.size >= 2) {
                    val stepX = size.width / (bands.size - 1)
                    val path = Path()
                    bands.forEachIndexed { idx, db ->
                        val x = idx * stepX
                        val y = ((0.5f - db / (AdvancedEqualizer.MAX_GAIN_DB * 2f)) * size.height).coerceIn(4f, size.height - 4f)
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        drawCircle(lineColor, radius = 4.5f, center = Offset(x, y))
                    }
                    drawPath(path, lineColor, style = Stroke(width = 3.5f, cap = StrokeCap.Round))
                }
            }

            Text("Presets (${allPresets.size})", style = Echo.type.footnote.tabular(), color = c.textSecondary)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                allPresets.forEach { preset ->
                    EchoChip(preset.name, selectedPreset == preset.name && isEnabled, { if (isEnabled) eq.applyPreset(preset.name) })
                }
            }
            if (selectedCustom != null) {
                EchoButton(
                    "Delete \"${selectedCustom.name}\"",
                    { eq.deleteCustomPreset(selectedCustom.name) },
                    style = EchoButtonStyle.Destructive,
                    size = EchoButtonSize.Compact,
                    leadingIcon = Icons.Filled.DeleteOutline,
                )
            }

            EchoActionPair(
                EchoAction("Save Preset", { showSaveDialog = true }, Icons.Filled.Add),
                EchoAction("Reset", { eq.reset() }, Icons.Filled.RestartAlt),
            )

            EchoGroupSection(header = "Bands") {
                AdvancedEqualizer.ISO_LABELS.forEachIndexed { index, label ->
                    custom {
                        val level = bands.getOrElse(index) { 0f }
                        Row(Modifier.fillMaxWidth().padding(horizontal = Echo.spacing.s4), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "$label Hz",
                                style = Echo.type.footnote.tabular(),
                                color = if (isEnabled) c.textPrimary else c.textSecondary,
                                maxLines = 1,
                                modifier = Modifier.width(Echo.spacing.s10),
                            )
                            EchoSlider(
                                value = level,
                                onValueChange = { eq.setBandGain(index, it) },
                                valueRange = AdvancedEqualizer.MIN_GAIN_DB..AdvancedEqualizer.MAX_GAIN_DB,
                                enabled = isEnabled,
                                centered = true,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                String.format(Locale.US, "%+.1f dB", level),
                                style = Echo.type.footnote.tabular(),
                                color = c.textSecondary,
                                maxLines = 1,
                                modifier = Modifier.width(Echo.spacing.s10 + Echo.spacing.s2),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        EchoAlert(
            onDismiss = { showSaveDialog = false },
            title = "Save Custom EQ Preset",
            confirmLabel = "Save",
            onConfirm = {
                if (eq.saveCustomPreset(newPresetName)) {
                    newPresetName = ""
                    showSaveDialog = false
                }
            },
        ) {
            EchoTextField(newPresetName, { newPresetName = it }, "Preset name", Modifier.padding(top = Echo.spacing.s3))
        }
    }
}

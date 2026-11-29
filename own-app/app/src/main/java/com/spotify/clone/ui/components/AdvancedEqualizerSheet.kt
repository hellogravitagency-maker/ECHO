package com.spotify.clone.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.player.dsp.AdvancedEqualizer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvancedEqualizerSheet(
    onDismiss: () -> Unit,
    equalizer: AdvancedEqualizer? = null
) {
    val context = LocalContext.current
    val eq = remember(equalizer) { equalizer ?: AdvancedEqualizer(context) }

    val isEnabled by eq.enabled.collectAsState()
    val selectedPreset by eq.selectedPreset.collectAsState()
    val bands by eq.bands.collectAsState()
    val customPresets by eq.customPresets.collectAsState()
    val currentTheme by ThemeManager.currentTheme.collectAsState()

    val colors = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var showSaveDialog by remember { mutableStateOf(false) }
    var newPresetName by remember { mutableStateOf("") }

    val allPresets = remember(customPresets) {
        AdvancedEqualizer.BUILT_IN_PRESETS + customPresets
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = EchoRadius.xl, topEnd = EchoRadius.xl),
        containerColor = colors.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.GraphicEq,
                        contentDescription = "15-Band Equalizer",
                        tint = if (isEnabled) currentTheme.primaryColor else colors.onSurfaceVariant,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "15-Band Graphic EQ",
                            color = colors.onSurface,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Fine-grained tone control (25 Hz – 16 kHz)",
                            color = colors.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { showSaveDialog = true }) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Save Preset",
                            tint = colors.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { eq.reset() }) {
                        Icon(
                            imageVector = Icons.Filled.RestartAlt,
                            contentDescription = "Reset EQ",
                            tint = colors.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = isEnabled,
                        onCheckedChange = { eq.setEnabled(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.onPrimary,
                            checkedTrackColor = currentTheme.primaryColor,
                            uncheckedThumbColor = colors.onSurfaceVariant,
                            uncheckedTrackColor = colors.surfaceContainerHigh
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            val accentColor = if (isEnabled) currentTheme.primaryColor else colors.onSurfaceVariant
            val gridColor = colors.outlineVariant.copy(alpha = 0.4f)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceContainer)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                val midY = size.height / 2f
                drawLine(
                    color = gridColor,
                    start = Offset(0f, midY),
                    end = Offset(size.width, midY),
                    strokeWidth = 1.5f
                )
                if (bands.size >= 2) {
                    val stepX = size.width / (bands.size - 1)
                    val path = Path()
                    bands.forEachIndexed { idx, db ->
                        val x = idx * stepX
                        val normY = 0.5f - (db / (AdvancedEqualizer.MAX_GAIN_DB * 2f))
                        val y = (normY * size.height).coerceIn(4f, size.height - 4f)
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        drawCircle(color = accentColor, radius = 4.5f, center = Offset(x, y))
                    }
                    drawPath(
                        path = path,
                        color = accentColor,
                        style = Stroke(width = 3.5f, cap = StrokeCap.Round)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Presets (${allPresets.size})",
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge.tabularFigures()
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                allPresets.forEach { preset ->
                    val isSelected = selectedPreset == preset.name
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (isSelected && isEnabled) currentTheme.primaryColor
                                else colors.surfaceContainerHigh
                            )
                            .clickable(enabled = isEnabled) { eq.applyPreset(preset.name) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = preset.name,
                            color = if (isSelected && isEnabled) colors.onPrimary else colors.onSurface,
                            fontSize = 12.5.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                        if (preset.isCustom) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "Delete preset",
                                tint = if (isSelected && isEnabled) colors.onPrimary else colors.onSurfaceVariant,
                                modifier = Modifier
                                    .size(15.dp)
                                    .clickable { eq.deleteCustomPreset(preset.name) }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            AdvancedEqualizer.ISO_LABELS.forEachIndexed { index, label ->
                val level = bands.getOrElse(index) { 0f }
                val dbText = String.format("%+.1f dB", level)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$label Hz",
                        color = if (isEnabled) colors.onSurface else colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium.tabularFigures(),
                        modifier = Modifier.width(60.dp)
                    )
                    Slider(
                        value = level,
                        onValueChange = { eq.setBandGain(index, it) },
                        valueRange = AdvancedEqualizer.MIN_GAIN_DB..AdvancedEqualizer.MAX_GAIN_DB,
                        enabled = isEnabled,
                        colors = SliderDefaults.colors(
                            thumbColor = if (isEnabled) currentTheme.primaryColor else colors.onSurfaceVariant,
                            activeTrackColor = if (isEnabled) currentTheme.primaryColor else colors.onSurfaceVariant,
                            inactiveTrackColor = colors.surfaceContainerHigh
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = dbText,
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium.tabularFigures(),
                        modifier = Modifier.width(56.dp)
                    )
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save Custom EQ Preset") },
            text = {
                OutlinedTextField(
                    value = newPresetName,
                    onValueChange = { newPresetName = it },
                    label = { Text("Preset name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (eq.saveCustomPreset(newPresetName)) {
                            newPresetName = ""
                            showSaveDialog = false
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

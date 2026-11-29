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
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.player.dsp.AutoEqManager
import com.spotify.clone.core.player.dsp.FilterType
import com.spotify.clone.core.player.dsp.ParametricBand
import com.spotify.clone.core.player.dsp.ParametricEqualizer
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParametricEqSheet(
    onDismiss: () -> Unit,
    parametricEqualizer: ParametricEqualizer? = null,
    autoEqManager: AutoEqManager? = null
) {
    val context = LocalContext.current
    val eq = remember(parametricEqualizer) { parametricEqualizer ?: ParametricEqualizer() }
    val autoEq = remember(autoEqManager, eq) { autoEqManager ?: AutoEqManager(context, eq) }

    val isEnabled by eq.enabled.collectAsState()
    val preampDb by eq.preampDb.collectAsState()
    val bands by eq.bands.collectAsState()
    val autoEqEnabled by autoEq.enabled.collectAsState()
    val connectedDevice by autoEq.connectedDeviceName.collectAsState()
    val activeProfile by autoEq.activeProfile.collectAsState()
    val availableProfiles by autoEq.availableProfiles.collectAsState()
    val currentTheme by ThemeManager.currentTheme.collectAsState()

    val colors = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedBandIndex by remember { mutableIntStateOf(0) }
    val safeIndex = selectedBandIndex.coerceIn(0, (bands.size - 1).coerceAtLeast(0))
    val activeBand = bands.getOrNull(safeIndex)

    val curveFrequencies = remember {
        FloatArray(64) { idx ->
            val t = idx / 63.0
            (20.0 * 1000.0.pow(t)).toFloat()
        }
    }
    val responseDb = remember(bands, preampDb) {
        eq.computeFrequencyResponse(curveFrequencies)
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
                        imageVector = Icons.Filled.Tune,
                        contentDescription = "Parametric EQ",
                        tint = if (isEnabled) currentTheme.primaryColor else colors.onSurfaceVariant,
                        modifier = Modifier.size(25.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Parametric EQ & Headphones",
                            color = colors.onSurface,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Up to ${ParametricEqualizer.MAX_BANDS} custom tone filters",
                            color = colors.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { eq.resetBands() }) {
                        Icon(
                            imageVector = Icons.Filled.RestartAlt,
                            contentDescription = "Reset Parametric EQ",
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

            Spacer(modifier = Modifier.height(12.dp))

            // Headphone AutoEQ Profile Section upfront (most useful for listeners)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceContainerHigh.copy(alpha = 0.7f))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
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
                            imageVector = Icons.Filled.Headphones,
                            contentDescription = "Headphone Tuning",
                            tint = currentTheme.primaryColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Headphone Auto-Tuning",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface
                            )
                            Text(
                                text = "Output: $connectedDevice",
                                fontSize = 11.5.sp,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = autoEqEnabled,
                        onCheckedChange = { autoEq.setEnabled(it) }
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    availableProfiles.forEach { profile ->
                        val selected = activeProfile?.id == profile.id
                        FilterChip(
                            selected = selected,
                            onClick = { autoEq.selectProfileForCurrentDevice(profile.id) },
                            label = { Text(profile.name, fontSize = 11.5.sp) }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            val curveColor = if (isEnabled) currentTheme.primaryColor else colors.onSurfaceVariant
            val gridColor = colors.outlineVariant.copy(alpha = 0.45f)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(106.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceContainer)
                    .padding(12.dp)
            ) {
                val midY = size.height / 2f
                drawLine(gridColor, Offset(0f, midY), Offset(size.width, midY), strokeWidth = 1.5f)
                val path = Path()
                responseDb.forEachIndexed { idx, db ->
                    val x = (idx / (responseDb.size - 1).coerceAtLeast(1).toFloat()) * size.width
                    val y = ((0.5f - (db / 30f)) * size.height).coerceIn(4f, size.height - 4f)
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color = curveColor, style = Stroke(width = 3.5f, cap = StrokeCap.Round))
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Preamp",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    modifier = Modifier.width(68.dp)
                )
                Slider(
                    value = preampDb,
                    onValueChange = { eq.setPreampDb(it) },
                    valueRange = -12f..12f,
                    enabled = isEnabled,
                    colors = SliderDefaults.colors(
                        thumbColor = currentTheme.primaryColor,
                        activeTrackColor = currentTheme.primaryColor
                    ),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = String.format("%+.1f dB", preampDb),
                    style = MaterialTheme.typography.labelMedium.tabularFigures(),
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.width(58.dp)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                bands.forEachIndexed { idx, band ->
                    val selected = idx == safeIndex
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (selected) currentTheme.primaryColor else colors.surfaceContainerHigh
                            )
                            .clickable { selectedBandIndex = idx }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = "B${idx + 1} (${band.frequencyHz.toInt()}Hz)",
                            color = if (selected) colors.onPrimary else colors.onSurface,
                            style = MaterialTheme.typography.labelMedium.tabularFigures().copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        )
                    }
                }
                if (bands.size < ParametricEqualizer.MAX_BANDS) {
                    IconButton(
                        onClick = {
                            if (eq.addBand(ParametricBand())) {
                                selectedBandIndex = bands.size
                            }
                        }
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Add Band", tint = currentTheme.primaryColor)
                    }
                }
            }

            if (activeBand != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.surfaceContainer)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Band ${safeIndex + 1} Settings",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface
                        )
                        if (bands.size > 1) {
                            IconButton(
                                onClick = {
                                    eq.removeBand(activeBand.id)
                                    selectedBandIndex = (safeIndex - 1).coerceAtLeast(0)
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = "Remove Band",
                                    tint = colors.error
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterType.entries.forEach { type ->
                            FilterChip(
                                selected = activeBand.type == type,
                                onClick = { eq.updateBand(activeBand.copy(type = type)) },
                                label = { Text(type.displayName, fontSize = 11.5.sp) }
                            )
                        }
                    }

                    val logMin = ln(20.0)
                    val logMax = ln(20_000.0)
                    val freqNorm = ((ln(activeBand.frequencyHz.toDouble()) - logMin) / (logMax - logMin))
                        .toFloat().coerceIn(0f, 1f)

                    ParamSliderRow(
                        label = "Freq",
                        valueText = "${activeBand.frequencyHz.toInt()} Hz",
                        value = freqNorm,
                        range = 0f..1f,
                        enabled = isEnabled,
                        accent = currentTheme.primaryColor
                    ) { norm ->
                        val hz = exp(logMin + norm * (logMax - logMin)).toFloat()
                        eq.updateBand(activeBand.copy(frequencyHz = hz))
                    }

                    if (activeBand.type != FilterType.LOW_PASS && activeBand.type != FilterType.HIGH_PASS) {
                        ParamSliderRow(
                            label = "Gain",
                            valueText = String.format("%+.1f dB", activeBand.gainDb),
                            value = activeBand.gainDb,
                            range = -12f..12f,
                            enabled = isEnabled,
                            accent = currentTheme.primaryColor
                        ) { gain ->
                            eq.updateBand(activeBand.copy(gainDb = gain))
                        }
                    }

                    ParamSliderRow(
                        label = "Width",
                        valueText = String.format("%.2f", activeBand.q),
                        value = activeBand.q,
                        range = 0.1f..10f,
                        enabled = isEnabled,
                        accent = currentTheme.primaryColor
                    ) { qVal ->
                        eq.updateBand(activeBand.copy(q = qVal))
                    }
                }
            }
        }
    }
}

@Composable
private fun ParamSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    accent: Color,
    onValueChange: (Float) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = colors.onSurface,
            modifier = Modifier.width(48.dp)
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent
            ),
            modifier = Modifier.weight(1f)
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelMedium.tabularFigures(),
            color = colors.onSurfaceVariant,
            modifier = Modifier.width(66.dp)
        )
    }
}

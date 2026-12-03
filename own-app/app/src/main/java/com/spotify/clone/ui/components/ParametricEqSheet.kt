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
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.util.UnstableApi
import com.spotify.clone.core.designsystem.Echo
import java.util.Locale
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoActionPair
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.tabular
import com.spotify.clone.core.player.dsp.AutoEqManager
import com.spotify.clone.core.player.dsp.FilterType
import com.spotify.clone.core.player.dsp.ParametricBand
import com.spotify.clone.core.player.dsp.ParametricEqualizer
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun ParametricEqSheet(
    onDismiss: () -> Unit,
    parametricEqualizer: ParametricEqualizer? = null,
    autoEqManager: AutoEqManager? = null
) {
    val context = LocalContext.current
    val c = Echo.colors
    val eq = remember(parametricEqualizer) { parametricEqualizer ?: ParametricEqualizer() }
    val autoEq = remember(autoEqManager, eq) { autoEqManager ?: AutoEqManager(context, eq) }

    val isEnabled by eq.enabled.collectAsState()
    val preampDb by eq.preampDb.collectAsState()
    val bands by eq.bands.collectAsState()
    val autoEqEnabled by autoEq.enabled.collectAsState()
    val connectedDevice by autoEq.connectedDeviceName.collectAsState()
    val activeProfile by autoEq.activeProfile.collectAsState()
    val availableProfiles by autoEq.availableProfiles.collectAsState()

    var selectedBandIndex by remember { mutableIntStateOf(0) }
    val safeIndex = selectedBandIndex.coerceIn(0, (bands.size - 1).coerceAtLeast(0))
    val activeBand = bands.getOrNull(safeIndex)

    val curveFrequencies = remember { FloatArray(64) { idx -> (20.0 * 1000.0.pow(idx / 63.0)).toFloat() } }
    val responseDb = remember(bands, preampDb) { eq.computeFrequencyResponse(curveFrequencies) }

    EchoSheet(onDismiss = onDismiss, title = "Parametric EQ") {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)) {
            EchoGroupSection(footer = "Up to ${ParametricEqualizer.MAX_BANDS} custom tone filters") {
                switchRow(title = "Parametric EQ", checked = isEnabled, onCheckedChange = { eq.setEnabled(it) })
            }

            EchoGroupSection(footer = "Output: $connectedDevice") {
                switchRow(Icons.Filled.Headphones, "Headphone Auto-Tuning", checked = autoEqEnabled, onCheckedChange = { autoEq.setEnabled(it) })
            }
            if (availableProfiles.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                    availableProfiles.forEach { profile ->
                        EchoChip(profile.name, activeProfile?.id == profile.id, { autoEq.selectProfileForCurrentDevice(profile.id) })
                    }
                }
            }

            val curveColor = if (isEnabled) c.accent else c.textTertiary
            val gridColor = c.separator
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(Echo.spacing.s10 + Echo.spacing.s7 + Echo.spacing.s3)
                    .clip(Echo.shapes.squircle(Echo.radius.r16))
                    .background(c.fill)
                    .padding(Echo.spacing.s3)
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

            EchoGroupSection {
                custom {
                    ParamSliderRow("Preamp", String.format(Locale.US, "%+.1f dB", preampDb), preampDb, -12f..12f, isEnabled, centered = true) { eq.setPreampDb(it) }
                }
            }

            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                bands.forEachIndexed { idx, band ->
                    EchoChip("B${idx + 1} · ${band.frequencyHz.toInt()} Hz", idx == safeIndex, { selectedBandIndex = idx })
                }
                if (bands.size < ParametricEqualizer.MAX_BANDS) {
                    EchoIconButton(Icons.Filled.Add, "Add band", { if (eq.addBand(ParametricBand())) selectedBandIndex = bands.size }, tint = c.accent)
                }
            }

            if (activeBand != null) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                    FilterType.entries.forEach { type ->
                        EchoChip(type.displayName, activeBand.type == type, { eq.updateBand(activeBand.copy(type = type)) })
                    }
                }

                val logMin = ln(20.0)
                val logMax = ln(20_000.0)
                val freqNorm = ((ln(activeBand.frequencyHz.toDouble()) - logMin) / (logMax - logMin)).toFloat().coerceIn(0f, 1f)

                EchoGroupSection(header = "Band ${safeIndex + 1} settings") {
                    custom {
                        ParamSliderRow("Freq", "${activeBand.frequencyHz.toInt()} Hz", freqNorm, 0f..1f, isEnabled) { norm ->
                            eq.updateBand(activeBand.copy(frequencyHz = exp(logMin + norm * (logMax - logMin)).toFloat()))
                        }
                    }
                    if (activeBand.type != FilterType.LOW_PASS && activeBand.type != FilterType.HIGH_PASS) {
                        custom {
                            ParamSliderRow("Gain", String.format(Locale.US, "%+.1f dB", activeBand.gainDb), activeBand.gainDb, -12f..12f, isEnabled, centered = true) { gain ->
                                eq.updateBand(activeBand.copy(gainDb = gain))
                            }
                        }
                    }
                    custom {
                        ParamSliderRow("Width", String.format(Locale.US, "%.2f", activeBand.q), activeBand.q, 0.1f..10f, isEnabled) { qVal ->
                            eq.updateBand(activeBand.copy(q = qVal))
                        }
                    }
                }
            }

            EchoActionPair(
                EchoAction("Reset", { eq.resetBands() }),
                EchoAction("Remove Band", {
                    if (activeBand != null && bands.size > 1) {
                        eq.removeBand(activeBand.id)
                        selectedBandIndex = (safeIndex - 1).coerceAtLeast(0)
                    }
                }, Icons.Filled.DeleteOutline),
            )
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
    centered: Boolean = false,
    onValueChange: (Float) -> Unit
) {
    val c = Echo.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = Echo.spacing.s4), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Echo.type.subhead, color = c.textPrimary, maxLines = 1, modifier = Modifier.width(Echo.spacing.s9 + Echo.spacing.s2))
        EchoSlider(value, onValueChange, range, Modifier.weight(1f), enabled = enabled, centered = centered)
        Text(valueText, style = Echo.type.footnote.tabular(), color = c.textSecondary, maxLines = 1, modifier = Modifier.width(Echo.spacing.s10 + Echo.spacing.s2))
    }
}

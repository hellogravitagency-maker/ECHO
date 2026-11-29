package com.spotify.clone.ui.components

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.EchoTonalIconBadge
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.tabularFigures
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

/**
 * Unified Sound & Audio Sheet with Progressive Disclosure:
 * - Simple presets, Auto-Match, Seamless Crossfade, and 5-band sliders upfront
 * - "Pro Studio Tuning" expandable section one level deeper for 15-Band EQ, Parametric/AutoEQ, Clarity & Signal Path
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerBottomSheet(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val currentTheme by ThemeManager.currentTheme.collectAsState()
    val colors = MaterialTheme.colorScheme

    val screenBg = colors.surfaceContainerLow
    val textPrimary = colors.onSurface
    val textSecondary = colors.onSurfaceVariant
    val chipInactiveBg = colors.surfaceContainerHigh
    val onAccent = colors.onPrimary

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

    var showProStudio by remember { mutableStateOf(false) }
    var showAdvancedEq by remember { mutableStateOf(false) }
    var showParametricEq by remember { mutableStateOf(false) }
    var showClarity by remember { mutableStateOf(false) }
    var showSignalPath by remember { mutableStateOf(false) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = EchoRadius.xl, topEnd = EchoRadius.xl),
        containerColor = screenBg
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    EchoTonalIconBadge(
                        icon = Icons.Filled.GraphicEq,
                        size = 42.dp,
                        iconSize = 22.dp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Sound & Audio",
                            color = textPrimary,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = if (isEqEnabled) "Preset: $selectedPresetName" else "Sound tuning paused",
                            color = textSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                Switch(
                    checked = isEqEnabled,
                    onCheckedChange = { enabled ->
                        isEqEnabled = enabled
                        prefs.edit().putBoolean("eq_enabled", enabled).apply()
                        SettingsManager.notifyEqualizerChanged()
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = onAccent,
                        checkedTrackColor = currentTheme.primaryColor,
                        uncheckedThumbColor = textSecondary,
                        uncheckedTrackColor = chipInactiveBg
                    )
                )
            }

            // Simple Everyday Toggles
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(EchoRadius.lg))
                    .background(chipInactiveBg.copy(alpha = 0.65f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Match Sound to Genre",
                            color = textPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Automatically picks the best sound profile per song",
                            color = textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = autoGenreEq,
                        onCheckedChange = {
                            SettingsManager.setAutoGenreEq(it)
                            SettingsManager.notifyEqualizerChanged()
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = onAccent,
                            checkedTrackColor = currentTheme.primaryColor,
                            uncheckedThumbColor = textSecondary,
                            uncheckedTrackColor = colors.surfaceContainer
                        )
                    )
                }

                HorizontalDivider(
                    color = colors.outlineVariant.copy(alpha = 0.35f),
                    thickness = 0.6.dp,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Smooth Song Transitions",
                            color = textPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Beat-matched crossfade between tracks",
                            color = textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = autoMixEnabled,
                        onCheckedChange = { AutoMixPreferences.setEnabled(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = onAccent,
                            checkedTrackColor = currentTheme.primaryColor,
                            uncheckedThumbColor = textSecondary,
                            uncheckedTrackColor = colors.surfaceContainer
                        )
                    )
                }
            }

            // Simple Presets
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "SOUND PRESETS",
                    color = textSecondary,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EQ_PRESETS.forEach { preset ->
                        val isSelected = selectedPresetName == preset.name
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(
                                    if (isSelected && isEqEnabled) currentTheme.primaryColor
                                    else chipInactiveBg
                                )
                                .clickable(enabled = isEqEnabled) {
                                    if (autoGenreEq) {
                                        SettingsManager.setAutoGenreEq(false)
                                    }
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
                                }
                                .padding(horizontal = 14.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = preset.name,
                                color = if (isSelected && isEqEnabled) onAccent else textPrimary,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // 5-Band Sliders
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(EchoRadius.lg))
                    .background(chipInactiveBg.copy(alpha = 0.45f))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "TONE BALANCE",
                    color = textSecondary,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                )
                Spacer(modifier = Modifier.height(4.dp))

                FREQ_LABELS.forEachIndexed { index, freqLabel ->
                    val level = bandLevels.getOrElse(index) { 0f }
                    val friendly = FRIENDLY_BAND_NAMES.getOrElse(index) { freqLabel }
                    val displayDb = when {
                        level > 0.4f -> "+${level.toInt()} dB"
                        level < -0.4f -> "${level.toInt()} dB"
                        else -> "0 dB"
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.width(72.dp)) {
                            Text(
                                text = friendly,
                                color = if (isEqEnabled) textPrimary else textSecondary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = freqLabel,
                                color = textSecondary,
                                fontSize = 10.5.sp
                            )
                        }

                        Slider(
                            value = level,
                            onValueChange = { newLevel ->
                                if (autoGenreEq) {
                                    SettingsManager.setAutoGenreEq(false)
                                }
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
                            colors = SliderDefaults.colors(
                                thumbColor = if (isEqEnabled) currentTheme.primaryColor else textSecondary,
                                activeTrackColor = if (isEqEnabled) currentTheme.primaryColor else textSecondary,
                                inactiveTrackColor = colors.surfaceContainer
                            ),
                            modifier = Modifier.weight(1f)
                        )

                        Text(
                            text = displayDb,
                            color = if (isEqEnabled) textSecondary else textSecondary.copy(alpha = 0.6f),
                            style = MaterialTheme.typography.labelMedium.tabularFigures(),
                            modifier = Modifier.width(48.dp)
                        )
                    }
                }
            }

            // Progressive Disclosure: Pro Studio Tuning tucked 1 level deeper
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(EchoRadius.lg))
                    .background(chipInactiveBg.copy(alpha = 0.65f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showProStudio = !showProStudio }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Pro Studio Tuning",
                            color = textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "15-band EQ, headphone AutoEQ, clarity, and signal path",
                            color = textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Icon(
                        imageVector = if (showProStudio) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (showProStudio) "Collapse" else "Expand",
                        tint = textSecondary
                    )
                }

                AnimatedVisibility(visible = showProStudio) {
                    Column {
                        ProStudioRow(
                            icon = Icons.Rounded.Equalizer,
                            title = "15-Band Graphic EQ",
                            subtitle = "Fine-tune 15 frequencies with custom presets",
                            onClick = { showAdvancedEq = true }
                        )
                        HorizontalDivider(
                            color = colors.outlineVariant.copy(alpha = 0.3f),
                            thickness = 0.6.dp,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        ProStudioRow(
                            icon = Icons.Rounded.Tune,
                            title = "Parametric EQ & Headphones",
                            subtitle = "Tailor sound for your headphone model",
                            onClick = { showParametricEq = true }
                        )
                        HorizontalDivider(
                            color = colors.outlineVariant.copy(alpha = 0.3f),
                            thickness = 0.6.dp,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        ProStudioRow(
                            icon = Icons.Rounded.AutoAwesome,
                            title = "Clarity & Volume Leveling",
                            subtitle = "Enhance detail and keep track volume consistent",
                            onClick = { showClarity = true }
                        )
                        HorizontalDivider(
                            color = colors.outlineVariant.copy(alpha = 0.3f),
                            thickness = 0.6.dp,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        ProStudioRow(
                            icon = Icons.Rounded.HighQuality,
                            title = "How Audio Is Processed",
                            subtitle = "Inspect your live audio output stages",
                            onClick = { showSignalPath = true }
                        )
                    }
                }
            }
        }
    }

    if (showAdvancedEq) {
        AdvancedEqualizerSheet(onDismiss = { showAdvancedEq = false })
    }
    if (showParametricEq) {
        ParametricEqSheet(onDismiss = { showParametricEq = false })
    }
    if (showClarity) {
        ClaritySheet(onDismiss = { showClarity = false })
    }
    if (showSignalPath) {
        SignalPathDialog(onDismiss = { showSignalPath = false })
    }
}

@Composable
private fun ProStudioRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                color = colors.onSurfaceVariant,
                fontSize = 11.5.sp
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = colors.onSurfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.size(18.dp)
        )
    }
}

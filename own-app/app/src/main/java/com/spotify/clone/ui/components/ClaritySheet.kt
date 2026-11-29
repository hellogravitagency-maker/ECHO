package com.spotify.clone.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.player.dsp.ClarityPreset
import com.spotify.clone.core.player.dsp.ClarityProcessor
import com.spotify.clone.core.player.dsp.DspPreferences
import com.spotify.clone.core.player.dsp.LoudnessMode
import com.spotify.clone.core.player.dsp.LoudnessNormalizer

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClaritySheet(
    onDismiss: () -> Unit,
    clarityProcessor: ClarityProcessor? = null,
    loudnessNormalizer: LoudnessNormalizer? = null
) {
    val clarity = remember(clarityProcessor) { clarityProcessor ?: ClarityProcessor() }
    val normalizer = remember(loudnessNormalizer) { loudnessNormalizer ?: LoudnessNormalizer() }

    val isEnabled by clarity.enabled.collectAsState()
    val selectedPreset by clarity.preset.collectAsState()
    val wetDry by clarity.wetDry.collectAsState()

    val loudnessMode by normalizer.mode.collectAsState()
    val loudnessPreamp by normalizer.preampDb.collectAsState()
    val measuredLufs by normalizer.measuredLufs.collectAsState()
    val currentTheme by ThemeManager.currentTheme.collectAsState()

    val colors = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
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
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = "Clarity & Loudness",
                        tint = if (isEnabled) currentTheme.primaryColor else colors.onSurfaceVariant,
                        modifier = Modifier.size(25.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Clarity & Volume Leveling",
                            color = colors.onSurface,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Crisper vocals, balanced bass, and steady volume",
                            color = colors.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                }
                Switch(
                    checked = isEnabled,
                    onCheckedChange = { clarity.setEnabled(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colors.onPrimary,
                        checkedTrackColor = currentTheme.primaryColor,
                        uncheckedThumbColor = colors.onSurfaceVariant,
                        uncheckedTrackColor = colors.surfaceContainerHigh
                    )
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "CLARITY PROFILE",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    ),
                    color = colors.onSurfaceVariant
                )
                ClarityPreset.entries.forEach { preset ->
                    val isSelected = selectedPreset == preset
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (isSelected && isEnabled) currentTheme.primaryColor.copy(alpha = 0.16f)
                                else colors.surfaceContainer
                            )
                            .clickable(enabled = isEnabled) { clarity.setPreset(preset) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = preset.displayName,
                                fontSize = 14.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                color = if (isSelected && isEnabled) currentTheme.primaryColor else colors.onSurface
                            )
                            Text(
                                text = preset.description,
                                fontSize = 11.5.sp,
                                color = colors.onSurfaceVariant
                            )
                        }
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(currentTheme.primaryColor)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "ACTIVE",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onPrimary
                                )
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceContainer)
                    .padding(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Effect Strength",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )
                    Text(
                        text = "${(wetDry * 100).toInt()}%",
                        style = MaterialTheme.typography.labelLarge.tabularFigures().copy(fontWeight = FontWeight.Bold),
                        color = currentTheme.primaryColor
                    )
                }
                Slider(
                    value = wetDry,
                    onValueChange = { clarity.setWetDry(it) },
                    valueRange = 0f..1f,
                    enabled = isEnabled,
                    colors = SliderDefaults.colors(
                        thumbColor = currentTheme.primaryColor,
                        activeTrackColor = currentTheme.primaryColor
                    )
                )
                Text(
                    text = "Blend between original audio and studio-enhanced clarity",
                    fontSize = 11.5.sp,
                    color = colors.onSurfaceVariant
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceContainerHigh.copy(alpha = 0.65f))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.VolumeUp,
                            contentDescription = "Volume Leveling",
                            tint = currentTheme.primaryColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Steady Volume Leveling",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface
                        )
                    }
                    Text(
                        text = String.format("%.1f LUFS", measuredLufs),
                        style = MaterialTheme.typography.labelSmall.tabularFigures(),
                        color = colors.onSurfaceVariant
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LoudnessMode.entries.forEach { mode ->
                        FilterChip(
                            selected = loudnessMode == mode,
                            onClick = { normalizer.setMode(mode) },
                            label = { Text(mode.displayName, fontSize = 11.5.sp) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Gain",
                        fontSize = 12.5.sp,
                        color = colors.onSurface,
                        modifier = Modifier.width(52.dp)
                    )
                    Slider(
                        value = loudnessPreamp,
                        onValueChange = { normalizer.setPreampDb(it) },
                        valueRange = -12f..12f,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = String.format("%+.1f dB", loudnessPreamp),
                        style = MaterialTheme.typography.labelMedium.tabularFigures(),
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.width(56.dp)
                    )
                }
            }

            val karaokeVocalVol by DspPreferences.karaokeVocalVolume.collectAsState()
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
                        text = "Karaoke Vocal Level",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )
                    Text(
                        text = if (karaokeVocalVol >= 0.99f) "Original (100%)" else "${(karaokeVocalVol * 100).toInt()}% Vocals",
                        style = MaterialTheme.typography.labelMedium.tabularFigures().copy(fontWeight = FontWeight.Bold),
                        color = currentTheme.primaryColor
                    )
                }
                Slider(
                    value = karaokeVocalVol,
                    onValueChange = { DspPreferences.setKaraokeVocalVolume(it) },
                    valueRange = 0f..1f
                )
            }
        }
    }
}

package com.spotify.clone.ui.settings

import android.app.Activity
import android.app.LocaleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.LocaleList
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.Copyright
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.spotify.clone.BuildConfig
import com.spotify.clone.core.data.backup.BackupRepository
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoAccent
import com.spotify.clone.core.designsystem.EchoAlert
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoGroupScope
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoSegmented
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.EchoSheetDetent
import com.spotify.clone.core.designsystem.EchoSpacing
import com.spotify.clone.core.designsystem.HslColorPicker
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.echoContrastOn
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.download.DownloadFolderStructure
import com.spotify.clone.core.download.DownloadQuality
import com.spotify.clone.core.download.TrackDownloadManager
import com.spotify.clone.core.legal.GravitLegalCatalog
import com.spotify.clone.core.legal.LegalDocumentTab
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.player.automix.AutoMixMode
import com.spotify.clone.core.player.automix.AutoMixPreferences
import com.spotify.clone.core.player.dsp.DspPreferences
import com.spotify.clone.core.player.haptics.HapticIntensity
import com.spotify.clone.core.player.haptics.HapticMode
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.settings.NavBarStyle
import com.spotify.clone.core.settings.SettingsManager
import com.spotify.clone.core.social.discord.DiscordPresenceManager
import com.spotify.clone.core.social.scrobble.ScrobbleManager
import com.spotify.clone.core.update.AppUpdateManager
import com.spotify.clone.core.update.UpdateInfo
import com.spotify.clone.ui.components.AdvancedEqualizerSheet
import com.spotify.clone.ui.components.AppUpdateDialog
import com.spotify.clone.ui.components.ClaritySheet
import com.spotify.clone.ui.components.EqualizerBottomSheet
import com.spotify.clone.ui.components.LegalDocumentSheet
import com.spotify.clone.ui.components.ParametricEqSheet
import com.spotify.clone.ui.components.PlaybackSpeedBottomSheet
import com.spotify.clone.ui.player.LyricsVisualStyle
import com.spotify.clone.ui.player.PlayerChromePreferences
import com.spotify.clone.ui.player.SeekbarStyle
import com.spotify.clone.ui.player.SignalPathDialog
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private enum class LauncherIconOption(val aliasSuffix: String?, val label: String) {
    DEFAULT(null, "Classic White"),
    AMOLED(".MainActivityAmoled", "Pure Black"),
    EMERALD(".MainActivityEmerald", "Graphite"),
    NEON(".MainActivityNeon", "Silver"),
    SUNSET(".MainActivitySunset", "Charcoal"),
}

private val AppLanguages = listOf(
    "" to "System Default",
    "en" to "English",
    "hi" to "हिन्दी",
    "de" to "Deutsch",
    "fr" to "Français",
    "es" to "Español",
    "ja" to "日本語",
    "ko" to "한국어",
    "ar" to "العربية",
    "tr" to "Türkçe",
    "zh-CN" to "中文 (简体)",
    "ru" to "Русский",
)

private enum class LyricsSizeOption(val tierKey: String, val label: String) {
    COMPACT("COMPACT", "Compact"),
    STANDARD("STANDARD", "Standard"),
    LARGE("LARGE", "Large"),
    EXTRA_LARGE("EXTRA_LARGE", "XL");

    companion object {
        fun fromKey(key: String): LyricsSizeOption = entries.find { it.tierKey == key } ?: STANDARD
    }
}

/** Vertical stack of grouped sections for one Settings page. */
@Composable
private fun SettingsPage(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(EchoSpacing.s5), content = content)
}

/** A cell with a title, optional detail line and a control underneath (segmented, slider, chips). */
@Composable
private fun ControlCell(title: String, detail: String? = null, content: @Composable () -> Unit) {
    val c = Echo.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = EchoSpacing.s4, vertical = EchoSpacing.s3)) {
        Text(title, style = Echo.type.body, color = c.textPrimary)
        if (detail != null) Text(detail, style = Echo.type.footnote, color = c.textSecondary)
        Spacer(Modifier.height(EchoSpacing.s2))
        content()
    }
}

@Composable
private fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(EchoSpacing.s2)) {
        options.forEach { EchoChip(label(it), selected == it, { onSelect(it) }) }
    }
}

@Composable
private fun SettingsSlider(value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, onChange: (Float) -> Unit) {
    val c = Echo.colors
    Slider(
        value = value,
        onValueChange = onChange,
        valueRange = range,
        steps = steps,
        colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent, inactiveTrackColor = c.fill),
    )
}

// ---------------------------------------------------------------------------------------------
// Profile & Appearance
// ---------------------------------------------------------------------------------------------

@Composable
internal fun AppearancePage(
    onEditProfile: () -> Unit,
    onRestartOnboarding: () -> Unit,
    onHomeSections: () -> Unit,
) {
    val c = Echo.colors
    val isDark by ThemeManager.isDarkMode.collectAsState()
    val reducedMotion by ThemeManager.reducedMotion.collectAsState()
    val dynamic by ThemeManager.dynamicColorEnabled.collectAsState()
    val reduceTransparency by ThemeManager.reduceTransparency.collectAsState()
    val uiHaptics by ThemeManager.hapticsEnabled.collectAsState()
    val accentId by ThemeManager.accentId.collectAsState()
    val customAccent by ThemeManager.customAccentColor.collectAsState()
    val useAppFont by ThemeManager.useAppFont.collectAsState()
    val boldFont by ThemeManager.boldFontEnabled.collectAsState()
    val navBarStyle by SettingsManager.navBarStyle.collectAsState()
    val collapsingNav by SettingsManager.collapsingNavBar.collectAsState()
    val userName by UserProfileManager.userName.collectAsState()
    val context = LocalContext.current
    var showCustomAccent by remember { mutableStateOf(false) }
    var showIconPicker by remember { mutableStateOf(false) }
    var showLanguages by remember { mutableStateOf(false) }
    var selectedIcon by remember { mutableStateOf(currentLauncherIcon(context)) }
    var selectedLangTag by remember { mutableStateOf(currentAppLanguageTag(context)) }
    val selectedLangLabel = remember(selectedLangTag) {
        AppLanguages.firstOrNull { it.first == selectedLangTag }?.second ?: "System Default"
    }

    SettingsPage {
        EchoGroupSection(header = "Profile & Taste", footer = SettingsCategory.PROFILE_THEME.subtitle) {
            row(Icons.Outlined.Group, "Edit Name & Badge", value = userName, onClick = onEditProfile)
            row(Icons.Outlined.AutoAwesome, "Music Taste & Languages", onClick = onRestartOnboarding)
        }

        EchoGroupSection(header = "Appearance") {
            custom {
                ControlCell("Theme") {
                    EchoSegmented(listOf(false, true), isDark, { if (it) "Dark" else "Light" }, ThemeManager::setDarkMode)
                }
            }
            custom {
                val detail = when {
                    customAccent != null -> "Custom · tap palette to adjust"
                    dynamic -> "Wallpaper colors"
                    else -> "${(EchoAccent.fromId(accentId) ?: EchoAccent.Default).label} · tap palette for custom"
                }
                ControlCell("Accent", detail) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        EchoAccent.entries.forEach { accent ->
                            val spec = accent.spec
                            Swatch(
                                color = if (c.isDark) spec.dark else spec.light,
                                selected = customAccent == null && !dynamic && accentId == accent.id,
                                description = accent.label,
                            ) {
                                ThemeManager.setDynamicColorEnabled(false)
                                ThemeManager.setAccent(accent)
                            }
                        }
                        Swatch(
                            color = customAccent ?: c.fill,
                            selected = customAccent != null && !dynamic,
                            description = "Custom accent",
                            icon = if (customAccent == null) Icons.Outlined.ColorLens else null,
                        ) { showCustomAccent = true }
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                switchRow(Icons.Outlined.ColorLens, "Match Wallpaper Colors", dynamic, ThemeManager::setDynamicColorEnabled, subtitle = "Use your device wallpaper palette")
            }
        }

        EchoGroupSection(header = "Text & Effects", footer = "Reduce Transparency swaps blurred bars for solid ones.") {
            switchRow(Icons.Outlined.TextFields, "Inter Font", useAppFont, ThemeManager::setUseAppFont, subtitle = "Off uses the system font")
            switchRow(Icons.Outlined.FormatSize, "Bold Text", boldFont, ThemeManager::setBoldFontEnabled)
            switchRow(Icons.Outlined.RestartAlt, "Reduce Motion", reducedMotion, ThemeManager::setReducedMotion, subtitle = "Fades instead of spring movement")
            switchRow(Icons.Outlined.BlurOn, "Reduce Transparency", reduceTransparency, ThemeManager::setReduceTransparency)
            switchRow(Icons.Outlined.Vibration, "Haptic Feedback", uiHaptics, ThemeManager::setHapticsEnabled, subtitle = "Taps, toggles and gestures")
        }

        EchoGroupSection(header = "Navigation & Home") {
            custom {
                ControlCell("Tab Bar Style") {
                    EchoSegmented(
                        NavBarStyle.entries,
                        navBarStyle,
                        {
                            when (it) {
                                NavBarStyle.LIQUID_PILL -> "Floating"
                                NavBarStyle.MATERIAL_DOCK -> "Dock"
                                NavBarStyle.HIDDEN -> "Hidden"
                            }
                        },
                        SettingsManager::setNavBarStyle,
                    )
                }
            }
            switchRow(Icons.Outlined.ViewCarousel, "Minimize Tab Bar on Scroll", collapsingNav, SettingsManager::setCollapsingNavBar, subtitle = "Compact the tabs while scrolling feeds")
            row(Icons.Outlined.Home, "Customize Home Feed", subtitle = "Choose and reorder Home sections", onClick = onHomeSections)
        }

        EchoGroupSection(header = "App") {
            row(Icons.Outlined.AutoAwesome, "App Icon", value = selectedIcon.label, onClick = { showIconPicker = true })
            row(Icons.Outlined.Language, "App Language", value = selectedLangLabel, onClick = { showLanguages = true })
        }
    }

    if (showCustomAccent) {
        EchoSheet(
            onDismiss = { showCustomAccent = false },
            title = "Custom Accent",
            trailingAction = EchoAction("Done", { showCustomAccent = false }),
        ) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                HslColorPicker(
                    initialColor = customAccent,
                    onColorSelected = { ThemeManager.setDynamicColorEnabled(false); ThemeManager.setCustomAccentColor(it) },
                    onPresetSelected = { },
                    onReset = { ThemeManager.setCustomAccentColor(null) },
                )
            }
        }
    }
    if (showIconPicker) {
        EchoSheet(onDismiss = { showIconPicker = false }, title = "App Icon") {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                EchoGroupSection {
                    LauncherIconOption.entries.forEach { option ->
                        row(
                            title = option.label,
                            trailing = if (selectedIcon == option) {
                                { Icon(Icons.Filled.Check, "Selected", tint = Echo.colors.accent) }
                            } else null,
                            onClick = {
                                applyLauncherIcon(context, option)
                                selectedIcon = option
                                showIconPicker = false
                                Toast.makeText(context, "Icon switched to ${option.label}", Toast.LENGTH_SHORT).show()
                            },
                        )
                    }
                }
            }
        }
    }
    if (showLanguages) {
        EchoSheet(onDismiss = { showLanguages = false }, title = "App Language") {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                EchoGroupSection {
                    AppLanguages.forEach { (tag, label) ->
                        row(
                            title = label,
                            trailing = if (selectedLangTag == tag) {
                                { Icon(Icons.Filled.Check, "Selected", tint = Echo.colors.accent) }
                            } else null,
                            onClick = {
                                applyAppLanguage(context, tag)
                                selectedLangTag = tag
                                showLanguages = false
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 32 dp colour circle inside a 44 dp hit area; the selected one gets a 2 dp ring and a check. */
@Composable
private fun Swatch(color: Color, selected: Boolean, description: String, icon: ImageVector? = null, onClick: () -> Unit) {
    val c = Echo.colors
    Box(
        Modifier
            .size(EchoSpacing.minHitArea)
            .echoPress(haptic = EchoHapticType.Selection, role = Role.RadioButton, onClickLabel = description, onClick = onClick)
            .semantics {
                this.selected = selected
                contentDescription = description
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(EchoSpacing.s8)
                .then(if (selected) Modifier.border(EchoSpacing.s1 / 2, c.textPrimary, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(EchoSpacing.s7)
                    .clip(CircleShape)
                    .background(color)
                    .border(EchoSpacing.hairline, c.separator, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) Icon(Icons.Filled.Check, null, tint = echoContrastOn(color), modifier = Modifier.size(EchoSpacing.iconInline))
                else if (icon != null) Icon(icon, null, tint = c.textSecondary, modifier = Modifier.size(EchoSpacing.iconInline))
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Playback & Sound
// ---------------------------------------------------------------------------------------------

@Composable
internal fun PlaybackPage() {
    val context = LocalContext.current
    val musicController = remember { MusicController.getInstance(context) }
    val autoGenreEq by SettingsManager.autoGenreEq.collectAsState()
    val streamQuality by SettingsManager.audioStreamQuality.collectAsState()
    val crossfade by SettingsManager.crossfadeSeconds.collectAsState()
    val normalization by SettingsManager.audioNormalization.collectAsState()
    val smartRadio by SettingsManager.smartRadioEnabled.collectAsState()
    val autoMatchGenre by SettingsManager.autoMatchGenre.collectAsState()
    val playbackSpeed by SettingsManager.playbackSpeed.collectAsState()
    val autoEq by DspPreferences.autoEqEnabled.collectAsState()
    val loudnessMode by DspPreferences.loudnessMode.collectAsState()
    val autoMixEnabled by AutoMixPreferences.enabled.collectAsState()
    val autoMixMode by AutoMixPreferences.mode.collectAsState()
    val haptics = remember { musicController.hapticsController }
    val hapticsOn by haptics.enabled.collectAsState()
    val hapticsMode by haptics.mode.collectAsState()
    val hapticsIntensity by haptics.intensity.collectAsState()

    var proExpanded by remember { mutableStateOf(false) }
    var showEq by remember { mutableStateOf(false) }
    var showAdvancedEq by remember { mutableStateOf(false) }
    var showParametricEq by remember { mutableStateOf(false) }
    var showClarity by remember { mutableStateOf(false) }
    var showSignalPath by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }

    SettingsPage {
        EchoGroupSection(header = "Streaming & Sound") {
            custom {
                ControlCell("Streaming Audio Quality", streamQuality.subtitle) {
                    EchoSegmented(
                        SettingsManager.AudioStreamQuality.entries,
                        streamQuality,
                        {
                            when (it) {
                                SettingsManager.AudioStreamQuality.MAX_STUDIO -> "Max 320k"
                                SettingsManager.AudioStreamQuality.BALANCED -> "160k"
                                SettingsManager.AudioStreamQuality.DATA_SAVER -> "96k"
                            }
                        },
                        SettingsManager::setAudioStreamQuality,
                    )
                }
            }
            row(Icons.Outlined.Equalizer, "Sound Presets & Equalizer", onClick = { showEq = true })
            switchRow(
                Icons.Outlined.AutoAwesome, "Auto-Match Sound to Genre", autoGenreEq,
                { SettingsManager.setAutoGenreEq(it) },
                subtitle = "Adjust EQ automatically for the playing genre",
            )
            switchRow(
                Icons.Outlined.GraphicEq, "Consistent Volume", normalization,
                SettingsManager::setAudioNormalization,
                subtitle = "Normalize loudness across tracks",
            )
        }

        EchoGroupSection(header = "Playback & Queue") {
            custom {
                ControlCell("Crossfade", if (crossfade == 0) "Off · songs play end to end" else "Fade over ${crossfade}s between songs") {
                    SettingsSlider(crossfade.toFloat(), 0f..12f, 11) { SettingsManager.setCrossfadeSeconds(it.roundToInt()) }
                }
            }
            switchRow(Icons.Outlined.Radio, "Auto-Continue (Autoplay)", smartRadio, musicController::setSmartRadioEnabled, subtitle = "Keep playing similar tracks when the queue ends")
            switchRow(Icons.Outlined.MusicNote, "Match Queue to Current Vibe", autoMatchGenre, SettingsManager::setAutoMatchGenre, subtitle = "Keep Auto-Continue in the same genre")
            row(Icons.Outlined.Speed, "Playback Speed", value = if (playbackSpeed == 1.0f) "Normal" else "${playbackSpeed}x", onClick = { showSpeed = true })
        }

        EchoGroupSection(header = "Music Haptics", footer = "Gentle vibrations synced to the rhythm.") {
            switchRow(Icons.Outlined.Vibration, "Music Haptics", hapticsOn, haptics::setEnabled)
            if (hapticsOn) {
                custom {
                    ControlCell("Feel") {
                        EchoSegmented(
                            HapticMode.entries, hapticsMode,
                            {
                                when (it) {
                                    HapticMode.WHOLE_SONG -> "Whole Song"
                                    HapticMode.BASS_AND_BEATS -> "Bass & Beats"
                                    HapticMode.VOCALS_ONLY -> "Vocals"
                                }
                            },
                            haptics::setMode,
                        )
                    }
                }
                custom {
                    ControlCell("Intensity") {
                        EchoSegmented(HapticIntensity.entries, hapticsIntensity, { it.name.lowercase().replaceFirstChar(Char::uppercase) }, haptics::setIntensity)
                    }
                }
            }
        }

        EchoGroupSection(header = "Studio DSP") {
            row(
                Icons.Outlined.Tune, "Pro EQ, Clarity & AutoMix",
                subtitle = if (proExpanded) "Hide studio tuning & AutoMix" else "15-band EQ, headphone tuning, clarity & AutoMix",
                trailing = { Icon(if (proExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = Echo.colors.textTertiary) },
                onClick = { proExpanded = !proExpanded },
            )
            if (proExpanded) {
                row(Icons.Outlined.Equalizer, "15-Band Graphic EQ", onClick = { showAdvancedEq = true })
                row(Icons.Outlined.Tune, "Parametric EQ & Headphone Tuning", onClick = { showParametricEq = true })
                switchRow(Icons.Outlined.Headphones, "Auto-Tune Connected Headphones", autoEq, DspPreferences::setAutoEqEnabled, subtitle = "Apply your saved profile per device")
                row(Icons.Outlined.AutoAwesome, "Master Clarity & Loudness", onClick = { showClarity = true })
                custom {
                    ControlCell("Loudness Target", "Normalize per track, per album, or off") {
                        EchoSegmented(listOf("TRACK", "ALBUM", "OFF"), loudnessMode, { it.lowercase().replaceFirstChar(Char::uppercase) }, DspPreferences::setLoudnessMode)
                    }
                }
                switchRow(Icons.Outlined.Tune, "AutoMix DJ Transitions", autoMixEnabled, AutoMixPreferences::setEnabled, subtitle = "Beat-match and blend key transitions")
                if (autoMixEnabled) {
                    custom {
                        ControlCell("AutoMix Style") {
                            EchoSegmented(
                                AutoMixMode.entries, autoMixMode,
                                {
                                    when (it) {
                                        AutoMixMode.OFF -> "Off"
                                        AutoMixMode.SMART_CROSSFADE -> "Smart Fade"
                                        AutoMixMode.BEATMATCH_HARMONIC -> "Beatmatch"
                                    }
                                },
                                AutoMixPreferences::setMode,
                            )
                        }
                    }
                }
                row(Icons.Outlined.GraphicEq, "Audio Signal Path", subtitle = "Active codecs, sample rate & DSP chain", onClick = { showSignalPath = true })
            }
        }
    }

    if (showEq) EqualizerBottomSheet(onDismiss = { showEq = false })
    if (showAdvancedEq) AdvancedEqualizerSheet(onDismiss = { showAdvancedEq = false })
    if (showParametricEq) ParametricEqSheet(onDismiss = { showParametricEq = false })
    if (showClarity) ClaritySheet(onDismiss = { showClarity = false })
    if (showSignalPath) SignalPathDialog(onDismiss = { showSignalPath = false })
    if (showSpeed) PlaybackSpeedBottomSheet(musicController = musicController, onDismiss = { showSpeed = false })
}

// ---------------------------------------------------------------------------------------------
// Lyrics & Display
// ---------------------------------------------------------------------------------------------

@Composable
internal fun LyricsPage() {
    val romanized by SettingsManager.lyricsUseRomanized.collectAsState()
    val sizeTier by SettingsManager.lyricsSizeTier.collectAsState()
    val onlineTranslation by SettingsManager.lyricsOnlineTranslation.collectAsState()
    val karaoke by PlayerChromePreferences.karaokeEnabled.collectAsState()
    val lyricsStyle by PlayerChromePreferences.lyricsVisualStyle.collectAsState()
    val seekbarStyle by PlayerChromePreferences.seekbarStyle.collectAsState()
    val canvasEnabled by PlayerChromePreferences.canvasEnabled.collectAsState()
    val canvasCellular by PlayerChromePreferences.canvasAllowCellular.collectAsState()

    SettingsPage {
        EchoGroupSection(header = "Lyrics", footer = SettingsCategory.LYRICS_DISPLAY.subtitle) {
            switchRow(Icons.Outlined.Subtitles, "Romanized Pronunciation", romanized, SettingsManager::setLyricsUseRomanized, subtitle = "Readable phonetics for regional songs")
            switchRow(Icons.Outlined.Subtitles, "Karaoke Word Sync", karaoke, PlayerChromePreferences::setKaraokeEnabled, subtitle = "Highlight each word in time")
            custom {
                ControlCell("Lyrics Look", lyricsStyle.displayName) {
                    EchoSegmented(LyricsVisualStyle.entries, lyricsStyle, { it.displayName }, PlayerChromePreferences::setLyricsVisualStyle)
                }
            }
            custom {
                ControlCell("Lyrics Text Size") {
                    EchoSegmented(LyricsSizeOption.entries, LyricsSizeOption.fromKey(sizeTier), { it.label }, { SettingsManager.setLyricsSizeTier(it.tierKey) })
                }
            }
        }

        EchoGroupSection(
            header = "Translation",
            footer = "Translating into another language sends the lyrics text to an online translation service. " +
                "Off keeps lyrics on this device; English romanization still works offline.",
        ) {
            switchRow(Icons.Outlined.Translate, "Online Lyrics Translation", onlineTranslation, SettingsManager::setLyricsOnlineTranslation)
        }

        EchoGroupSection(header = "Now Playing Display") {
            custom {
                ControlCell("Progress Bar Style", seekbarStyle.displayName) {
                    EchoSegmented(SeekbarStyle.entries, seekbarStyle, { it.displayName }, PlayerChromePreferences::setSeekbarStyle)
                }
            }
            switchRow(Icons.Outlined.VideoLibrary, "Looping Artwork Video (Canvas)", canvasEnabled, PlayerChromePreferences::setCanvasEnabled, subtitle = "Animated loops behind artwork when available")
            switchRow(Icons.Outlined.VideoLibrary, "Stream Canvas on Mobile Data", canvasCellular, PlayerChromePreferences::setCanvasAllowCellular)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Downloads & Storage
// ---------------------------------------------------------------------------------------------

@Composable
internal fun DownloadsPage() {
    val context = LocalContext.current
    val manager = remember { TrackDownloadManager.getInstance(context) }
    val downloadedIds by manager.downloadedTrackIds.collectAsState()
    val quality by manager.downloadQuality.collectAsState()
    val folderStructure by manager.folderStructure.collectAsState()
    val safTreeUri by manager.safTreeUri.collectAsState()
    val generateLrc by manager.generateLrcCompanion.collectAsState()
    val cachedBytes by SettingsManager.cachedSizeBytes.collectAsState()
    var showClearCache by remember { mutableStateOf(false) }

    val cacheText = remember(cachedBytes) {
        val mb = cachedBytes / (1024.0 * 1024.0)
        when {
            cachedBytes <= 0L -> "0 MB"
            mb < 0.1 -> "%.0f KB".format(Locale.US, (cachedBytes / 1024.0).coerceAtLeast(1.0))
            else -> "%.1f MB".format(Locale.US, mb)
        }
    }
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            manager.setSafTreeUri(uri)
            Toast.makeText(context, "Download folder updated", Toast.LENGTH_SHORT).show()
        }
    }

    SettingsPage {
        EchoGroupSection(header = "Offline Downloads", footer = SettingsCategory.DOWNLOADS_STORAGE.subtitle) {
            custom {
                ControlCell("Download Audio Quality", quality.label) {
                    ChipRow(DownloadQuality.entries, quality, { it.label }, manager::setDownloadQuality)
                }
            }
            custom {
                ControlCell("Saved Folder Layout", folderStructure.example) {
                    ChipRow(DownloadFolderStructure.entries, folderStructure, { it.label }, manager::setFolderStructure)
                }
            }
            row(
                Icons.Outlined.FolderOpen, "Download Folder",
                value = safTreeUri?.lastPathSegment ?: "App storage",
                onClick = { folderLauncher.launch(null) },
            )
            switchRow(Icons.Outlined.Subtitles, "Save Offline Lyrics (.lrc)", generateLrc, manager::setGenerateLrcCompanion, subtitle = "Keep synced lyrics beside downloaded songs")
        }
        EchoGroupSection(header = "Storage & Cache") {
            row(
                Icons.Outlined.DeleteOutline,
                "Clear Audio Cache",
                subtitle = "${downloadedIds.size} offline songs kept",
                value = cacheText,
                onClick = { showClearCache = true },
            )
        }
    }

    if (showClearCache) {
        EchoAlert(
            onDismiss = { showClearCache = false },
            title = "Clear Audio Cache?",
            message = "This clears temporary streamed cache ($cacheText). Your downloaded offline songs are kept.",
            confirmLabel = "Clear",
            destructive = true,
            onConfirm = {
                SettingsManager.clearCache(context)
                Toast.makeText(context, "Cache cleared", Toast.LENGTH_SHORT).show()
                showClearCache = false
            },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Connect & Social
// ---------------------------------------------------------------------------------------------

@Composable
internal fun ConnectPage(onJam: () -> Unit, onRecognition: () -> Unit) {
    val context = LocalContext.current
    val discord = remember { DiscordPresenceManager.getInstance(context) }
    val discordState by discord.state.collectAsState()
    val scrobbler = remember { ScrobbleManager.getInstance(context) }
    var showScrobble by remember { mutableStateOf(false) }

    val notificationsEnabled by SettingsManager.notificationsEnabled.collectAsState()
    val notifPlayback by SettingsManager.notifPlaybackEnabled.collectAsState()
    val notifJam by SettingsManager.notifJamEnabled.collectAsState()
    val notifRecognition by SettingsManager.notifRecognitionEnabled.collectAsState()
    val notifDownloads by SettingsManager.notifDownloadsEnabled.collectAsState()
    val notifDiscover by SettingsManager.notifDiscoverEnabled.collectAsState()
    val notifSocial by SettingsManager.notifSocialEnabled.collectAsState()

    val scrobbleSummary = remember(showScrobble) {
        listOfNotNull(
            "Last.fm".takeIf { scrobbler.lastFm.isEnabled },
            "Libre.fm".takeIf { scrobbler.libreFm.isEnabled },
            "ListenBrainz".takeIf { scrobbler.listenBrainz.isEnabled },
        ).takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "Last.fm, Libre.fm or ListenBrainz"
    }

    SettingsPage {
        EchoGroupSection(header = "Listen & Identify") {
            row(Icons.Outlined.Group, "Listen Together (Jam)", subtitle = "Host or join a live synchronized room", onClick = onJam)
            row(Icons.Outlined.Mic, "Identify Music", subtitle = "Recognize songs playing around you", onClick = onRecognition)
        }

        EchoGroupSection(header = "Connected Services") {
            row(Icons.Outlined.MusicNote, "Scrobbling Accounts", subtitle = scrobbleSummary, onClick = { showScrobble = true })
            switchRow(
                Icons.Outlined.AutoAwesome, "Discord Rich Presence", discordState.isEnabled, discord::setEnabled,
                subtitle = if (discordState.isConnected) "Connected to Discord" else "Share what you're listening to",
            )
        }

        EchoGroupSection(
            header = "Notifications",
            footer = "Choose which ECHO alerts appear in your notification shade."
        ) {
            switchRow(
                Icons.Outlined.Notifications,
                "ECHO Notifications",
                notificationsEnabled,
                SettingsManager::setNotificationsEnabled,
                subtitle = "Master toggle for all alert categories"
            )
            if (notificationsEnabled) {
                switchRow(
                    title = "Playback, Radio & Sleep Timer",
                    checked = notifPlayback,
                    onCheckedChange = SettingsManager::setNotifPlaybackEnabled,
                )
                switchRow(
                    title = "Jam Sessions",
                    checked = notifJam,
                    onCheckedChange = SettingsManager::setNotifJamEnabled,
                )
                switchRow(
                    title = "Song Identification",
                    checked = notifRecognition,
                    onCheckedChange = SettingsManager::setNotifRecognitionEnabled,
                )
                switchRow(
                    title = "Offline Downloads",
                    checked = notifDownloads,
                    onCheckedChange = SettingsManager::setNotifDownloadsEnabled,
                )
                switchRow(
                    title = "Discover & AI DJ",
                    checked = notifDiscover,
                    onCheckedChange = SettingsManager::setNotifDiscoverEnabled,
                )
                switchRow(
                    title = "Scrobbling, Discord & Updates",
                    checked = notifSocial,
                    onCheckedChange = SettingsManager::setNotifSocialEnabled,
                )
            }
        }
    }
    if (showScrobble) ScrobblerSheet(scrobbler) { showScrobble = false }
}

@Composable
private fun ScrobblerSheet(scrobbler: ScrobbleManager, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var lastFm by remember { mutableStateOf(scrobbler.lastFm.isEnabled) }
    var libreFm by remember { mutableStateOf(scrobbler.libreFm.isEnabled) }
    var listenBrainz by remember { mutableStateOf(scrobbler.listenBrainz.isEnabled) }
    var token by remember { mutableStateOf(scrobbler.listenBrainz.userToken.orEmpty()) }
    var saving by remember { mutableStateOf(false) }

    EchoSheet(
        onDismiss = { if (!saving) onDismiss() },
        title = "Scrobbling",
        trailingAction = EchoAction(if (saving) "Saving…" else "Save", {
            if (saving) return@EchoAction
            val trimmed = token.trim()
            if (trimmed.isEmpty()) {
                if (!scrobbler.listenBrainz.userToken.isNullOrBlank()) {
                    scrobbler.listenBrainz.disconnect()
                    listenBrainz = false
                }
                onDismiss()
            } else if (trimmed == scrobbler.listenBrainz.userToken) {
                onDismiss()
            } else {
                saving = true
                scope.launch {
                    scrobbler.listenBrainz.validateAndSaveToken(trimmed)
                        .onSuccess {
                            Toast.makeText(context, "ListenBrainz connected as $it", Toast.LENGTH_SHORT).show()
                            saving = false
                            onDismiss()
                        }
                        .onFailure {
                            Toast.makeText(context, "ListenBrainz error: ${it.message}", Toast.LENGTH_SHORT).show()
                            saving = false
                        }
                }
            }
        }),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            EchoGroupSection(footer = "Paste your ListenBrainz user token, then tap Save.") {
                switchRow(title = "Last.fm", checked = lastFm, subtitle = scrobbler.lastFm.username ?: "Not connected", onCheckedChange = {
                    lastFm = it; scrobbler.lastFm.isEnabled = it
                })
                switchRow(title = "Libre.fm", checked = libreFm, subtitle = scrobbler.libreFm.username ?: "Not connected", onCheckedChange = {
                    libreFm = it; scrobbler.libreFm.isEnabled = it
                })
                switchRow(title = "ListenBrainz", checked = listenBrainz, subtitle = scrobbler.listenBrainz.username ?: "Token required", onCheckedChange = {
                    listenBrainz = it; scrobbler.listenBrainz.isEnabled = it
                })
                custom {
                    androidx.compose.material3.OutlinedTextField(
                        value = token,
                        onValueChange = { token = it },
                        label = { Text("ListenBrainz User Token") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(EchoSpacing.s4),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// About, Backup & Updates
// ---------------------------------------------------------------------------------------------

@Composable
internal fun AboutPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backup = remember { BackupRepository(context) }
    val telemetryEnabled by SettingsManager.telemetryEnabled.collectAsState()
    var checking by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<UpdateInfo?>(null) }
    var legalTab by remember { mutableStateOf<LegalDocumentTab?>(null) }
    var showReset by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            backup.exportBackupToUri(uri)
                .onSuccess { Toast.makeText(context, "Backup exported (${it.playlistCount} playlists, ${it.trackCount} tracks)", Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(context, "Export failed: ${it.message}", Toast.LENGTH_SHORT).show() }
        }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            backup.restoreFromUri(uri)
                .onSuccess { Toast.makeText(context, "Restored ${it.playlistCount} playlists & ${it.trackCount} tracks", Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(context, "Restore failed: ${it.message}", Toast.LENGTH_SHORT).show() }
        }
    }

    SettingsPage {
        EchoGroupSection(header = "Backup & Restore") {
            row(Icons.Outlined.Backup, "Export Backup", subtitle = "Playlists, preferences & taste as JSON", onClick = { exportLauncher.launch("echo_backup.json") })
            row(Icons.Outlined.Restore, "Restore Backup", subtitle = "Import from a backup file", onClick = { restoreLauncher.launch(arrayOf("application/json", "*/*")) })
        }

        EchoGroupSection(header = "Reset") {
            row(Icons.Outlined.RestartAlt, "Reset Music Taste", subtitle = "Recalibrate daily mixes and recommendations", onClick = {
                EchoRecommendationEngine.clearTasteSignals()
                Toast.makeText(context, "Taste profile recalibrated", Toast.LENGTH_SHORT).show()
            })
            row(Icons.Outlined.DeleteOutline, "Reset App & Clear All Data", danger = true, onClick = { showReset = true })
        }

        EchoGroupSection(
            header = "Updates & Privacy",
            footer = "When enabled, ECHO shares anonymous play time, song completions, and your display name to help monitor app health and listening trends."
        ) {
            row(
                Icons.Outlined.SystemUpdate, "Check for Updates",
                value = if (checking) "Checking..." else "v${BuildConfig.VERSION_NAME}",
                onClick = {
                    if (!checking) scope.launch {
                        checking = true
                        val result = AppUpdateManager.checkForUpdates(context, BuildConfig.VERSION_NAME)
                        checking = false
                        result.onSuccess { found ->
                            if (found != null) update = found
                            else Toast.makeText(context, "You're on the latest version (v${BuildConfig.VERSION_NAME})", Toast.LENGTH_SHORT).show()
                        }.onFailure { Toast.makeText(context, "Unable to check updates right now", Toast.LENGTH_SHORT).show() }
                    }
                },
            )
            switchRow(
                Icons.Outlined.Analytics,
                "Share Listening Telemetry",
                telemetryEnabled,
                SettingsManager::setTelemetryEnabled,
                subtitle = "Anonymous play time & active listener stats"
            )
        }

        EchoGroupSection(header = "Legal & Security", footer = GravitLegalCatalog.COPYRIGHT_NOTICE) {
            row(Icons.Outlined.PrivacyTip, "Privacy Policy", onClick = { legalTab = LegalDocumentTab.PRIVACY })
            row(Icons.Outlined.Description, "Terms & Conditions", onClick = { legalTab = LegalDocumentTab.TERMS })
            row(Icons.Outlined.Copyright, "Copyright & DMCA Notice", onClick = { legalTab = LegalDocumentTab.COPYRIGHT })
            row(Icons.Outlined.Security, "Data, Permissions & Security", onClick = { legalTab = LegalDocumentTab.PERMISSIONS })
            row(Icons.Outlined.Code, "Open-Source Licenses", onClick = { legalTab = LegalDocumentTab.LICENSES })
        }
    }

    if (showReset) {
        EchoAlert(
            onDismiss = { showReset = false },
            title = "Reset App & Clear All Data?",
            message = "This erases playlists, favorites, downloads, cache and preferences. It cannot be undone.",
            confirmLabel = "Reset",
            destructive = true,
            onConfirm = {
                scope.launch {
                    backup.resetApp(clearDownloads = true)
                    showReset = false
                    Toast.makeText(context, "App data reset", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
    update?.let { AppUpdateDialog(update = it, onDismiss = { update = null }) }
    legalTab?.let { LegalDocumentSheet(initialTab = it, onDismiss = { legalTab = null }) }
}

// ---------------------------------------------------------------------------------------------

private fun currentLauncherIcon(context: Context): LauncherIconOption {
    val pm = context.packageManager
    val pkg = context.packageName
    return LauncherIconOption.entries.firstOrNull { option ->
        val suffix = option.aliasSuffix ?: return@firstOrNull false
        pm.getComponentEnabledSetting(ComponentName(pkg, "com.spotify.clone$suffix")) ==
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    } ?: LauncherIconOption.DEFAULT
}

private fun currentAppLanguageTag(context: Context): String =
    context.getSharedPreferences("echo_locale_prefs", Context.MODE_PRIVATE)
        .getString("app_locale_tag", "")
        .orEmpty()

private fun applyLauncherIcon(context: Context, selected: LauncherIconOption) {
    val pm = context.packageManager
    val pkg = context.packageName
    pm.setComponentEnabledSetting(
        ComponentName(pkg, "com.spotify.clone.MainActivity"),
        if (selected == LauncherIconOption.DEFAULT) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP,
    )
    LauncherIconOption.entries.forEach { option ->
        val suffix = option.aliasSuffix ?: return@forEach
        pm.setComponentEnabledSetting(
            ComponentName(pkg, "com.spotify.clone$suffix"),
            if (selected == option) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
    }
}

private fun applyAppLanguage(context: Context, languageTag: String) {
    context.getSharedPreferences("echo_locale_prefs", Context.MODE_PRIVATE).edit().putString("app_locale_tag", languageTag).apply()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.getSystemService(LocaleManager::class.java)?.applicationLocales =
            if (languageTag.isBlank()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(languageTag)
    } else {
        val locale = if (languageTag.isBlank()) Locale.getDefault() else Locale.forLanguageTag(languageTag)
        Locale.setDefault(locale)
        val config = context.resources.configuration
        config.setLocale(locale)
        @Suppress("DEPRECATION")
        context.resources.updateConfiguration(config, context.resources.displayMetrics)
        (context as? Activity)?.recreate()
    }
}

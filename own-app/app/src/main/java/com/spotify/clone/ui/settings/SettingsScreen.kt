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
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.Contrast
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
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotify.clone.BuildConfig
import com.spotify.clone.core.data.backup.BackupRepository
import com.spotify.clone.core.designsystem.AppThemeOption
import com.spotify.clone.core.designsystem.EchoSegmentedControl
import com.spotify.clone.core.designsystem.EchoTonalIconBadge
import com.spotify.clone.core.designsystem.HslColorPicker
import com.spotify.clone.core.designsystem.LocalAppTheme
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.echoPressable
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
import com.spotify.clone.core.player.haptics.MusicHapticsController
import com.spotify.clone.core.profile.PrismAvatarOption
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.settings.NavBarStyle
import com.spotify.clone.core.settings.SettingsManager
import com.spotify.clone.core.social.discord.DiscordPresenceManager
import com.spotify.clone.core.social.scrobble.ScrobbleManager
import com.spotify.clone.core.update.AppUpdateManager
import com.spotify.clone.core.update.UpdateInfo
import com.spotify.clone.ui.common.ExpressiveGroupRow
import com.spotify.clone.ui.common.ExpressiveGroupToggleRow
import com.spotify.clone.ui.common.ExpressiveHeader
import com.spotify.clone.ui.common.ExpressiveMotion
import com.spotify.clone.ui.common.ExpressiveSectionLabel
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.GroupGap
import com.spotify.clone.ui.common.GroupPosition
import com.spotify.clone.ui.common.HeaderActionIcon
import com.spotify.clone.ui.common.TopCurvedSectionClipShape
import com.spotify.clone.ui.common.adaptiveContentWidth
import com.spotify.clone.ui.common.groupPositionFor
import com.spotify.clone.ui.common.groupShape
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.common.safeHorizontalContentPadding
import com.spotify.clone.ui.components.AdvancedEqualizerSheet
import com.spotify.clone.ui.components.AppUpdateDialog
import com.spotify.clone.ui.components.ClaritySheet
import com.spotify.clone.ui.components.EqualizerBottomSheet
import com.spotify.clone.ui.components.LegalDocumentSheet
import com.spotify.clone.ui.components.ParametricEqSheet
import com.spotify.clone.ui.components.PlaybackSpeedBottomSheet
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import com.spotify.clone.ui.player.LyricsVisualStyle
import com.spotify.clone.ui.player.PlayerChromePreferences
import com.spotify.clone.ui.player.SeekbarStyle
import com.spotify.clone.ui.player.SignalPathDialog
import com.spotify.clone.ui.splash.EchoAcousticLogoMark
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private enum class LauncherIconOption(
    val aliasSuffix: String?,
    val label: String
) {
    DEFAULT(null, "Classic Echo"),
    AMOLED(".MainActivityAmoled", "AMOLED"),
    EMERALD(".MainActivityEmerald", "Emerald"),
    NEON(".MainActivityNeon", "Neon"),
    SUNSET(".MainActivitySunset", "Sunset")
}

private data class AppLanguageOption(
    val tag: String,
    val label: String
)

private val APP_LANGUAGE_OPTIONS = listOf(
    AppLanguageOption("", "System Default"),
    AppLanguageOption("en", "English"),
    AppLanguageOption("hi", "हिन्दी"),
    AppLanguageOption("de", "Deutsch"),
    AppLanguageOption("fr", "Français"),
    AppLanguageOption("es", "Español"),
    AppLanguageOption("ja", "日本語"),
    AppLanguageOption("ko", "한국어"),
    AppLanguageOption("ar", "العربية"),
    AppLanguageOption("tr", "Türkçe"),
    AppLanguageOption("zh-CN", "中文 (简体)"),
    AppLanguageOption("ru", "Русский")
)

private enum class LyricsSizeOption(val tierKey: String, val label: String) {
    COMPACT("COMPACT", "Compact"),
    STANDARD("STANDARD", "Standard"),
    LARGE("LARGE", "Large"),
    EXTRA_LARGE("EXTRA_LARGE", "XL");

    companion object {
        fun fromKey(key: String): LyricsSizeOption =
            entries.find { it.tierKey == key } ?: STANDARD
    }
}

/**
 * Apple-grouped 6-category Settings screen with instant search, plain human descriptions,
 * and progressive disclosure tucking Pro/Studio audio tools behind "Advanced / Pro Audio".
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onRestartOnboarding: () -> Unit = {},
    onNavigateToJam: () -> Unit = {},
    onNavigateToRecognition: () -> Unit = {},
    onNavigateToHomeSections: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activeTheme = LocalAppTheme.current
    val isDarkMode by ThemeManager.isDarkMode.collectAsState()
    val isReducedMotion by ThemeManager.reducedMotion.collectAsState()
    val isDynamicColor by ThemeManager.dynamicColorEnabled.collectAsState()
    val isLiquidGlass by ThemeManager.liquidGlassEnabled.collectAsState()
    val isAmoledMode by ThemeManager.amoledMode.collectAsState()
    val isMonochromeMode by ThemeManager.monochromeMode.collectAsState()
    val customAccentColor by ThemeManager.customAccentColor.collectAsState()
    val useAppFont by ThemeManager.useAppFont.collectAsState()
    val boldFontEnabled by ThemeManager.boldFontEnabled.collectAsState()
    val navBarStyle by SettingsManager.navBarStyle.collectAsState()
    val collapsingNavBar by SettingsManager.collapsingNavBar.collectAsState()

    val userName by UserProfileManager.userName.collectAsState()
    val avatarId by UserProfileManager.avatarId.collectAsState()
    val preferredLanguages by UserProfileManager.preferredLanguages.collectAsState()
    val favoriteArtists by UserProfileManager.favoriteArtists.collectAsState()
    val activeAvatar = PrismAvatarOption.fromId(avatarId)

    val normalization by SettingsManager.audioNormalization.collectAsState()
    val smartRadio by SettingsManager.smartRadioEnabled.collectAsState()
    val playbackSpeed by SettingsManager.playbackSpeed.collectAsState()
    val crossfadeSeconds by SettingsManager.crossfadeSeconds.collectAsState()
    val autoMatchGenre by SettingsManager.autoMatchGenre.collectAsState()
    val autoGenreEq by SettingsManager.autoGenreEq.collectAsState()
    val lyricsUseRomanized by SettingsManager.lyricsUseRomanized.collectAsState()
    val lyricsSizeTier by SettingsManager.lyricsSizeTier.collectAsState()
    val cachedSizeBytes by SettingsManager.cachedSizeBytes.collectAsState()

    val autoEqEnabled by DspPreferences.autoEqEnabled.collectAsState()
    val loudnessMode by DspPreferences.loudnessMode.collectAsState()
    val autoMixEnabled by AutoMixPreferences.enabled.collectAsState()
    val autoMixMode by AutoMixPreferences.mode.collectAsState()

    val musicController = remember { MusicController.getInstance(context) }
    val downloadManager = remember { TrackDownloadManager.getInstance(context) }
    val downloadedIds by downloadManager.downloadedTrackIds.collectAsState()
    val downloadQuality by downloadManager.downloadQuality.collectAsState()
    val folderStructure by downloadManager.folderStructure.collectAsState()
    val safTreeUri by downloadManager.safTreeUri.collectAsState()
    val generateLrc by downloadManager.generateLrcCompanion.collectAsState()

    val hapticsController = remember { musicController.hapticsController }
    val hapticsEnabled by hapticsController.enabled.collectAsState()
    val hapticsMode by hapticsController.mode.collectAsState()
    val hapticsIntensity by hapticsController.intensity.collectAsState()

    val scrobbleManager = remember { ScrobbleManager.getInstance(context) }
    val discordManager = remember { DiscordPresenceManager.getInstance(context) }
    val discordState by discordManager.state.collectAsState()
    val backupRepository = remember { BackupRepository(context) }

    val seekbarStyle by PlayerChromePreferences.seekbarStyle.collectAsState()
    val canvasVideoEnabled by PlayerChromePreferences.canvasEnabled.collectAsState()
    val canvasAllowCellular by PlayerChromePreferences.canvasAllowCellular.collectAsState()
    val lyricsVisualStyle by PlayerChromePreferences.lyricsVisualStyle.collectAsState()
    val karaokeEnabled by PlayerChromePreferences.karaokeEnabled.collectAsState()

    var showEditProfileDialog by remember { mutableStateOf(false) }
    var nameDraft by remember(userName) { mutableStateOf(userName) }
    var avatarDraftId by remember(avatarId) { mutableStateOf(avatarId) }
    var showEqualizerSheet by remember { mutableStateOf(false) }
    var showAdvancedEqSheet by remember { mutableStateOf(false) }
    var showParametricEqSheet by remember { mutableStateOf(false) }
    var showClaritySheet by remember { mutableStateOf(false) }
    var showSignalPathDialog by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showAccentPickerDialog by remember { mutableStateOf(false) }
    var showIconPickerDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showScrobbleDialog by remember { mutableStateOf(false) }
    var showResetAppConfirm by remember { mutableStateOf(false) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    val coroutineScope = rememberCoroutineScope()
    var showClearCacheConfirm by remember { mutableStateOf(false) }
    var activeLegalTab by remember { mutableStateOf<LegalDocumentTab?>(null) }
    var showProAudioExpanded by remember { mutableStateOf(false) }

    val safTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            downloadManager.setSafTreeUri(uri)
            Toast.makeText(context, "Download folder updated", Toast.LENGTH_SHORT).show()
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                backupRepository.exportBackupToUri(uri).onSuccess { summary ->
                    Toast.makeText(
                        context,
                        "Backup exported (${summary.playlistCount} playlists, ${summary.trackCount} tracks)",
                        Toast.LENGTH_SHORT
                    ).show()
                }.onFailure { err ->
                    Toast.makeText(context, "Export failed: ${err.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                backupRepository.restoreFromUri(uri).onSuccess { summary ->
                    Toast.makeText(
                        context,
                        "Restored ${summary.playlistCount} playlists & ${summary.trackCount} tracks",
                        Toast.LENGTH_SHORT
                    ).show()
                }.onFailure { err ->
                    Toast.makeText(context, "Restore failed: ${err.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val screenBg = MaterialTheme.colorScheme.background
    val primaryColor = MaterialTheme.colorScheme.primary
    val textPrimary = MaterialTheme.colorScheme.onBackground
    val textSecondary = MaterialTheme.colorScheme.onSurfaceVariant

    val cacheFormatted = remember(cachedSizeBytes) {
        val mb = cachedSizeBytes / (1024.0 * 1024.0)
        when {
            cachedSizeBytes <= 0L -> "0 MB"
            mb < 0.1 -> "%.0f KB".format(Locale.US, (cachedSizeBytes / 1024.0).coerceAtLeast(1.0))
            else -> "%.1f MB".format(Locale.US, mb)
        }
    }

    var activeCategory by remember { mutableStateOf<SettingsCategory?>(null) }
    var isSearchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    BackHandler(enabled = isSearchOpen || activeCategory != null) {
        when {
            isSearchOpen -> {
                isSearchOpen = false
                searchQuery = ""
            }
            activeCategory != null -> activeCategory = null
        }
    }

    val searchIndex = remember(
        activeTheme,
        isDynamicColor,
        isDarkMode,
        isAmoledMode,
        isMonochromeMode,
        isLiquidGlass,
        useAppFont,
        boldFontEnabled,
        collapsingNavBar,
        navBarStyle,
        crossfadeSeconds,
        playbackSpeed,
        cacheFormatted,
        downloadedIds.size,
        discordState.isEnabled,
    ) {
        listOf(
            SettingsSearchItem("profile", "Edit Profile & Taste", "Display name, badge, preferred languages & artists", "account name avatar onboarding", SettingsCategory.PROFILE_THEME) {
                activeCategory = SettingsCategory.PROFILE_THEME
            },
            SettingsSearchItem("theme", "Color Theme & Dynamic Color", "Theme presets and wallpaper color matching", "palette swatch accent wallpaper", SettingsCategory.PROFILE_THEME) {
                activeCategory = SettingsCategory.PROFILE_THEME
            },
            SettingsSearchItem("dark", "Dark Mode, AMOLED & Monochrome", "Dark canvas, pure black, or grayscale", "night theme contrast black", SettingsCategory.PROFILE_THEME) {
                activeCategory = SettingsCategory.PROFILE_THEME
            },
            SettingsSearchItem("glass", "Liquid Glass", "Translucent frosted bars & soft highlights", "blur chrome backdrop surface", SettingsCategory.PROFILE_THEME) {
                activeCategory = SettingsCategory.PROFILE_THEME
            },
            SettingsSearchItem("font", "App Typography & Reduce Motion", "App font, bold text, and calmer animations", "typography text readability motion", SettingsCategory.PROFILE_THEME) {
                activeCategory = SettingsCategory.PROFILE_THEME
            },
            SettingsSearchItem("nav_bar", "Bottom Navigation Bar", "Pill or dock style and scroll behavior", "bottom dock bar hide", SettingsCategory.PROFILE_THEME) {
                activeCategory = SettingsCategory.PROFILE_THEME
            },
            SettingsSearchItem("accent_icon_lang", "Accent Color, App Icon & Language", "Custom color, launcher icon, 11 languages", "localization translation", SettingsCategory.PROFILE_THEME) {
                activeCategory = SettingsCategory.PROFILE_THEME
            },
            SettingsSearchItem("eq", "Sound Presets & Equalizer", "Bass boost, vocal clarity, acoustic & custom tuning", "audio sound bass treble", SettingsCategory.PLAYBACK_SOUND) {
                showEqualizerSheet = true
            },
            SettingsSearchItem("pro_audio", "Advanced / Pro Audio", "15-band EQ, parametric EQ, headphone tuning, clarity & AutoMix", "dsp biquad lufs signal path headphone", SettingsCategory.PLAYBACK_SOUND) {
                activeCategory = SettingsCategory.PLAYBACK_SOUND
                showProAudioExpanded = true
            },
            SettingsSearchItem("speed", "Playback Speed", "Adjust tempo (${playbackSpeed}x)", "tempo slow fast podcast", SettingsCategory.PLAYBACK_SOUND) {
                showSpeedSheet = true
            },
            SettingsSearchItem("crossfade", "Crossfade", "Blend smoothly between songs ($crossfadeSeconds s)", "gapless smooth transition", SettingsCategory.PLAYBACK_SOUND) {
                activeCategory = SettingsCategory.PLAYBACK_SOUND
            },
            SettingsSearchItem("normalization", "Volume Normalization & Auto-Continue", "Consistent volume and endless similar playback", "loudness volume autoplay radio", SettingsCategory.PLAYBACK_SOUND) {
                activeCategory = SettingsCategory.PLAYBACK_SOUND
            },
            SettingsSearchItem("haptics", "Music Haptics", "Feel subtle vibrations synced to the beat", "tactile vibration beat", SettingsCategory.PLAYBACK_SOUND) {
                activeCategory = SettingsCategory.PLAYBACK_SOUND
            },
            SettingsSearchItem("lyrics", "Lyrics, Word Sync & Text Size", "Pronunciation, karaoke highlights & visual style", "subtitles text font romanized", SettingsCategory.LYRICS_DISPLAY) {
                activeCategory = SettingsCategory.LYRICS_DISPLAY
            },
            SettingsSearchItem("visuals", "Seekbar Style & Looping Video", "Progress bar look and Canvas artwork loops", "canvas video progress bar", SettingsCategory.LYRICS_DISPLAY) {
                activeCategory = SettingsCategory.LYRICS_DISPLAY
            },
            SettingsSearchItem("downloads", "Download Quality, Folder & Offline Lyrics", "Offline audio quality, folder layout & SD card", "storage offline saf lrc", SettingsCategory.DOWNLOADS_STORAGE) {
                activeCategory = SettingsCategory.DOWNLOADS_STORAGE
            },
            SettingsSearchItem("cache", "Clear Audio Cache", "$cacheFormatted cached • ${downloadedIds.size} offline songs kept", "clean disk space temp", SettingsCategory.DOWNLOADS_STORAGE) {
                showClearCacheConfirm = true
            },
            SettingsSearchItem("jam", "Listen Together (Jam)", "Create or join a live synced listening room", "social party room sync", SettingsCategory.CONNECT_SOCIAL) {
                onNavigateToJam()
            },
            SettingsSearchItem("recognition", "Identify Music", "Recognize songs playing around you", "shazam mic listen", SettingsCategory.CONNECT_SOCIAL) {
                onNavigateToRecognition()
            },
            SettingsSearchItem("feed_layout", "Customize Home Feed", "Reorder and choose Home sections", "home sections cards", SettingsCategory.CONNECT_SOCIAL) {
                onNavigateToHomeSections()
            },
            SettingsSearchItem("scrobble", "Scrobbling & Discord Presence", "Last.fm, Libre.fm, ListenBrainz & Discord", "lastfm discord activity", SettingsCategory.CONNECT_SOCIAL) {
                showScrobbleDialog = true
            },
            SettingsSearchItem("backup", "Backup, Restore & Reset", "Export or restore playlists, reset taste or app data", "import export reset profile", SettingsCategory.ABOUT_BACKUP) {
                activeCategory = SettingsCategory.ABOUT_BACKUP
            },
            SettingsSearchItem("updates", "App Updates & Legal", "Version ${BuildConfig.VERSION_NAME}, Privacy, Terms, Licenses", "version privacy license copyright", SettingsCategory.ABOUT_BACKUP) {
                activeCategory = SettingsCategory.ABOUT_BACKUP
            },
        )
    }

    val searchMatches = remember(searchQuery, searchIndex) {
        if (searchQuery.isBlank()) emptyList()
        else searchIndex.filter { matchesSettingsQuery(it, searchQuery) }
    }

    val miniPlayerClearance = LocalMiniPlayerScrollClearance.current
    val navBottomPadding = safeDrawingBottomPadding()

    GlassHeaderLayout(
        modifier = modifier
            .fillMaxSize()
            .background(screenBg),
        header = { headerModifier ->
            ExpressiveHeader(
                title = activeCategory?.title ?: "Settings",
                subtitle = activeCategory?.subtitle,
                onBack = {
                    when {
                        isSearchOpen -> {
                            isSearchOpen = false
                            searchQuery = ""
                        }
                        activeCategory != null -> activeCategory = null
                        else -> onBack()
                    }
                },
                modifier = headerModifier,
                bottomContent = {
                    AnimatedVisibility(visible = isSearchOpen) {
                        SettingsSearchBar(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                        )
                    }
                },
                actions = {
                    HeaderActionIcon(
                        icon = if (isSearchOpen) Icons.Filled.Close else Icons.Filled.Search,
                        contentDescription = if (isSearchOpen) "Close search" else "Search settings",
                        onClick = {
                            if (isSearchOpen) {
                                isSearchOpen = false
                                searchQuery = ""
                            } else {
                                isSearchOpen = true
                            }
                        },
                    )
                },
            )
        },
    ) { topInset ->
        val effectiveTopInset = if (topInset > 0.dp) topInset + 8.dp else 8.dp
        val contentPadding = PaddingValues(
            top = effectiveTopInset,
            bottom = miniPlayerClearance + navBottomPadding + 52.dp,
        )

        val showSearchResults = isSearchOpen && searchQuery.isNotBlank()

        AnimatedContent(
            targetState = if (showSearchResults) "search" else activeCategory?.name ?: "hub",
            transitionSpec = {
                (fadeIn(ExpressiveMotion.effectsFast()) togetherWith
                    fadeOut(ExpressiveMotion.effectsFast()))
            },
            label = "settings_nav",
            modifier = Modifier
                .fillMaxSize()
                .safeHorizontalContentPadding()
                .adaptiveContentWidth()
                .clip(TopCurvedSectionClipShape(horizontalInset = 16.dp)),
        ) { viewKey ->
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when {
                    viewKey == "search" -> {
                        item(key = "search_results") {
                            if (searchMatches.isEmpty()) {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                    shape = RoundedCornerShape(24.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                ) {
                                    Text(
                                        text = "No settings match \"$searchQuery\"",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = textSecondary,
                                        modifier = Modifier.padding(24.dp),
                                    )
                                }
                            } else {
                                SettingsSection(title = "SEARCH RESULTS (${searchMatches.size})") {
                                    searchMatches.forEachIndexed { idx, entry ->
                                        ExpressiveGroupRow(
                                            icon = entry.category.icon(),
                                            title = entry.title,
                                            subtitle = "${entry.category.title} • ${entry.subtitle}",
                                            position = groupPositionFor(idx, searchMatches.size),
                                            onClick = {
                                                isSearchOpen = false
                                                searchQuery = ""
                                                entry.onOpen()
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    activeCategory == null -> {
                        // Profile Quick Card
                        item(key = "hub_profile") {
                            SettingsSection(title = "YOUR PROFILE") {
                                Surface(
                                    shape = groupShape(GroupPosition.SINGLE),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .echoPressable(scaleOnPress = 0.985f) {
                                                nameDraft = userName
                                                avatarDraftId = avatarId
                                                showEditProfileDialog = true
                                            }
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(50.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    Brush.linearGradient(
                                                        listOf(activeAvatar.startColor, activeAvatar.endColor),
                                                    ),
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = userName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "E",
                                                color = Color.White,
                                                fontSize = 20.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                        Spacer(Modifier.width(14.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = userName,
                                                color = textPrimary,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val tasteParts = buildList {
                                                if (preferredLanguages.isNotEmpty()) add("${preferredLanguages.size} languages")
                                                if (favoriteArtists.isNotEmpty()) add("${favoriteArtists.size} artists")
                                            }
                                            val subtitle = if (tasteParts.isNotEmpty()) {
                                                "${tasteParts.joinToString(" • ")} • Tap to edit"
                                            } else {
                                                "Tap to edit name & badge"
                                            }
                                            Text(
                                                text = subtitle,
                                                color = textSecondary,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 6 Apple-Grouped Categories
                        item(key = "hub_categories") {
                            val cats = SettingsCategory.entries
                            SettingsSection(title = "PREFERENCES") {
                                cats.forEachIndexed { idx, cat ->
                                    ExpressiveGroupRow(
                                        icon = cat.icon(),
                                        title = cat.title,
                                        subtitle = cat.subtitle,
                                        position = groupPositionFor(idx, cats.size),
                                        onClick = { activeCategory = cat },
                                    )
                                }
                            }
                        }

                        // Branded Footer
                        item(key = "hub_footer") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 24.dp, vertical = 20.dp)
                                    .padding(bottom = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                EchoAcousticLogoMark(modifier = Modifier.size(28.dp))
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "${GravitLegalCatalog.APP_BRAND} • by ${GravitLegalCatalog.OWNER_NAME}",
                                    color = textPrimary,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                    color = textSecondary,
                                    style = MaterialTheme.typography.bodySmall.tabularFigures(),
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = GravitLegalCatalog.COPYRIGHT_NOTICE,
                                    color = textSecondary,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                )
                            }
                        }
                    }

                    // 1. PROFILE & THEME
                    activeCategory == SettingsCategory.PROFILE_THEME -> {
                        item(key = "cat_profile_taste") {
                            SettingsSection(title = "PROFILE & TASTE") {
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.Group,
                                    title = "Edit Name & Badge",
                                    subtitle = userName,
                                    position = groupPositionFor(0, 2),
                                    onClick = {
                                        nameDraft = userName
                                        avatarDraftId = avatarId
                                        showEditProfileDialog = true
                                    },
                                )
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Music Taste & Languages",
                                    subtitle = "Update favorite languages, sounds & artists",
                                    position = groupPositionFor(1, 2),
                                    onClick = onRestartOnboarding,
                                )
                            }
                        }

                        item(key = "cat_appearance_theme") {
                            val totalRows = 6 + if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 1 else 0
                            var rowIndex = 0
                            SettingsSection(title = "THEME & COLOR") {
                                SettingsInlineBlock(position = groupPositionFor(rowIndex++, totalRows)) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        EchoTonalIconBadge(icon = Icons.Outlined.Palette)
                                        Spacer(Modifier.width(14.dp))
                                        Column {
                                            Text(
                                                text = "Color Theme",
                                                color = MaterialTheme.colorScheme.onSurface,
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Text(
                                                text = if (isDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                                    "Matching Android Wallpaper"
                                                } else {
                                                    activeTheme.displayName
                                                },
                                                color = textSecondary,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(12.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .padding(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        AppThemeOption.entries.forEach { option ->
                                            val isSelected = activeTheme == option && !isDynamicColor
                                            val swatchPrimary = option.resolvedPrimary(isDarkMode)
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(if (isSelected) 24.dp else 14.dp))
                                                    .background(
                                                        if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                    )
                                                    .echoPressable(scaleOnPress = 0.95f, hapticOnClick = true) {
                                                        ThemeManager.setDynamicColorEnabled(false)
                                                        ThemeManager.setTheme(option)
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(18.dp)
                                                        .clip(CircleShape)
                                                        .background(Brush.linearGradient(listOf(swatchPrimary, option.gradientEnd))),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    if (isSelected) {
                                                        Icon(
                                                            imageVector = Icons.Filled.Check,
                                                            contentDescription = null,
                                                            tint = Color.White,
                                                            modifier = Modifier.size(11.dp),
                                                        )
                                                    }
                                                }
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = option.displayName,
                                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                                    style = MaterialTheme.typography.labelLarge,
                                                )
                                            }
                                        }
                                    }
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    ExpressiveGroupToggleRow(
                                        icon = Icons.Outlined.ColorLens,
                                        title = "Match Wallpaper Colors",
                                        subtitle = "Use your device wallpaper palette",
                                        checked = isDynamicColor,
                                        position = groupPositionFor(rowIndex++, totalRows),
                                        onCheckedChange = { ThemeManager.setDynamicColorEnabled(it) },
                                    )
                                }
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.DarkMode,
                                    title = "Dark Mode",
                                    subtitle = if (isDarkMode) "Dark appearance active" else "Light appearance active",
                                    checked = isDarkMode,
                                    position = groupPositionFor(rowIndex++, totalRows),
                                    onCheckedChange = { ThemeManager.setDarkMode(it) },
                                )
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.DarkMode,
                                    title = "Pure Black (OLED)",
                                    subtitle = "Use a true black background in Dark Mode",
                                    checked = isAmoledMode,
                                    position = groupPositionFor(rowIndex++, totalRows),
                                    onCheckedChange = { ThemeManager.setAmoledMode(it) },
                                )
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.Contrast,
                                    title = "Monochrome",
                                    subtitle = "Clean high-contrast grayscale look",
                                    checked = isMonochromeMode,
                                    position = groupPositionFor(rowIndex++, totalRows),
                                    onCheckedChange = { ThemeManager.setMonochromeMode(it) },
                                )
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.Contrast,
                                    title = "Translucent Glass Chrome",
                                    subtitle = "Frosted translucent headers and floating dock",
                                    checked = isLiquidGlass,
                                    position = groupPositionFor(rowIndex++, totalRows),
                                    onCheckedChange = { ThemeManager.setLiquidGlassEnabled(it) },
                                )
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.ColorLens,
                                    title = "Custom Accent Color",
                                    subtitle = if (customAccentColor != null) "Custom accent active" else "Using theme default",
                                    position = groupPositionFor(rowIndex, totalRows),
                                    onClick = { showAccentPickerDialog = true },
                                )
                            }
                        }

                        item(key = "cat_appearance_chrome") {
                            SettingsSection(title = "TEXT, MOTION & NAVIGATION") {
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.TextFields,
                                    title = "Editorial App Font",
                                    subtitle = if (useAppFont) "Using Echo custom typeface" else "Using system font",
                                    checked = useAppFont,
                                    position = groupPositionFor(0, 7),
                                    onCheckedChange = { ThemeManager.setUseAppFont(it) },
                                )
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.FormatSize,
                                    title = "Bold Text",
                                    subtitle = "Stronger text weight for easier reading",
                                    checked = boldFontEnabled,
                                    position = groupPositionFor(1, 7),
                                    onCheckedChange = { ThemeManager.setBoldFontEnabled(it) },
                                )
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.RestartAlt,
                                    title = "Reduce Motion",
                                    subtitle = "Use gentler fades instead of spring animations",
                                    checked = isReducedMotion,
                                    position = groupPositionFor(2, 7),
                                    onCheckedChange = { ThemeManager.setReducedMotion(it) },
                                )
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.ViewCarousel,
                                    title = "Minimize Nav Bar on Scroll",
                                    subtitle = "Compact the bottom tabs while scrolling feeds",
                                    checked = collapsingNavBar,
                                    position = groupPositionFor(3, 7),
                                    onCheckedChange = { SettingsManager.setCollapsingNavBar(it) },
                                )
                                SettingsInlineBlock(position = groupPositionFor(4, 7)) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        EchoTonalIconBadge(icon = Icons.Outlined.ViewCarousel)
                                        Spacer(Modifier.width(14.dp))
                                        Column {
                                            Text(
                                                text = "Navigation Bar Style",
                                                color = MaterialTheme.colorScheme.onSurface,
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Text(
                                                text = "Choose how bottom tabs appear",
                                                color = textSecondary,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(12.dp))
                                    Box(Modifier.padding(horizontal = 16.dp)) {
                                        EchoSegmentedControl(
                                            options = NavBarStyle.entries,
                                            selectedOption = navBarStyle,
                                            labelFor = {
                                                when (it) {
                                                    NavBarStyle.LIQUID_PILL -> "Glass Pill"
                                                    NavBarStyle.MATERIAL_DOCK -> "Dock"
                                                    NavBarStyle.HIDDEN -> "Hidden"
                                                }
                                            },
                                            onSelect = { SettingsManager.setNavBarStyle(it) },
                                        )
                                    }
                                }
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "App Icon",
                                    subtitle = "Change home screen icon style",
                                    position = groupPositionFor(5, 7),
                                    onClick = { showIconPickerDialog = true },
                                )
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.Language,
                                    title = "App Language",
                                    subtitle = "Choose your preferred display language",
                                    position = groupPositionFor(6, 7),
                                    onClick = { showLanguageDialog = true },
                                )
                            }
                        }
                    }

                    // 2. PLAYBACK & SOUND (Plain Human Controls + Expandable Advanced / Pro Audio)
                    activeCategory == SettingsCategory.PLAYBACK_SOUND -> {
                        item(key = "cat_playback_basics") {
                            SettingsSection(title = "SOUND & PLAYBACK") {
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.Equalizer,
                                    title = "Sound Presets & Equalizer",
                                    subtitle = "Pick a preset like Bass Boost, Vocal Clarity, or Acoustic",
                                    position = groupPositionFor(0, 7),
                                    onClick = { showEqualizerSheet = true },
                                )
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Auto-Match Sound to Genre",
                                    subtitle = "Adjust sound automatically based on what's playing",
                                    checked = autoGenreEq,
                                    position = groupPositionFor(1, 7),
                                    onCheckedChange = {
                                        SettingsManager.setAutoGenreEq(it)
                                        SettingsManager.notifyEqualizerChanged()
                                    },
                                )
                                SettingsInlineBlock(position = groupPositionFor(2, 7)) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        EchoTonalIconBadge(icon = Icons.Outlined.Tune)
                                        Spacer(Modifier.width(14.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = "Crossfade",
                                                color = MaterialTheme.colorScheme.onSurface,
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Text(
                                                text = if (crossfadeSeconds == 0) "Off — play songs end-to-end"
                                                else "Fade smoothly over ${crossfadeSeconds}s between songs",
                                                color = textSecondary,
                                                style = MaterialTheme.typography.bodySmall.tabularFigures(),
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                        ) {
                                            Text(
                                                text = if (crossfadeSeconds == 0) "Off" else "${crossfadeSeconds}s",
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                style = MaterialTheme.typography.labelMedium.tabularFigures(),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Slider(
                                        value = crossfadeSeconds.toFloat(),
                                        onValueChange = { SettingsManager.setCrossfadeSeconds(it.roundToInt()) },
                                        valueRange = 0f..12f,
                                        steps = 11,
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        colors = SliderDefaults.colors(
                                            thumbColor = primaryColor,
                                            activeTrackColor = primaryColor,
                                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        ),
                                    )
                                }
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.GraphicEq,
                                    title = "Consistent Volume",
                                    subtitle = "Balance loudness so quiet and loud songs sound even",
                                    checked = normalization,
                                    position = groupPositionFor(3, 7),
                                    onCheckedChange = { SettingsManager.setAudioNormalization(it) },
                                )
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.Radio,
                                    title = "Auto-Continue (Autoplay)",
                                    subtitle = "Keep playing similar tracks when your queue ends",
                                    checked = smartRadio,
                                    position = groupPositionFor(4, 7),
                                    onCheckedChange = { musicController.setSmartRadioEnabled(it) },
                                )
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.MusicNote,
                                    title = "Match Queue to Current Vibe",
                                    subtitle = "Keep Auto-Continue in the same genre as your song",
                                    checked = autoMatchGenre,
                                    position = groupPositionFor(5, 7),
                                    onCheckedChange = { SettingsManager.setAutoMatchGenre(it) },
                                )
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.Speed,
                                    title = "Playback Speed",
                                    subtitle = if (playbackSpeed == 1.0f) "1.0x (Normal)" else "${playbackSpeed}x",
                                    position = groupPositionFor(6, 7),
                                    onClick = { showSpeedSheet = true },
                                )
                            }
                        }

                        item(key = "cat_playback_haptics") {
                            SettingsSection(title = "FEEL & HAPTICS") {
                                SettingsInlineBlock(position = GroupPosition.SINGLE) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { hapticsController.setEnabled(!hapticsEnabled) }
                                            .padding(horizontal = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        EchoTonalIconBadge(icon = Icons.Outlined.Vibration)
                                        Spacer(Modifier.width(14.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = "Music Haptics",
                                                color = MaterialTheme.colorScheme.onSurface,
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Text(
                                                text = "Gentle vibrations synced to the rhythm",
                                                color = textSecondary,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                        Switch(
                                            checked = hapticsEnabled,
                                            onCheckedChange = { hapticsController.setEnabled(it) },
                                            colors = SwitchDefaults.colors(
                                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                                checkedTrackColor = primaryColor,
                                            ),
                                        )
                                    }
                                    if (hapticsEnabled) {
                                        Spacer(Modifier.height(10.dp))
                                        Column(
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            EchoSegmentedControl(
                                                options = HapticMode.entries,
                                                selectedOption = hapticsMode,
                                                labelFor = {
                                                    when (it) {
                                                        HapticMode.WHOLE_SONG -> "Whole Song"
                                                        HapticMode.BASS_AND_BEATS -> "Bass & Beats"
                                                        HapticMode.VOCALS_ONLY -> "Vocals"
                                                    }
                                                },
                                                onSelect = { hapticsController.setMode(it) },
                                            )
                                            EchoSegmentedControl(
                                                options = HapticIntensity.entries,
                                                selectedOption = hapticsIntensity,
                                                labelFor = { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } },
                                                onSelect = { hapticsController.setIntensity(it) },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Progressive disclosure: Advanced / Pro Audio tucked cleanly 1 level deeper
                        item(key = "cat_playback_pro_audio") {
                            SettingsSection(title = "ADVANCED / PRO AUDIO") {
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.Tune,
                                    title = "Advanced / Pro Audio",
                                    subtitle = if (showProAudioExpanded) {
                                        "Tap to collapse studio tuning & AutoMix"
                                    } else {
                                        "15-band EQ, headphone tuning, clarity & AutoMix"
                                    },
                                    position = if (showProAudioExpanded) GroupPosition.TOP else GroupPosition.SINGLE,
                                    onClick = { showProAudioExpanded = !showProAudioExpanded },
                                    trailing = {
                                        Icon(
                                            imageVector = if (showProAudioExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                            contentDescription = null,
                                            tint = textSecondary,
                                        )
                                    },
                                )
                                if (showProAudioExpanded) {
                                    ExpressiveGroupRow(
                                        icon = Icons.Outlined.Equalizer,
                                        title = "15-Band Graphic EQ",
                                        subtitle = "Fine-tune 15 frequency bands with custom presets",
                                        position = GroupPosition.MIDDLE,
                                        onClick = { showAdvancedEqSheet = true },
                                    )
                                    ExpressiveGroupRow(
                                        icon = Icons.Outlined.Tune,
                                        title = "Parametric EQ & Headphone Tuning",
                                        subtitle = "Precision filter bands & AutoEQ headphone profiles",
                                        position = GroupPosition.MIDDLE,
                                        onClick = { showParametricEqSheet = true },
                                    )
                                    ExpressiveGroupToggleRow(
                                        icon = Icons.Outlined.Headphones,
                                        title = "Auto-Tune Connected Headphones",
                                        subtitle = "Automatically apply your saved profile per device",
                                        checked = autoEqEnabled,
                                        position = GroupPosition.MIDDLE,
                                        onCheckedChange = { DspPreferences.setAutoEqEnabled(it) },
                                    )
                                    ExpressiveGroupRow(
                                        icon = Icons.Outlined.AutoAwesome,
                                        title = "Master Clarity & Loudness",
                                        subtitle = "Enhance detail and adjust loudness target",
                                        position = GroupPosition.MIDDLE,
                                        onClick = { showClaritySheet = true },
                                    )
                                    SettingsInlineBlock(position = GroupPosition.MIDDLE) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            EchoTonalIconBadge(icon = Icons.Outlined.GraphicEq)
                                            Spacer(Modifier.width(14.dp))
                                            Column {
                                                Text(
                                                    text = "Loudness Target Mode",
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    style = MaterialTheme.typography.titleMedium,
                                                )
                                                Text(
                                                    text = "Normalize per track, per album, or off",
                                                    color = textSecondary,
                                                    style = MaterialTheme.typography.bodySmall,
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        Box(Modifier.padding(horizontal = 16.dp)) {
                                            EchoSegmentedControl(
                                                options = listOf("TRACK", "ALBUM", "OFF"),
                                                selectedOption = loudnessMode,
                                                labelFor = { it.lowercase().replaceFirstChar { c -> c.uppercase() } },
                                                onSelect = { DspPreferences.setLoudnessMode(it) },
                                            )
                                        }
                                    }
                                    SettingsInlineBlock(position = GroupPosition.MIDDLE) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { AutoMixPreferences.setEnabled(!autoMixEnabled) }
                                                .padding(horizontal = 16.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            EchoTonalIconBadge(icon = Icons.Outlined.Tune)
                                            Spacer(Modifier.width(14.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    text = "AutoMix DJ Transitions",
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    style = MaterialTheme.typography.titleMedium,
                                                )
                                                Text(
                                                    text = "Beat-match & blend key transitions automatically",
                                                    color = textSecondary,
                                                    style = MaterialTheme.typography.bodySmall,
                                                )
                                            }
                                            Switch(
                                                checked = autoMixEnabled,
                                                onCheckedChange = { AutoMixPreferences.setEnabled(it) },
                                                colors = SwitchDefaults.colors(
                                                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                                    checkedTrackColor = primaryColor,
                                                ),
                                            )
                                        }
                                        if (autoMixEnabled) {
                                            Spacer(Modifier.height(10.dp))
                                            Box(Modifier.padding(horizontal = 16.dp)) {
                                                EchoSegmentedControl(
                                                    options = AutoMixMode.entries,
                                                    selectedOption = autoMixMode,
                                                    labelFor = {
                                                        when (it) {
                                                            AutoMixMode.OFF -> "Off"
                                                            AutoMixMode.SMART_CROSSFADE -> "Smart Fade"
                                                            AutoMixMode.BEATMATCH_HARMONIC -> "Beatmatch"
                                                        }
                                                    },
                                                    onSelect = { AutoMixPreferences.setMode(it) },
                                                )
                                            }
                                        }
                                    }
                                    ExpressiveGroupRow(
                                        icon = Icons.Outlined.GraphicEq,
                                        title = "Audio Signal Path",
                                        subtitle = "Inspect active codecs, sample rate & DSP chain",
                                        position = GroupPosition.BOTTOM,
                                        onClick = { showSignalPathDialog = true },
                                    )
                                }
                            }
                        }
                    }

                    // 3. LYRICS & DISPLAY
                    activeCategory == SettingsCategory.LYRICS_DISPLAY -> {
                        item(key = "cat_lyrics") {
                            SettingsSection(title = "LYRICS") {
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.Subtitles,
                                    title = "Romanized Pronunciation",
                                    subtitle = "Show readable English phonetics for regional songs",
                                    checked = lyricsUseRomanized,
                                    position = groupPositionFor(0, 4),
                                    onCheckedChange = { SettingsManager.setLyricsUseRomanized(it) },
                                )
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.Subtitles,
                                    title = "Karaoke Word Sync",
                                    subtitle = "Highlight each word in time with the music",
                                    checked = karaokeEnabled,
                                    position = groupPositionFor(1, 4),
                                    onCheckedChange = { PlayerChromePreferences.setKaraokeEnabled(it) },
                                )
                                SettingsInlineBlock(position = groupPositionFor(2, 4)) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        EchoTonalIconBadge(icon = Icons.Outlined.Subtitles)
                                        Spacer(Modifier.width(14.dp))
                                        Column {
                                            Text(
                                                text = "Lyrics Look",
                                                color = MaterialTheme.colorScheme.onSurface,
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Text(
                                                text = lyricsVisualStyle.displayName,
                                                color = textSecondary,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Box(Modifier.padding(horizontal = 16.dp)) {
                                        EchoSegmentedControl(
                                            options = LyricsVisualStyle.entries,
                                            selectedOption = lyricsVisualStyle,
                                            labelFor = { it.displayName },
                                            onSelect = { PlayerChromePreferences.setLyricsVisualStyle(it) },
                                        )
                                    }
                                }
                                SettingsInlineBlock(position = groupPositionFor(3, 4)) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        EchoTonalIconBadge(icon = Icons.Outlined.FormatSize)
                                        Spacer(Modifier.width(14.dp))
                                        Column {
                                            Text(
                                                text = "Lyrics Text Size",
                                                color = MaterialTheme.colorScheme.onSurface,
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Text(
                                                text = "Choose how large lyrics appear while playing",
                                                color = textSecondary,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(12.dp))
                                    Box(Modifier.padding(horizontal = 16.dp)) {
                                        EchoSegmentedControl(
                                            options = LyricsSizeOption.entries,
                                            selectedOption = LyricsSizeOption.fromKey(lyricsSizeTier),
                                            labelFor = { it.label },
                                            onSelect = { SettingsManager.setLyricsSizeTier(it.tierKey) },
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "cat_now_playing_display") {
                            SettingsSection(title = "NOW PLAYING DISPLAY") {
                                SettingsInlineBlock(position = groupPositionFor(0, 3)) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        EchoTonalIconBadge(icon = Icons.Outlined.GraphicEq)
                                        Spacer(Modifier.width(14.dp))
                                        Column {
                                            Text(
                                                text = "Progress Bar Style",
                                                color = MaterialTheme.colorScheme.onSurface,
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Text(
                                                text = seekbarStyle.displayName,
                                                color = textSecondary,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Box(Modifier.padding(horizontal = 16.dp)) {
                                        EchoSegmentedControl(
                                            options = SeekbarStyle.entries,
                                            selectedOption = seekbarStyle,
                                            labelFor = { it.displayName },
                                            onSelect = { PlayerChromePreferences.setSeekbarStyle(it) },
                                        )
                                    }
                                }
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.VideoLibrary,
                                    title = "Looping Artwork Video (Canvas)",
                                    subtitle = "Show animated loops behind artwork when available",
                                    checked = canvasVideoEnabled,
                                    position = groupPositionFor(1, 3),
                                    onCheckedChange = { PlayerChromePreferences.setCanvasEnabled(it) },
                                )
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.VideoLibrary,
                                    title = "Stream Canvas on Mobile Data",
                                    subtitle = "Allow looping video artwork when not on Wi-Fi",
                                    checked = canvasAllowCellular,
                                    position = groupPositionFor(2, 3),
                                    onCheckedChange = { PlayerChromePreferences.setCanvasAllowCellular(it) },
                                )
                            }
                        }
                    }

                    // 4. DOWNLOADS & STORAGE
                    activeCategory == SettingsCategory.DOWNLOADS_STORAGE -> {
                        item(key = "cat_storage") {
                            SettingsSection(title = "OFFLINE DOWNLOADS & CACHE") {
                                SettingsInlineBlock(position = groupPositionFor(0, 5)) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        EchoTonalIconBadge(icon = Icons.Outlined.CloudDownload)
                                        Spacer(Modifier.width(14.dp))
                                        Column {
                                            Text(
                                                text = "Download Audio Quality",
                                                color = MaterialTheme.colorScheme.onSurface,
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Text(
                                                text = downloadQuality.label,
                                                color = textSecondary,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier
                                            .horizontalScroll(rememberScrollState())
                                            .padding(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        DownloadQuality.entries.forEach { q ->
                                            val selected = downloadQuality == q
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(
                                                        if (selected) MaterialTheme.colorScheme.primaryContainer
                                                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                    )
                                                    .clickable { downloadManager.setDownloadQuality(q) }
                                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                            ) {
                                                Text(
                                                    text = q.label,
                                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                                    style = MaterialTheme.typography.labelMedium,
                                                )
                                            }
                                        }
                                    }
                                }
                                SettingsInlineBlock(position = groupPositionFor(1, 5)) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        EchoTonalIconBadge(icon = Icons.Outlined.FolderOpen)
                                        Spacer(Modifier.width(14.dp))
                                        Column {
                                            Text(
                                                text = "Saved Folder Layout",
                                                color = MaterialTheme.colorScheme.onSurface,
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Text(
                                                text = folderStructure.example,
                                                color = textSecondary,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier
                                            .horizontalScroll(rememberScrollState())
                                            .padding(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        DownloadFolderStructure.entries.forEach { fs ->
                                            val selected = folderStructure == fs
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(
                                                        if (selected) MaterialTheme.colorScheme.primaryContainer
                                                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                    )
                                                    .clickable { downloadManager.setFolderStructure(fs) }
                                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                            ) {
                                                Text(
                                                    text = fs.label,
                                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                                    style = MaterialTheme.typography.labelMedium,
                                                )
                                            }
                                        }
                                    }
                                }
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.FolderOpen,
                                    title = "Download Folder Location",
                                    subtitle = safTreeUri?.lastPathSegment ?: "App storage (Tap to pick SD card or folder)",
                                    position = groupPositionFor(2, 5),
                                    onClick = { safTreeLauncher.launch(null) },
                                )
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.Subtitles,
                                    title = "Save Offline Lyrics Files (.lrc)",
                                    subtitle = "Keep synced lyrics alongside downloaded songs",
                                    checked = generateLrc,
                                    position = groupPositionFor(3, 5),
                                    onCheckedChange = { downloadManager.setGenerateLrcCompanion(it) },
                                )
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.DeleteOutline,
                                    title = "Clear Audio Cache",
                                    subtitle = "$cacheFormatted cached • ${downloadedIds.size} offline songs kept",
                                    position = groupPositionFor(4, 5),
                                    onClick = { showClearCacheConfirm = true },
                                )
                            }
                        }
                    }

                    // 5. CONNECT & SOCIAL
                    activeCategory == SettingsCategory.CONNECT_SOCIAL -> {
                        item(key = "cat_social") {
                            SettingsSection(title = "CONNECT & DISCOVER") {
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.Group,
                                    title = "Listen Together (Jam)",
                                    subtitle = "Host or join a live synchronized music room",
                                    position = groupPositionFor(0, 5),
                                    onClick = onNavigateToJam,
                                )
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.Mic,
                                    title = "Identify Music",
                                    subtitle = "Listen and recognize songs playing around you",
                                    position = groupPositionFor(1, 5),
                                    onClick = onNavigateToRecognition,
                                )
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.Home,
                                    title = "Customize Home Feed",
                                    subtitle = "Choose and reorder sections on your Home tab",
                                    position = groupPositionFor(2, 5),
                                    onClick = onNavigateToHomeSections,
                                )
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.MusicNote,
                                    title = "Scrobbling Accounts",
                                    subtitle = "Connect Last.fm, Libre.fm, or ListenBrainz",
                                    position = groupPositionFor(3, 5),
                                    onClick = { showScrobbleDialog = true },
                                )
                                ExpressiveGroupToggleRow(
                                    icon = Icons.Outlined.AutoAwesome,
                                    title = "Discord Rich Presence",
                                    subtitle = if (discordState.isConnected) "Connected to Discord" else "Share what you're listening to on Discord",
                                    checked = discordState.isEnabled,
                                    position = groupPositionFor(4, 5),
                                    onCheckedChange = { discordManager.setEnabled(it) },
                                )
                            }
                        }
                    }

                    // 6. ABOUT, BACKUP & UPDATES
                    activeCategory == SettingsCategory.ABOUT_BACKUP -> {
                        item(key = "cat_backup") {
                            SettingsSection(title = "BACKUP & RESET") {
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.Backup,
                                    title = "Export Backup",
                                    subtitle = "Save your playlists, preferences & taste as JSON",
                                    position = groupPositionFor(0, 4),
                                    onClick = { exportBackupLauncher.launch("echo_backup.json") },
                                )
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.Restore,
                                    title = "Restore Backup",
                                    subtitle = "Import playlists and settings from a backup file",
                                    position = groupPositionFor(1, 4),
                                    onClick = { restoreBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                                )
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.RestartAlt,
                                    title = "Reset Music Taste",
                                    subtitle = "Recalibrate daily mixes and recommendations",
                                    position = groupPositionFor(2, 4),
                                    onClick = {
                                        EchoRecommendationEngine.clearTasteSignals()
                                        Toast.makeText(context, "Taste profile recalibrated", Toast.LENGTH_SHORT).show()
                                    },
                                )
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.DeleteOutline,
                                    title = "Reset App & Clear All Data",
                                    subtitle = "Erase playlists, downloads, cache & preferences",
                                    position = groupPositionFor(3, 4),
                                    onClick = { showResetAppConfirm = true },
                                )
                            }
                        }

                        item(key = "cat_updates") {
                            SettingsSection(title = "APP UPDATES") {
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.SystemUpdate,
                                    title = "Check for Updates",
                                    subtitle = if (isCheckingUpdate) {
                                        "Checking for updates…"
                                    } else {
                                        "Version ${BuildConfig.VERSION_NAME} • Tap to check"
                                    },
                                    position = GroupPosition.SINGLE,
                                    onClick = {
                                        if (!isCheckingUpdate) {
                                            coroutineScope.launch {
                                                isCheckingUpdate = true
                                                val result = AppUpdateManager.checkForUpdates(context, BuildConfig.VERSION_NAME)
                                                isCheckingUpdate = false
                                                result.onSuccess { update ->
                                                    if (update != null) {
                                                        availableUpdate = update
                                                    } else {
                                                        Toast.makeText(
                                                            context,
                                                            "You're on the latest version (v${BuildConfig.VERSION_NAME})",
                                                            Toast.LENGTH_SHORT,
                                                        ).show()
                                                    }
                                                }.onFailure {
                                                    Toast.makeText(context, "Unable to check updates right now", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        }
                                    },
                                )
                            }
                        }

                        item(key = "cat_legal") {
                            SettingsSection(title = "LEGAL & SECURITY") {
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.PrivacyTip,
                                    title = "Privacy Policy",
                                    subtitle = "Local-first storage, network usage & data rights",
                                    position = groupPositionFor(0, 5),
                                    onClick = { activeLegalTab = LegalDocumentTab.PRIVACY },
                                )
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.Description,
                                    title = "Terms & Conditions",
                                    subtitle = "License grant, acceptable use & liability terms",
                                    position = groupPositionFor(1, 5),
                                    onClick = { activeLegalTab = LegalDocumentTab.TERMS },
                                )
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.Copyright,
                                    title = "Copyright & DMCA Notice",
                                    subtitle = "${GravitLegalCatalog.COPYRIGHT_NOTICE} • Content rights",
                                    position = groupPositionFor(2, 5),
                                    onClick = { activeLegalTab = LegalDocumentTab.COPYRIGHT },
                                )
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.Security,
                                    title = "Data, Permissions & Security",
                                    subtitle = "App permissions, HTTPS transport & offline storage",
                                    position = groupPositionFor(3, 5),
                                    onClick = { activeLegalTab = LegalDocumentTab.PERMISSIONS },
                                )
                                ExpressiveGroupRow(
                                    icon = Icons.Outlined.Code,
                                    title = "Open-Source Licenses",
                                    subtitle = "Third-party libraries & software attributions",
                                    position = groupPositionFor(4, 5),
                                    onClick = { activeLegalTab = LegalDocumentTab.LICENSES },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditProfileDialog) {
        AlertDialog(
            onDismissRequest = { showEditProfileDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Edit Profile", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it },
                        label = { Text("Display Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Badge Color",
                        color = textSecondary,
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        PrismAvatarOption.entries.forEach { option ->
                            val selected = avatarDraftId == option.id
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(option.startColor, option.endColor)))
                                    .then(
                                        if (selected) {
                                            Modifier.border(2.dp, textPrimary, CircleShape)
                                        } else Modifier
                                    )
                                    .echoPressable(scaleOnPress = 0.90f, hapticOnClick = true) {
                                        avatarDraftId = option.id
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = option.label,
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        UserProfileManager.setUserName(nameDraft)
                        UserProfileManager.setAvatarId(avatarDraftId)
                        showEditProfileDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryColor,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditProfileDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showClearCacheConfirm) {
        AlertDialog(
            onDismissRequest = { showClearCacheConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Clear Audio Cache?", fontWeight = FontWeight.Bold) },
            text = { Text("This clears temporary streamed cache ($cacheFormatted). Your downloaded offline songs are kept.") },
            confirmButton = {
                Button(
                    onClick = {
                        SettingsManager.clearCache(context)
                        Toast.makeText(context, "Cache cleared", Toast.LENGTH_SHORT).show()
                        showClearCacheConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryColor,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showEqualizerSheet) {
        EqualizerBottomSheet(onDismiss = { showEqualizerSheet = false })
    }

    if (showAdvancedEqSheet) {
        AdvancedEqualizerSheet(onDismiss = { showAdvancedEqSheet = false })
    }

    if (showParametricEqSheet) {
        ParametricEqSheet(onDismiss = { showParametricEqSheet = false })
    }

    if (showClaritySheet) {
        ClaritySheet(onDismiss = { showClaritySheet = false })
    }

    if (showSignalPathDialog) {
        SignalPathDialog(onDismiss = { showSignalPathDialog = false })
    }

    if (showAccentPickerDialog) {
        AlertDialog(
            onDismissRequest = { showAccentPickerDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Custom Accent Color", fontWeight = FontWeight.Bold) },
            text = {
                HslColorPicker(
                    initialColor = customAccentColor,
                    onColorSelected = { ThemeManager.setCustomAccentColor(it) },
                    onPresetSelected = { ThemeManager.selectAccentPreset(it) },
                    onReset = { ThemeManager.setCustomAccentColor(null) }
                )
            },
            confirmButton = {
                TextButton(onClick = { showAccentPickerDialog = false }) {
                    Text("Done")
                }
            }
        )
    }

    if (showIconPickerDialog) {
        AlertDialog(
            onDismissRequest = { showIconPickerDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("App Icon", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LauncherIconOption.entries.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    applyLauncherIcon(context, option)
                                    showIconPickerDialog = false
                                    Toast.makeText(context, "Icon switched to ${option.label}", Toast.LENGTH_SHORT).show()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showIconPickerDialog = false }) { Text("Close") }
            }
        )
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("App Language", fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(modifier = Modifier.height(320.dp)) {
                    items(APP_LANGUAGE_OPTIONS.size) { index ->
                        val lang = APP_LANGUAGE_OPTIONS[index]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    applyAppLanguage(context, lang.tag)
                                    showLanguageDialog = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = lang.label,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) { Text("Close") }
            }
        )
    }

    if (showScrobbleDialog) {
        ScrobblerConfigDialog(
            scrobbleManager = scrobbleManager,
            onDismiss = { showScrobbleDialog = false }
        )
    }

    if (showResetAppConfirm) {
        AlertDialog(
            onDismissRequest = { showResetAppConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Reset App & Clear All Data?", fontWeight = FontWeight.Bold) },
            text = { Text("This will erase playlists, favorites, downloads, cache, and preferences. This cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        coroutineScope.launch {
                            backupRepository.resetApp(clearDownloads = true)
                            showResetAppConfirm = false
                            Toast.makeText(context, "App data reset", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Reset")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetAppConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showSpeedSheet) {
        PlaybackSpeedBottomSheet(
            musicController = musicController,
            onDismiss = { showSpeedSheet = false }
        )
    }

    availableUpdate?.let { update ->
        AppUpdateDialog(
            update = update,
            onDismiss = { availableUpdate = null }
        )
    }

    activeLegalTab?.let { tab ->
        LegalDocumentSheet(
            initialTab = tab,
            onDismiss = { activeLegalTab = null }
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(GroupGap),
    ) {
        ExpressiveSectionLabel(title)
        Spacer(Modifier.height(2.dp))
        content()
    }
}

@Composable
private fun SettingsInlineBlock(
    position: GroupPosition,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = groupShape(position),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(vertical = 14.dp)) {
            content()
        }
    }
}

@Composable
private fun ScrobblerConfigDialog(
    scrobbleManager: ScrobbleManager,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var lastFmEnabled by remember { mutableStateOf(scrobbleManager.lastFm.isEnabled) }
    var libreFmEnabled by remember { mutableStateOf(scrobbleManager.libreFm.isEnabled) }
    var listenBrainzEnabled by remember { mutableStateOf(scrobbleManager.listenBrainz.isEnabled) }
    var listenBrainzToken by remember { mutableStateOf(scrobbleManager.listenBrainz.userToken.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Scrobbling", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Last.fm", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = scrobbleManager.lastFm.username ?: "Not connected",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = lastFmEnabled,
                        onCheckedChange = {
                            lastFmEnabled = it
                            scrobbleManager.lastFm.isEnabled = it
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Libre.fm", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = scrobbleManager.libreFm.username ?: "Not connected",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = libreFmEnabled,
                        onCheckedChange = {
                            libreFmEnabled = it
                            scrobbleManager.libreFm.isEnabled = it
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("ListenBrainz", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = scrobbleManager.listenBrainz.username ?: "Token required",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = listenBrainzEnabled,
                        onCheckedChange = {
                            listenBrainzEnabled = it
                            scrobbleManager.listenBrainz.isEnabled = it
                        }
                    )
                }
                OutlinedTextField(
                    value = listenBrainzToken,
                    onValueChange = { listenBrainzToken = it },
                    label = { Text("ListenBrainz User Token") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val token = listenBrainzToken.trim()
                    if (token.isNotEmpty()) {
                        scope.launch {
                            scrobbleManager.listenBrainz.validateAndSaveToken(token)
                                .onSuccess { name ->
                                    Toast.makeText(context, "ListenBrainz connected as $name", Toast.LENGTH_SHORT).show()
                                }
                                .onFailure { err ->
                                    Toast.makeText(context, "ListenBrainz error: ${err.message}", Toast.LENGTH_SHORT).show()
                                }
                        }
                    }
                    onDismiss()
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun applyLauncherIcon(context: Context, selected: LauncherIconOption) {
    val pm = context.packageManager
    val pkg = context.packageName
    val mainComponent = ComponentName(pkg, "com.spotify.clone.MainActivity")
    pm.setComponentEnabledSetting(
        mainComponent,
        if (selected == LauncherIconOption.DEFAULT) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        },
        PackageManager.DONT_KILL_APP
    )
    LauncherIconOption.entries.forEach { option ->
        val suffix = option.aliasSuffix ?: return@forEach
        val aliasComponent = ComponentName(pkg, "com.spotify.clone$suffix")
        pm.setComponentEnabledSetting(
            aliasComponent,
            if (selected == option) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            },
            PackageManager.DONT_KILL_APP
        )
    }
}

private fun applyAppLanguage(context: Context, languageTag: String) {
    context.getSharedPreferences("echo_locale_prefs", Context.MODE_PRIVATE)
        .edit()
        .putString("app_locale_tag", languageTag)
        .apply()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val localeManager = context.getSystemService(LocaleManager::class.java)
        localeManager?.applicationLocales = if (languageTag.isBlank()) {
            LocaleList.getEmptyLocaleList()
        } else {
            LocaleList.forLanguageTags(languageTag)
        }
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

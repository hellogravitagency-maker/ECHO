package com.spotify.clone.ui.onboarding

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.data.GlobalCatalogService
import com.spotify.clone.core.data.OnboardingArtist
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.data.WorldRegion
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAccent
import com.spotify.clone.core.designsystem.EchoArtistAvatar
import com.spotify.clone.core.designsystem.EchoAvatar
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoPrismLavender
import com.spotify.clone.core.designsystem.EchoPrismRose
import com.spotify.clone.core.designsystem.EchoPrismSky
import com.spotify.clone.core.designsystem.EchoSearchField
import com.spotify.clone.core.designsystem.EchoSegmented
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.echoStaggeredEntrance
import com.spotify.clone.core.designsystem.eyebrow
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.designsystem.tabular
import com.spotify.clone.core.legal.GravitLegalCatalog
import com.spotify.clone.core.legal.LegalDocumentTab
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.profile.PrismAvatarOption
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.ui.components.EchoTextField
import com.spotify.clone.ui.components.LegalDocumentSheet
import com.spotify.clone.ui.splash.EchoAcousticLogoMark
import kotlinx.coroutines.delay

private enum class LanguageFilter(val label: String) {
    ALL("All"),
    INDIA("Indian"),
    WORLD("Global")
}

private const val STEP_COUNT = 4
private const val STEP_TASTE = 2
private const val STEP_ARTISTS = 3

private val DotSize = 6.dp
private val RingWidth = 2.dp
private val SwatchSize = 36.dp
private val LogoSize = 96.dp
private val ContentMaxWidth = 480.dp

/**
 * Four one-decision steps: Welcome, Profile, Taste, Artists. A single Filled button is pinned above
 * the bottom inset; steps cross-fade (no slide).
 */
@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = Echo.colors
    val isDarkMode by ThemeManager.isDarkMode.collectAsState()
    val accentId by ThemeManager.accentId.collectAsState()
    val customAccent by ThemeManager.customAccentColor.collectAsState()
    val isDynamicColor by ThemeManager.dynamicColorEnabled.collectAsState()
    val focusManager = LocalFocusManager.current
    val catalogService = remember { GlobalCatalogService() }

    val existingName by UserProfileManager.userName.collectAsState()
    val existingAvatar by UserProfileManager.avatarId.collectAsState()
    val existingLangs by UserProfileManager.preferredLanguages.collectAsState()
    val existingGenres by UserProfileManager.preferredGenres.collectAsState()
    val existingArtists by UserProfileManager.favoriteArtists.collectAsState()

    var currentStep by remember { mutableIntStateOf(0) }
    var nameInput by remember { mutableStateOf(if (existingName == "Listener") "" else existingName) }
    var selectedAvatarId by remember { mutableStateOf(existingAvatar) }
    var selectedLanguages by remember { mutableStateOf(existingLangs.ifEmpty { setOf("English", "Hindi", "Telugu") }) }
    var selectedGenreIds by remember {
        mutableStateOf(existingGenres.ifEmpty { setOf(MusicGenre.MELODIES.id, MusicGenre.GLOBAL_POP.id) })
    }

    var selectedArtists by remember { mutableStateOf(existingArtists) }
    var artistQuery by remember { mutableStateOf("") }
    var artistRegionFilter by remember { mutableStateOf(WorldRegion.ALL) }
    var liveArtistResults by remember { mutableStateOf<List<OnboardingArtist>>(emptyList()) }
    var activeLegalTab by remember { mutableStateOf<LegalDocumentTab?>(null) }

    // Debounced live catalog search for the Artists step (surfaces any artist worldwide).
    LaunchedEffect(artistQuery, currentStep) {
        if (currentStep != STEP_ARTISTS) return@LaunchedEffect
        val q = artistQuery.trim()
        if (q.length < 2) {
            liveArtistResults = emptyList()
            return@LaunchedEffect
        }
        delay(280L)
        val tracks = runCatching { catalogService.searchTracks(q, limit = 16) }.getOrDefault(emptyList())
        liveArtistResults = tracks
            .flatMap { tr ->
                WorldOnboardingCatalog.extractArtistTokens(tr.artistName).map { token ->
                    OnboardingArtist(
                        name = token,
                        avatarUrl = tr.coverArtUrl,
                        languages = selectedLanguages.ifEmpty { setOf("Global") },
                        genreIds = setOf(MusicGenre.inferGenre(tr).id),
                        region = WorldRegion.WORLD,
                        popularityScore = 82
                    )
                }
            }
            .distinctBy { it.name.lowercase() }
    }

    BackHandler(enabled = currentStep > 0) {
        focusManager.clearFocus()
        currentStep--
    }

    fun saveAndFinish() {
        focusManager.clearFocus()
        UserProfileManager.completeOnboarding(
            name = nameInput.trim().ifBlank { "Listener" },
            avatarId = selectedAvatarId,
            languages = selectedLanguages,
            genreIds = selectedGenreIds,
            artists = selectedArtists,
            songs = emptySet()
        )
        EchoRecommendationEngine.seedOnboardingPreferences(
            languages = selectedLanguages,
            genreIds = selectedGenreIds,
            artists = selectedArtists,
            songIds = emptySet(),
            songTracks = emptyList()
        )
        onFinished()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(c.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Box(Modifier.fillMaxWidth().height(Echo.insets.navBarHeight).padding(horizontal = Echo.spacing.s2)) {
            if (currentStep > 0) {
                EchoIconButton(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    "Back",
                    { focusManager.clearFocus(); currentStep-- },
                    style = EchoIconButtonStyle.Tinted,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
            }
            Row(
                Modifier.align(Alignment.Center).semantics { contentDescription = "Step ${currentStep + 1} of $STEP_COUNT" },
                horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val reduced = LocalReducedMotion.current
                repeat(STEP_COUNT) { index ->
                    val active = index == currentStep
                    val dot by animateColorAsState(if (active) c.accent else c.fill, EchoMotion.effectsFast(), label = "dot_$index")
                    val dotWidth by animateDpAsState(
                        targetValue = if (active) 22.dp else DotSize,
                        animationSpec = if (reduced) snap() else EchoMotion.snappy(),
                        label = "dot_w_$index",
                    )
                    Box(Modifier.size(width = dotWidth, height = DotSize).clip(CircleShape).background(dot))
                }
            }
            EchoButton(
                "Skip",
                { saveAndFinish() },
                style = EchoButtonStyle.Plain,
                size = EchoButtonSize.Compact,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }

        val reducedMotion = LocalReducedMotion.current
        AnimatedContent(
            targetState = currentStep,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(EchoMotion.ReducedMotionFade)) togetherWith fadeOut(tween(EchoMotion.Fade))
                } else {
                    val forward = targetState >= initialState
                    val enterDir = if (forward) 1 else -1
                    (fadeIn(tween(EchoMotion.Crossfade)) + slideInHorizontally(EchoMotion.smooth()) { enterDir * it / 5 }) togetherWith
                        (fadeOut(tween(EchoMotion.Fade)) + slideOutHorizontally(EchoMotion.smooth()) { -enterDir * it / 6 })
                }
            },
            modifier = Modifier.weight(1f),
            label = "onboarding_step_switch"
        ) { step ->
            when (step) {
                0 -> WelcomeStep(onOpenLegal = { activeLegalTab = it })
                1 -> ProfileStep(
                    nameInput = nameInput,
                    onNameChange = { nameInput = it },
                    selectedAvatarId = selectedAvatarId,
                    onAvatarSelect = { selectedAvatarId = it },
                    isDarkMode = isDarkMode,
                    selectedAccentId = if (customAccent == null && !isDynamicColor) accentId else null,
                    isDynamicColor = isDynamicColor,
                    onSelectAccent = { accent ->
                        ThemeManager.setDynamicColorEnabled(false)
                        ThemeManager.setAccent(accent)
                    },
                    onToggleDarkMode = { ThemeManager.setDarkMode(it) },
                    onToggleDynamicColor = { ThemeManager.setDynamicColorEnabled(it) },
                    onSubmit = { focusManager.clearFocus(); currentStep = STEP_TASTE },
                )
                STEP_TASTE -> TasteStep(
                    selectedLanguages = selectedLanguages,
                    onToggleLanguage = { lang ->
                        selectedLanguages = if (lang in selectedLanguages && selectedLanguages.size > 1) selectedLanguages - lang else selectedLanguages + lang
                    },
                    selectedGenreIds = selectedGenreIds,
                    onToggleGenre = { gid ->
                        selectedGenreIds = if (gid in selectedGenreIds && selectedGenreIds.size > 1) selectedGenreIds - gid else selectedGenreIds + gid
                    },
                )
                else -> ArtistsStep(
                    artistQuery = artistQuery,
                    onQueryChange = { artistQuery = it },
                    regionFilter = artistRegionFilter,
                    onRegionFilterChange = { artistRegionFilter = it },
                    selectedLanguages = selectedLanguages,
                    selectedGenreIds = selectedGenreIds,
                    selectedArtists = selectedArtists,
                    liveExtraArtists = liveArtistResults,
                    onToggleArtist = { name ->
                        selectedArtists = if (name in selectedArtists) selectedArtists - name else selectedArtists + name
                    },
                )
            }
        }

        val canProceed = currentStep != STEP_TASTE || selectedLanguages.isNotEmpty() || selectedGenreIds.isNotEmpty()
        val ctaText = when (currentStep) {
            0 -> "Get Started"
            STEP_ARTISTS -> if (selectedArtists.isEmpty()) "Finish" else "Start Listening (${selectedArtists.size})"
            else -> "Continue"
        }
        EchoButton(
            ctaText,
            {
                focusManager.clearFocus()
                if (currentStep < STEP_ARTISTS) currentStep++ else saveAndFinish()
            },
            enabled = canProceed,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .widthIn(max = ContentMaxWidth)
                .fillMaxWidth()
                .padding(horizontal = Echo.spacing.screenMargin, vertical = Echo.spacing.s3),
        )
    }

    activeLegalTab?.let { tab ->
        LegalDocumentSheet(initialTab = tab, onDismiss = { activeLegalTab = null })
    }
}

/** `title1` heading plus `callout` helper shared by every step. */
@Composable
private fun StepHeading(title: String, helper: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = Echo.spacing.screenMargin), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s1)) {
        Text(title, style = Echo.type.title1, color = Echo.colors.textPrimary)
        Text(helper, style = Echo.type.callout, color = Echo.colors.textSecondary)
    }
}

@Composable
private fun SectionLabel(text: String, trailing: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Echo.spacing.screenMargin),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text.uppercase(), style = Echo.type.footnote.eyebrow(), color = Echo.colors.textSecondary)
        if (trailing != null) Text(trailing, style = Echo.type.footnote.tabular(), color = Echo.colors.textSecondary)
    }
}

@Composable
private fun WelcomeStep(onOpenLegal: (LegalDocumentTab) -> Unit) {
    val c = Echo.colors
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Echo.spacing.screenMargin),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier.echoStaggeredEntrance(0),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(LogoSize * 2f)) {
                val r = size.minDimension / 2f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            EchoPrismLavender.copy(alpha = if (c.isDark) 0.22f else 0.14f),
                            EchoPrismSky.copy(alpha = if (c.isDark) 0.10f else 0.06f),
                            EchoPrismRose.copy(alpha = 0.04f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = r,
                    ),
                    radius = r,
                    center = center,
                )
            }
            EchoAcousticLogoMark(modifier = Modifier.size(LogoSize))
        }
        Spacer(Modifier.height(Echo.spacing.s5))
        Text(
            "Welcome to ECHO",
            style = Echo.type.title1,
            color = c.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.echoStaggeredEntrance(1),
        )
        Spacer(Modifier.height(Echo.spacing.s1))
        Text(
            "Let's personalize your music space.",
            style = Echo.type.callout,
            color = c.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.echoStaggeredEntrance(2),
        )
        Spacer(Modifier.height(Echo.spacing.s7))
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.echoStaggeredEntrance(3),
        ) {
            Text(
                "By continuing, you agree to ${GravitLegalCatalog.OWNER_NAME}'s",
                style = Echo.type.footnote,
                color = c.textSecondary,
                textAlign = TextAlign.Center
            )
            Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                EchoButton("Privacy Policy", { onOpenLegal(LegalDocumentTab.PRIVACY) }, style = EchoButtonStyle.Plain, size = EchoButtonSize.Compact)
                EchoButton("Terms", { onOpenLegal(LegalDocumentTab.TERMS) }, style = EchoButtonStyle.Plain, size = EchoButtonSize.Compact)
            }
            EchoButton(GravitLegalCatalog.COPYRIGHT_NOTICE, { onOpenLegal(LegalDocumentTab.COPYRIGHT) }, style = EchoButtonStyle.Plain, size = EchoButtonSize.Compact)
        }
    }
}

@Composable
private fun ProfileStep(
    nameInput: String,
    onNameChange: (String) -> Unit,
    selectedAvatarId: String,
    onAvatarSelect: (String) -> Unit,
    isDarkMode: Boolean,
    selectedAccentId: String?,
    isDynamicColor: Boolean,
    onSelectAccent: (EchoAccent) -> Unit,
    onToggleDarkMode: (Boolean) -> Unit,
    onToggleDynamicColor: (Boolean) -> Unit,
    onSubmit: () -> Unit,
) {
    val c = Echo.colors
    val activeAvatar = PrismAvatarOption.fromId(selectedAvatarId)
    val initial = nameInput.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "E"

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Echo.spacing.s5)
    ) {
        StepHeading("Make it yours", "Add your name and pick a look.")

        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
            EchoAvatar(initial, listOf(activeAvatar.startColor, activeAvatar.endColor), size = Echo.spacing.avatarLarge, contentDescription = "Your avatar")
            Row(horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s1)) {
                PrismAvatarOption.entries.forEach { option ->
                    val selected = option.id == selectedAvatarId
                    Box(
                        Modifier
                            .size(Echo.spacing.minHitArea)
                            .echoPress(haptic = EchoHapticType.Selection) { onAvatarSelect(option.id) }
                            .semantics { contentDescription = "${option.label} avatar" },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier
                                .size(Echo.spacing.iconTransportSecondary)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(option.startColor, option.endColor)))
                                .then(if (selected) Modifier.border(RingWidth, c.textPrimary, CircleShape) else Modifier)
                        )
                    }
                }
            }
        }

        EchoTextField(
            value = nameInput,
            onValueChange = onNameChange,
            placeholder = "Your name",
            imeAction = ImeAction.Done,
            capitalization = KeyboardCapitalization.Words,
            onImeAction = onSubmit,
            modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin),
        )

        Column(verticalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
            SectionLabel("Appearance")
            EchoSegmented(
                options = listOf(false, true),
                selected = isDarkMode,
                label = { if (it) "Dark" else "Light" },
                onSelect = onToggleDarkMode,
                modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
            SectionLabel("Accent color")
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Echo.spacing.s2),
                horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s1)
            ) {
                EchoAccent.entries.forEach { accent ->
                    Swatch(
                        label = accent.label.removePrefix("Echo "),
                        selected = selectedAccentId == accent.id,
                        onClick = { onSelectAccent(accent) },
                    ) {
                        Box(Modifier.size(SwatchSize).clip(CircleShape).background(if (isDarkMode) accent.spec.dark else accent.spec.light)) {
                            if (selectedAccentId == accent.id) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = if (isDarkMode) accent.spec.onDark else accent.spec.onLight,
                                    modifier = Modifier.align(Alignment.Center).size(Echo.spacing.iconInline)
                                )
                            }
                        }
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Swatch(label = "Auto", selected = isDynamicColor, onClick = { onToggleDynamicColor(!isDynamicColor) }) {
                        Box(Modifier.size(SwatchSize).clip(CircleShape).background(c.fill), contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Outlined.ColorLens,
                                contentDescription = null,
                                tint = if (isDynamicColor) c.accent else c.textSecondary,
                                modifier = Modifier.size(Echo.spacing.iconInline)
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(Echo.spacing.s2))
    }
}

/** Accent swatch with a label; the whole column is the 44 dp+ tap target. */
@Composable
private fun Swatch(label: String, selected: Boolean, onClick: () -> Unit, circle: @Composable () -> Unit) {
    val c = Echo.colors
    Column(
        Modifier
            .echoPress(haptic = EchoHapticType.Selection, onClick = onClick)
            .padding(horizontal = Echo.spacing.s2, vertical = Echo.spacing.s1)
            .semantics { this.contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Echo.spacing.s1)
    ) {
        Box(
            Modifier.then(if (selected) Modifier.border(RingWidth, c.textPrimary, CircleShape).padding(RingWidth) else Modifier.padding(RingWidth)).clip(CircleShape)
        ) { circle() }
        Text(label, style = Echo.type.caption1, color = if (selected) c.textPrimary else c.textSecondary, maxLines = 1)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TasteStep(
    selectedLanguages: Set<String>,
    onToggleLanguage: (String) -> Unit,
    selectedGenreIds: Set<String>,
    onToggleGenre: (String) -> Unit,
) {
    var langFilter by remember { mutableStateOf(LanguageFilter.ALL) }
    val visibleLanguages = remember(langFilter) {
        when (langFilter) {
            LanguageFilter.ALL -> WorldOnboardingCatalog.ALL_LANGUAGES
            LanguageFilter.INDIA -> WorldOnboardingCatalog.INDIAN_LANGUAGES
            LanguageFilter.WORLD -> WorldOnboardingCatalog.WORLD_LANGUAGES
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)
    ) {
        StepHeading("What do you listen to?", "Choose your languages and genres so we can recommend the right artists.")
        EchoSegmented(
            options = LanguageFilter.entries,
            selected = langFilter,
            label = { it.label },
            onSelect = { langFilter = it },
            modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin),
        )
        SectionLabel("Languages", "${selectedLanguages.size} selected")
        FlowRow(Modifier.padding(horizontal = Echo.spacing.screenMargin), horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
            visibleLanguages.forEach { lang -> EchoChip(lang, lang in selectedLanguages, { onToggleLanguage(lang) }) }
        }
        SectionLabel("Genres", "${selectedGenreIds.size} selected")
        FlowRow(Modifier.padding(horizontal = Echo.spacing.screenMargin), horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
            MusicGenre.selectableGenres.forEach { genre -> EchoChip(genre.shortLabel, genre.id in selectedGenreIds, { onToggleGenre(genre.id) }) }
        }
        Spacer(Modifier.height(Echo.spacing.s2))
    }
}

@Composable
private fun ArtistsStep(
    artistQuery: String,
    onQueryChange: (String) -> Unit,
    regionFilter: WorldRegion,
    onRegionFilterChange: (WorldRegion) -> Unit,
    selectedLanguages: Set<String>,
    selectedGenreIds: Set<String>,
    selectedArtists: Set<String>,
    liveExtraArtists: List<OnboardingArtist>,
    onToggleArtist: (String) -> Unit,
) {
    val c = Echo.colors

    val filtered = remember(artistQuery, regionFilter, selectedLanguages, selectedGenreIds, liveExtraArtists) {
        WorldOnboardingCatalog.optimizeArtistsForUser(
            selectedLanguages = selectedLanguages,
            selectedGenreIds = selectedGenreIds,
            selectedSongTracks = emptyList(),
            selectedArtists = emptySet(),
            extraArtists = liveExtraArtists,
            query = artistQuery,
            regionFilter = regionFilter,
            prioritizeSelectedInList = false
        )
    }

    val similarStrip = remember(selectedLanguages, selectedGenreIds, selectedArtists) {
        if (selectedArtists.isEmpty()) emptyList() else WorldOnboardingCatalog.getSimilarArtistsStrip(
            selectedLanguages = selectedLanguages,
            selectedGenreIds = selectedGenreIds,
            selectedSongTracks = emptyList(),
            selectedArtists = selectedArtists,
            limit = 8
        )
    }

    val helper = when (selectedArtists.size) {
        0 -> "Pick a few favorites, or tap Finish to skip."
        1 -> "1 artist selected"
        else -> "${selectedArtists.size} artists selected"
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)) {
        StepHeading("Follow favorite artists", helper)
        EchoSearchField(
            value = artistQuery,
            onValueChange = onQueryChange,
            placeholder = "Search artists",
            modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin),
        )
        EchoSegmented(
            options = WorldRegion.entries,
            selected = regionFilter,
            label = { if (it == WorldRegion.ALL) "For You" else it.label },
            onSelect = onRegionFilterChange,
            modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin),
        )

        if (artistQuery.isBlank() && similarStrip.isNotEmpty()) {
            SectionLabel("Similar to your picks")
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Echo.spacing.screenMargin),
                horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)
            ) {
                similarStrip.forEach { rec ->
                    EchoChip(rec.artist.name, rec.artist.name in selectedArtists, { onToggleArtist(rec.artist.name) })
                }
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(start = Echo.spacing.screenMargin, end = Echo.spacing.screenMargin, bottom = Echo.spacing.s4),
            verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4),
            horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s3),
            modifier = Modifier.fillMaxSize()
        ) {
            items(filtered, key = { it.artist.name }) { rec ->
                val artist = rec.artist
                val isSelected = artist.name in selectedArtists
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .animateItem()
                        .echoPress(haptic = EchoHapticType.Selection) { onToggleArtist(artist.name) }
                        .semantics { contentDescription = if (isSelected) "${artist.name}, selected" else artist.name }
                ) {
                    Box(contentAlignment = Alignment.BottomEnd) {
                        EchoArtistAvatar(
                            name = artist.name,
                            avatarUrl = artist.avatarUrl,
                            size = Echo.spacing.avatarLarge,
                            borderColor = if (isSelected) c.accent else androidx.compose.ui.graphics.Color.Transparent,
                            borderWidth = if (isSelected) RingWidth else 0.dp
                        )
                        androidx.compose.animation.AnimatedVisibility(
                            visible = isSelected,
                            enter = fadeIn(EchoMotion.effectsFast()) + scaleIn(EchoMotion.pop()),
                            exit = fadeOut(tween(EchoMotion.DurationPress)) + scaleOut(tween(EchoMotion.DurationPress)),
                        ) {
                            Box(
                                Modifier
                                    .size(Echo.spacing.iconDefault)
                                    .clip(CircleShape)
                                    .background(c.accent)
                                    .border(RingWidth, c.bg, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.Check, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(Echo.spacing.s3))
                            }
                        }
                    }
                    Spacer(Modifier.height(Echo.spacing.s2))
                    Text(
                        artist.name,
                        style = Echo.type.footnote,
                        color = if (isSelected) c.accent else c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

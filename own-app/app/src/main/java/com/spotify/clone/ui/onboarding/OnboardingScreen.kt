package com.spotify.clone.ui.onboarding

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.data.ArtistImageResolver
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.GlobalCatalogService
import com.spotify.clone.core.data.OnboardingArtist
import com.spotify.clone.core.data.OnboardingSong
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.data.WorldRegion
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAccent
import com.spotify.clone.core.designsystem.EchoArtistAvatar
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoAvatar
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoColors
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.EchoSearchField
import com.spotify.clone.core.designsystem.EchoSegmented
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.echoColorsFor
import com.spotify.clone.core.designsystem.echoStaggeredEntrance
import com.spotify.clone.core.designsystem.emphasized
import com.spotify.clone.core.designsystem.eyebrow
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.designsystem.tabular
import com.spotify.clone.core.legal.GravitLegalCatalog
import com.spotify.clone.core.legal.LegalDocumentTab
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.MusicMood
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.profile.PrismAvatarOption
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.ui.components.EchoTextField
import com.spotify.clone.ui.components.LegalDocumentSheet
import kotlinx.coroutines.launch
import com.spotify.clone.ui.home.HomeFeedDiskCache
import com.spotify.clone.ui.splash.EchoAcousticLogoMark
import kotlinx.coroutines.delay

private enum class LanguageFilter(val label: String) {
    ALL("All"),
    INDIA("Indian"),
    WORLD("Global")
}

private const val STEP_COUNT = 5
private const val STEP_TASTE = 2
private const val STEP_ARTISTS = 3
private const val STEP_SONGS = 4

private val DotSize = 6.dp
private val RingWidth = 2.dp
private val LogoSize = 96.dp
private val ContentMaxWidth = 480.dp

/**
 * Five one-decision steps: Welcome, Profile, Taste (Languages, Genres & Moods), Artists, and Songs.
 * A single Filled button is pinned above the bottom inset.
 */
@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = Echo.colors
    val context = LocalContext.current
    val isDarkMode by ThemeManager.isDarkMode.collectAsState()
    val focusManager = LocalFocusManager.current
    val catalogService = remember { GlobalCatalogService() }

    val existingName by UserProfileManager.userName.collectAsState()
    val existingAvatar by UserProfileManager.avatarId.collectAsState()
    val existingLangs by UserProfileManager.preferredLanguages.collectAsState()
    val existingGenres by UserProfileManager.preferredGenres.collectAsState()
    val existingMoods by UserProfileManager.preferredMoods.collectAsState()
    val existingArtists by UserProfileManager.favoriteArtists.collectAsState()
    val existingSongs by UserProfileManager.favoriteSongIds.collectAsState()

    var currentStep by remember { mutableIntStateOf(0) }
    var nameInput by remember { mutableStateOf(if (existingName == "Listener") "" else existingName) }
    var selectedAvatarId by remember { mutableStateOf(existingAvatar) }
    var selectedLanguages by remember { mutableStateOf(existingLangs.ifEmpty { setOf("English", "Hindi", "Telugu") }) }
    var selectedGenreIds by remember {
        mutableStateOf(existingGenres.ifEmpty { setOf(MusicGenre.MELODIES.id, MusicGenre.GLOBAL_POP.id) })
    }
    var selectedMoodIds by remember { mutableStateOf(existingMoods) }

    var selectedArtists by remember { mutableStateOf(existingArtists) }
    var artistQuery by remember { mutableStateOf("") }
    var artistRegionFilter by remember { mutableStateOf(WorldRegion.ALL) }
    var liveArtistResults by remember { mutableStateOf<List<OnboardingArtist>>(emptyList()) }

    var selectedSongIds by remember { mutableStateOf(existingSongs) }
    var songQuery by remember { mutableStateOf("") }
    var songRegionFilter by remember { mutableStateOf(WorldRegion.ALL) }
    var liveSongResults by remember { mutableStateOf<List<Track>>(emptyList()) }
    var liveSongCache by remember { mutableStateOf<Map<String, Track>>(emptyMap()) }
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
                        avatarUrl = ArtistImageResolver.peekCached(token) ?: tr.coverArtUrl,
                        languages = selectedLanguages.ifEmpty { setOf("Global") },
                        genreIds = setOf(MusicGenre.inferGenre(tr).id),
                        region = WorldRegion.WORLD,
                        popularityScore = 82
                    )
                }
            }
            .distinctBy { it.name.lowercase() }
    }

    // Debounced live catalog search for the Songs step.
    LaunchedEffect(songQuery, currentStep) {
        if (currentStep != STEP_SONGS) return@LaunchedEffect
        val q = songQuery.trim()
        if (q.length < 2) {
            liveSongResults = emptyList()
            return@LaunchedEffect
        }
        delay(280L)
        val tracks = runCatching { catalogService.searchTracks(q, limit = 20) }.getOrDefault(emptyList())
        liveSongResults = tracks
        if (tracks.isNotEmpty()) {
            liveSongCache = liveSongCache + tracks.associateBy { it.id }
        }
    }

    BackHandler(enabled = currentStep > 0) {
        focusManager.clearFocus()
        currentStep--
    }

    fun saveAndFinish() {
        focusManager.clearFocus()
        EchoRecommendationEngine.init(context)
        val resolvedSongTracks = selectedSongIds.mapNotNull { id ->
            WorldOnboardingCatalog.findSongById(id)?.toTrack() ?: liveSongCache[id]
        }
        UserProfileManager.completeOnboarding(
            name = nameInput.trim().ifBlank { "Listener" },
            avatarId = selectedAvatarId,
            languages = selectedLanguages,
            genreIds = selectedGenreIds,
            artists = selectedArtists,
            songs = selectedSongIds,
            moodIds = selectedMoodIds
        )
        EchoRecommendationEngine.seedOnboardingPreferences(
            languages = selectedLanguages,
            genreIds = selectedGenreIds,
            artists = selectedArtists,
            songIds = selectedSongIds,
            songTracks = resolvedSongTracks,
            moodIds = selectedMoodIds,
            resetPreviousSeeds = true
        )
        AudioRepository.forceInvalidateHomeCache()
        HomeFeedDiskCache.clear(context)
        if (resolvedSongTracks.isNotEmpty()) {
            val appCtx = context.applicationContext
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                runCatching { AudioRepository(appCtx).saveTracksAsFavorites(resolvedSongTracks) }
            }
        }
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
                    onToggleDarkMode = { ThemeManager.setDarkMode(it) },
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
                    selectedMoodIds = selectedMoodIds,
                    onToggleMood = { mid ->
                        selectedMoodIds = if (mid in selectedMoodIds) selectedMoodIds - mid else selectedMoodIds + mid
                    },
                )
                STEP_ARTISTS -> ArtistsStep(
                    artistQuery = artistQuery,
                    onQueryChange = { artistQuery = it },
                    regionFilter = artistRegionFilter,
                    onRegionFilterChange = { artistRegionFilter = it },
                    selectedLanguages = selectedLanguages,
                    selectedGenreIds = selectedGenreIds,
                    selectedMoodIds = selectedMoodIds,
                    selectedArtists = selectedArtists,
                    liveExtraArtists = liveArtistResults,
                    onToggleArtist = { name ->
                        selectedArtists = if (name in selectedArtists) selectedArtists - name else selectedArtists + name
                    },
                )
                else -> SongsStep(
                    songQuery = songQuery,
                    onQueryChange = { songQuery = it },
                    regionFilter = songRegionFilter,
                    onRegionFilterChange = { songRegionFilter = it },
                    selectedLanguages = selectedLanguages,
                    selectedGenreIds = selectedGenreIds,
                    selectedMoodIds = selectedMoodIds,
                    selectedArtists = selectedArtists,
                    selectedSongIds = selectedSongIds,
                    liveExtraTracks = liveSongResults,
                    onToggleSong = { id ->
                        selectedSongIds = if (id in selectedSongIds) selectedSongIds - id else selectedSongIds + id
                    },
                )
            }
        }

        val canProceed = currentStep != STEP_TASTE || selectedLanguages.isNotEmpty() || selectedGenreIds.isNotEmpty()
        val ctaText = when (currentStep) {
            0 -> "Get Started"
            STEP_SONGS -> if (selectedSongIds.isEmpty()) "Finish" else "Start Listening (${selectedSongIds.size})"
            else -> "Continue"
        }
        EchoButton(
            ctaText,
            {
                focusManager.clearFocus()
                if (currentStep < STEP_SONGS) currentStep++ else saveAndFinish()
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
            Modifier
                .size(LogoSize)
                .echoStaggeredEntrance(0),
            contentAlignment = Alignment.Center,
        ) {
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
    onToggleDarkMode: (Boolean) -> Unit,
    onSubmit: () -> Unit,
) {
    val c = Echo.colors
    val activeAvatar = PrismAvatarOption.fromId(selectedAvatarId)
    val trimmedName = nameInput.trim()
    val initial = trimmedName.firstOrNull()?.uppercaseChar()?.toString() ?: "E"
    val previewName = trimmedName.ifBlank { "Listener" }
    val lightPalette = remember { echoColorsFor(false, EchoAccent.Default.spec) }
    val darkPalette = remember { echoColorsFor(true, EchoAccent.Default.spec) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4),
    ) {
        Column(
            Modifier
                .widthIn(max = ContentMaxWidth)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4),
        ) {
            StepHeading("Make it yours", "Set up your display name and theme.")

            // Live Profile Card
            Column(
                Modifier
                    .padding(horizontal = Echo.spacing.screenMargin)
                    .fillMaxWidth()
                    .clip(Echo.shapes.card)
                    .background(c.surface)
                    .border(Echo.spacing.hairline, c.separator, Echo.shapes.card)
                    .padding(Echo.spacing.s4),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3),
            ) {
                EchoAvatar(
                    initial = initial,
                    gradient = listOf(activeAvatar.startColor, activeAvatar.endColor),
                    size = Echo.spacing.avatarLarge,
                    contentDescription = "Your avatar",
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = previewName,
                        style = Echo.type.title3,
                        color = if (trimmedName.isBlank()) c.textSecondary else c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "ECHO Profile · ${activeAvatar.label}",
                        style = Echo.type.caption1,
                        color = c.textSecondary,
                        maxLines = 1,
                    )
                }

                // Avatar shade selector
                Row(horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s1)) {
                    PrismAvatarOption.entries.forEach { option ->
                        val selected = option.id == selectedAvatarId
                        Box(
                            Modifier
                                .size(Echo.spacing.minHitArea)
                                .echoPress(haptic = EchoHapticType.Selection) { onAvatarSelect(option.id) }
                                .semantics {
                                    contentDescription = "${option.label} avatar"
                                    this.selected = selected
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .then(
                                        if (selected) {
                                            Modifier.border(RingWidth, c.textPrimary, CircleShape).padding(3.dp)
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clip(CircleShape)
                                    .background(option.startColor)
                                    .border(Echo.spacing.hairline, c.separator, CircleShape)
                            )
                        }
                    }
                }

                HorizontalDivider(thickness = Echo.spacing.hairline, color = c.separator)

                EchoTextField(
                    value = nameInput,
                    onValueChange = onNameChange,
                    placeholder = "Enter your name",
                    imeAction = ImeAction.Done,
                    capitalization = KeyboardCapitalization.Words,
                    onImeAction = onSubmit,
                    trailing = if (nameInput.isNotEmpty()) {
                        {
                            EchoIconButton(
                                icon = Icons.Rounded.Close,
                                contentDescription = "Clear name",
                                onClick = { onNameChange("") },
                                tint = c.textSecondary,
                            )
                        }
                    } else null,
                )
            }

            // Visual Light / Dark Theme Selector
            Column(verticalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                SectionLabel("Theme", if (isDarkMode) "Dark" else "Light")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Echo.spacing.screenMargin)
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s3),
                ) {
                    ThemePreviewCard(
                        title = "Light",
                        icon = Icons.Rounded.LightMode,
                        palette = lightPalette,
                        selected = !isDarkMode,
                        onClick = { onToggleDarkMode(false) },
                        modifier = Modifier.weight(1f),
                    )
                    ThemePreviewCard(
                        title = "Dark",
                        icon = Icons.Rounded.DarkMode,
                        palette = darkPalette,
                        selected = isDarkMode,
                        onClick = { onToggleDarkMode(true) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(Echo.spacing.s2))
        }
    }
}

@Composable
private fun ThemePreviewCard(
    title: String,
    icon: ImageVector,
    palette: EchoColors,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Echo.colors
    val borderColor by animateColorAsState(
        targetValue = if (selected) c.accent else c.separator,
        animationSpec = EchoMotion.effectsFast(),
        label = "theme_border_$title",
    )
    val previewShape = Echo.shapes.squircle(Echo.radius.r12)
    val barShape = Echo.shapes.pill

    Column(
        modifier
            .clip(Echo.shapes.card)
            .background(if (selected) c.accentFill else c.surface)
            .border(if (selected) 2.dp else Echo.spacing.hairline, borderColor, Echo.shapes.card)
            .echoPress(haptic = EchoHapticType.Selection, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                this.contentDescription = "$title theme"
            }
            .padding(Echo.spacing.s3),
        verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3),
    ) {
        // Miniature UI mockup illustrating Light vs Dark canvas
        Column(
            Modifier
                .fillMaxWidth()
                .height(84.dp)
                .clip(previewShape)
                .background(palette.bg)
                .border(Echo.spacing.hairline, palette.separator, previewShape)
                .padding(Echo.spacing.s2),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(16.dp)
                        .clip(Echo.shapes.badge)
                        .background(palette.accent)
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        Modifier
                            .width(46.dp)
                            .height(5.dp)
                            .clip(barShape)
                            .background(palette.textPrimary)
                    )
                    Box(
                        Modifier
                            .width(30.dp)
                            .height(4.dp)
                            .clip(barShape)
                            .background(palette.textSecondary.copy(alpha = 0.45f))
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(20.dp)
                        .clip(Echo.shapes.badge)
                        .background(palette.surface)
                        .border(Echo.spacing.hairline, palette.separator, Echo.shapes.badge)
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(20.dp)
                        .clip(Echo.shapes.badge)
                        .background(palette.fill)
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(barShape)
                    .background(palette.surfaceRaised)
                    .border(Echo.spacing.hairline, palette.separator, barShape)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    Modifier
                        .width(34.dp)
                        .height(4.dp)
                        .clip(barShape)
                        .background(palette.textPrimary.copy(alpha = 0.7f))
                )
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                )
            }
        }

        // Card footer: theme icon, label, and check indicator
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) c.accent else c.textSecondary,
                    modifier = Modifier.size(Echo.spacing.iconInline),
                )
                Text(
                    text = title,
                    style = if (selected) Echo.type.subhead.emphasized() else Echo.type.subhead,
                    color = c.textPrimary,
                    maxLines = 1,
                )
            }
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (selected) c.accent else Color.Transparent)
                    .then(
                        if (!selected) Modifier.border(1.5.dp, c.separator, CircleShape) else Modifier
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = c.onAccent,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TasteStep(
    selectedLanguages: Set<String>,
    onToggleLanguage: (String) -> Unit,
    selectedGenreIds: Set<String>,
    onToggleGenre: (String) -> Unit,
    selectedMoodIds: Set<String>,
    onToggleMood: (String) -> Unit,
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
        StepHeading("What do you listen to?", "Choose your languages, genres, and moods so every mix stays in sync.")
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
        SectionLabel("Moods", if (selectedMoodIds.isEmpty()) "Optional" else "${selectedMoodIds.size} selected")
        FlowRow(Modifier.padding(horizontal = Echo.spacing.screenMargin), horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
            MusicMood.entries.forEach { mood -> EchoChip(mood.title, mood.id in selectedMoodIds, { onToggleMood(mood.id) }) }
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
    selectedMoodIds: Set<String>,
    selectedArtists: Set<String>,
    liveExtraArtists: List<OnboardingArtist>,
    onToggleArtist: (String) -> Unit,
) {
    val c = Echo.colors

    val filtered = remember(artistQuery, regionFilter, selectedLanguages, selectedGenreIds, selectedMoodIds, liveExtraArtists) {
        WorldOnboardingCatalog.optimizeArtistsForUser(
            selectedLanguages = selectedLanguages,
            selectedGenreIds = selectedGenreIds,
            selectedSongTracks = emptyList(),
            selectedArtists = emptySet(),
            extraArtists = liveExtraArtists,
            query = artistQuery,
            regionFilter = regionFilter,
            prioritizeSelectedInList = false,
            selectedMoodIds = selectedMoodIds
        )
    }

    val similarStrip = remember(selectedLanguages, selectedGenreIds, selectedMoodIds, selectedArtists) {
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
                val reduced = LocalReducedMotion.current
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .animateItem()
                        .echoPress(haptic = EchoHapticType.Selection) { onToggleArtist(artist.name) }
                        .semantics {
                            contentDescription = if (isSelected) "${artist.name}, selected" else artist.name
                            this.selected = isSelected
                        }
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
                            enter = if (reduced) fadeIn(tween(EchoMotion.ReducedMotionFade)) else fadeIn(EchoMotion.effectsFast()) + scaleIn(EchoMotion.pop()),
                            exit = if (reduced) fadeOut(tween(EchoMotion.ReducedMotionFade)) else fadeOut(tween(EchoMotion.DurationPress)) + scaleOut(tween(EchoMotion.DurationPress)),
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

@Composable
private fun SongsStep(
    songQuery: String,
    onQueryChange: (String) -> Unit,
    regionFilter: WorldRegion,
    onRegionFilterChange: (WorldRegion) -> Unit,
    selectedLanguages: Set<String>,
    selectedGenreIds: Set<String>,
    selectedMoodIds: Set<String>,
    selectedArtists: Set<String>,
    selectedSongIds: Set<String>,
    liveExtraTracks: List<Track>,
    onToggleSong: (String) -> Unit,
) {
    val c = Echo.colors
    val songs = remember(
        songQuery, regionFilter, selectedLanguages, selectedGenreIds,
        selectedMoodIds, selectedArtists, liveExtraTracks
    ) {
        WorldOnboardingCatalog.optimizeSongsForUser(
            selectedLanguages = selectedLanguages,
            selectedGenreIds = selectedGenreIds,
            query = songQuery,
            regionFilter = regionFilter,
            extraTracks = liveExtraTracks,
            selectedArtists = selectedArtists,
            selectedMoodIds = selectedMoodIds
        )
    }

    val helper = when (selectedSongIds.size) {
        0 -> "Pick a few songs you love, or tap Finish to skip."
        1 -> "1 song selected"
        else -> "${selectedSongIds.size} songs selected"
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)) {
        StepHeading("Pick favorite songs", helper)
        EchoSearchField(
            value = songQuery,
            onValueChange = onQueryChange,
            placeholder = "Search songs",
            modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin),
        )
        EchoSegmented(
            options = WorldRegion.entries,
            selected = regionFilter,
            label = { if (it == WorldRegion.ALL) "For You" else it.label },
            onSelect = onRegionFilterChange,
            modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin),
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = Echo.spacing.s4),
        ) {
            items(songs.size, key = { idx -> "onb_song_${songs[idx].id}" }) { index ->
                val song = songs[index]
                val isSelected = song.id in selectedSongIds
                EchoRow(
                    leading = {
                        EchoArtworkImage(
                            imageUrl = song.coverArtUrl,
                            contentDescription = null,
                            seedKey = song.title,
                            modifier = Modifier.size(Echo.spacing.artRow).clip(Echo.shapes.thumb),
                        )
                    },
                    title = song.title,
                    subtitle = "${song.artistName} · ${MusicGenre.fromId(song.genreId).shortLabel}",
                    trailing = {
                        Box(
                            Modifier
                                .size(Echo.spacing.iconDefault)
                                .clip(CircleShape)
                                .background(if (isSelected) c.accent else Color.Transparent)
                                .then(if (!isSelected) Modifier.border(1.5.dp, c.separator, CircleShape) else Modifier),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isSelected) {
                                Icon(Icons.Filled.Check, contentDescription = "Selected", tint = c.onAccent, modifier = Modifier.size(Echo.spacing.s3))
                            }
                        }
                    },
                    onClick = { onToggleSong(song.id) },
                    showSeparator = index < songs.lastIndex,
                )
            }
        }
    }
}

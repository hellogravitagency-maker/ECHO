package com.spotify.clone.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.spotify.clone.BuildConfig
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAlert
import com.spotify.clone.core.designsystem.EchoAvatar
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoLargeTitleScaffold
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.EchoSearchField
import com.spotify.clone.core.designsystem.EchoSpacing
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.designsystem.echoContrastOn
import com.spotify.clone.core.designsystem.echoRowPress
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.legal.GravitLegalCatalog
import com.spotify.clone.core.profile.PrismAvatarOption
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.ui.common.PredictiveBackScreen
import com.spotify.clone.ui.common.adaptiveContentWidth
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import com.spotify.clone.ui.splash.EchoAcousticLogoMark

/**
 * Settings: one inset-grouped list under a large title. Root = profile cell, search, six category cells.
 * Each category is its own page of grouped sections (see SettingsPages.kt).
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalAnimationApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onRestartOnboarding: () -> Unit = {},
    onNavigateToJam: () -> Unit = {},
    onNavigateToRecognition: () -> Unit = {},
    onNavigateToHomeSections: () -> Unit = {},
    onAtRootChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val c = Echo.colors
    var activeCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
    val activeCategory = remember(activeCategoryName) {
        activeCategoryName?.let { name -> SettingsCategory.entries.firstOrNull { it.name == name } }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var returnQuery by rememberSaveable { mutableStateOf("") }
    var showEditProfile by remember { mutableStateOf(false) }

    val canStepBack = activeCategory != null || query.isNotEmpty()
    LaunchedEffect(canStepBack) {
        onAtRootChange(!canStepBack)
    }

    fun stepBack() {
        when {
            activeCategory != null -> {
                activeCategoryName = null
                if (returnQuery.isNotEmpty()) {
                    query = returnQuery
                    returnQuery = ""
                }
            }
            query.isNotEmpty() -> {
                query = ""
                returnQuery = ""
            }
            else -> onBack()
        }
    }

    val bottomPadding = LocalMiniPlayerScrollClearance.current + safeDrawingBottomPadding() + EchoSpacing.s6

    PredictiveBackScreen(
        enabled = canStepBack,
        onBack = ::stepBack,
        backgroundColor = c.bgGrouped,
        modifier = modifier.fillMaxSize(),
    ) {
        AnimatedContent(
            targetState = activeCategory,
            transitionSpec = { fadeIn(tween(EchoMotion.Fade)) togetherWith fadeOut(tween(EchoMotion.DurationPress)) },
            label = "settings_page",
        ) { category ->
            val listState = rememberLazyListState()
            EchoLargeTitleScaffold(
                title = category?.title ?: "Settings",
                onBack = ::stepBack,
                listState = listState,
            ) { padding ->
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().adaptiveContentWidth(),
                    contentPadding = PaddingValues(top = padding.calculateTopPadding() + EchoSpacing.s2, bottom = bottomPadding),
                    verticalArrangement = Arrangement.spacedBy(EchoSpacing.s5),
                ) {
                    if (category == null) {
                        rootItems(
                            query = query,
                            onQueryChange = { query = it },
                            onOpen = { selected ->
                                returnQuery = if (query.isNotBlank()) query else ""
                                query = ""
                                activeCategoryName = selected.name
                            },
                            onEditProfile = { showEditProfile = true },
                        )
                    } else {
                        item(key = category.name) {
                            when (category) {
                                SettingsCategory.PROFILE_THEME -> AppearancePage(
                                    onEditProfile = { showEditProfile = true },
                                    onRestartOnboarding = onRestartOnboarding,
                                    onHomeSections = onNavigateToHomeSections,
                                )
                                SettingsCategory.PLAYBACK_SOUND -> PlaybackPage()
                                SettingsCategory.LYRICS_DISPLAY -> LyricsPage()
                                SettingsCategory.DOWNLOADS_STORAGE -> DownloadsPage()
                                SettingsCategory.CONNECT_SOCIAL -> ConnectPage(onNavigateToJam, onNavigateToRecognition)
                                SettingsCategory.ABOUT_BACKUP -> AboutPage()
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditProfile) EditProfileAlert { showEditProfile = false }
}

private fun LazyListScope.rootItems(
    query: String,
    onQueryChange: (String) -> Unit,
    onOpen: (SettingsCategory) -> Unit,
    onEditProfile: () -> Unit,
) {
    item(key = "search") {
        Box(Modifier.fillMaxWidth().background(Echo.colors.bgGrouped).padding(horizontal = EchoSpacing.screenMargin, vertical = EchoSpacing.s2)) {
            EchoSearchField(value = query, onValueChange = onQueryChange, placeholder = "Search settings")
        }
    }
    if (query.isNotBlank()) {
        item(key = "results") {
            val matches = SettingsSearchIndex.filter { matchesSettingsQuery(it, query) }
            if (matches.isEmpty()) {
                Text(
                    "No settings match \"$query\"",
                    style = Echo.type.subhead,
                    color = Echo.colors.textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(EchoSpacing.s7),
                )
            } else {
                EchoGroupSection(header = "Results") {
                    matches.forEach { m ->
                        row(
                            icon = m.category.icon(),
                            title = m.title,
                            subtitle = m.category.title,
                            onClick = { onOpen(m.category) },
                        )
                    }
                }
            }
        }
        return
    }
    item(key = "profile") { ProfileCell(onEditProfile) }
    item(key = "personalize") {
        EchoGroupSection(header = "Personalize") {
            listOf(SettingsCategory.PROFILE_THEME, SettingsCategory.LYRICS_DISPLAY).forEach { cat ->
                row(cat.icon(), cat.title, subtitle = cat.summary, onClick = { onOpen(cat) })
            }
        }
    }
    item(key = "audio_offline") {
        EchoGroupSection(header = "Audio & Offline") {
            listOf(SettingsCategory.PLAYBACK_SOUND, SettingsCategory.DOWNLOADS_STORAGE).forEach { cat ->
                row(cat.icon(), cat.title, subtitle = cat.summary, onClick = { onOpen(cat) })
            }
        }
    }
    item(key = "connected_app") {
        EchoGroupSection(header = "Connected & App") {
            row(SettingsCategory.CONNECT_SOCIAL.icon(), SettingsCategory.CONNECT_SOCIAL.title, subtitle = SettingsCategory.CONNECT_SOCIAL.summary, onClick = { onOpen(SettingsCategory.CONNECT_SOCIAL) })
            row(SettingsCategory.ABOUT_BACKUP.icon(), SettingsCategory.ABOUT_BACKUP.title, subtitle = SettingsCategory.ABOUT_BACKUP.summary, value = "v${BuildConfig.VERSION_NAME}", onClick = { onOpen(SettingsCategory.ABOUT_BACKUP) })
        }
    }
    item(key = "footer") {
        Column(Modifier.fillMaxWidth().padding(horizontal = EchoSpacing.s6), horizontalAlignment = Alignment.CenterHorizontally) {
            EchoAcousticLogoMark(modifier = Modifier.size(EchoSpacing.iconTransportSecondary))
            Spacer(Modifier.height(EchoSpacing.s2))
            Text("${GravitLegalCatalog.APP_BRAND} · by ${GravitLegalCatalog.OWNER_NAME}", style = Echo.type.footnote, color = Echo.colors.textSecondary)
            Text("Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})", style = Echo.type.footnote.tabularFigures(), color = Echo.colors.textSecondary)
            Text(GravitLegalCatalog.COPYRIGHT_NOTICE, style = Echo.type.footnote, color = Echo.colors.textSecondary)
        }
    }
}

@Composable
private fun ProfileCell(onClick: () -> Unit) {
    val userName by UserProfileManager.userName.collectAsState()
    val avatarId by UserProfileManager.avatarId.collectAsState()
    val avatar = PrismAvatarOption.fromId(avatarId)
    EchoGroupSection {
        custom {
            Row(
                Modifier.fillMaxWidth().echoRowPress(role = Role.Button, onClickLabel = "Edit profile", onClick = onClick).padding(EchoSpacing.s4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EchoAvatar(
                    initial = userName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "E",
                    gradient = listOf(avatar.startColor, avatar.endColor),
                    size = EchoSpacing.artRowLarge,
                )
                Spacer(Modifier.width(EchoSpacing.s3))
                Column(Modifier.weight(1f)) {
                    Text(userName, style = Echo.type.headline, color = Echo.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Display name & badge color", style = Echo.type.footnote, color = Echo.colors.textSecondary, maxLines = 1)
                }
                Text("Edit", style = Echo.type.body, color = Echo.colors.accent)
            }
        }
    }
}

@Composable
internal fun EditProfileAlert(onDismiss: () -> Unit) {
    val c = Echo.colors
    val userName by UserProfileManager.userName.collectAsState()
    val avatarId by UserProfileManager.avatarId.collectAsState()
    var name by remember { mutableStateOf(userName) }
    var avatarDraft by remember { mutableStateOf(avatarId) }
    val trimmedName = name.trim()
    EchoAlert(
        onDismiss = onDismiss,
        title = "Edit Profile",
        confirmLabel = "Save",
        confirmEnabled = trimmedName.isNotEmpty(),
        onConfirm = {
            if (trimmedName.isNotEmpty()) {
                UserProfileManager.setUserName(trimmedName)
                UserProfileManager.setAvatarId(avatarDraft)
                onDismiss()
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(EchoSpacing.s3)) {
            Spacer(Modifier.height(EchoSpacing.s1))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Display Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Badge Color", style = Echo.type.footnote, color = c.textSecondary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                PrismAvatarOption.entries.forEach { option ->
                    val selected = avatarDraft == option.id
                    Box(
                        Modifier
                            .size(EchoSpacing.s8)
                            .clip(CircleShape)
                            .background(option.startColor)
                            .border(
                                if (selected) EchoSpacing.s1 / 2 else EchoSpacing.hairline,
                                if (selected) c.textPrimary else c.separator,
                                CircleShape,
                            )
                            .echoPress(haptic = EchoHapticType.Selection, role = Role.RadioButton) { avatarDraft = option.id }
                            .semantics {
                                this.selected = selected
                                contentDescription = option.label
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                Icons.Filled.Check,
                                null,
                                tint = echoContrastOn(option.startColor),
                                modifier = Modifier.size(EchoSpacing.iconInline),
                            )
                        }
                    }
                }
            }
        }
    }
}

package com.spotify.clone.ui.components

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.VoiceOverOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.EchoSheetDetent
import com.spotify.clone.core.designsystem.LivingEqualizer
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.designsystem.tabular
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.recommendation.AiDjState
import com.spotify.clone.core.recommendation.BlendTrackSource
import com.spotify.clone.core.recommendation.DjPersona
import com.spotify.clone.core.recommendation.TasteBlendEngine
import com.spotify.clone.core.recommendation.TasteMatchResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Waveform barcode rendered from the track id/title hash. */
@Composable
fun EchoScannableBarcode(
    trackId: String,
    trackTitle: String,
    tint: Color = Echo.colors.textPrimary,
    modifier: Modifier = Modifier
) {
    val c = Echo.colors
    val heights = remember(trackId, trackTitle) {
        val seed = abs("${trackId}_$trackTitle".hashCode())
        List(23) { idx ->
            when {
                idx == 0 || idx == 22 -> 0.35f
                idx == 11 -> 0.92f
                else -> 0.25f + (((seed shr (idx % 16)) xor (idx * 17)) and 0x7) / 9.5f
            }.coerceIn(0.22f, 0.95f)
        }
    }
    Row(
        modifier = modifier
            .clip(Echo.shapes.squircle(Echo.radius.r12))
            .background(c.fill)
            .padding(horizontal = Echo.spacing.s3, vertical = Echo.spacing.s3)
            .semantics { contentDescription = "ECHO code for $trackTitle" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s3)
    ) {
        Box(
            Modifier.size(Echo.spacing.iconTransportSecondary).clip(CircleShape).background(c.accent),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(Echo.spacing.iconInline))
        }
        Canvas(Modifier.weight(1f).height(Echo.spacing.iconTransportSecondary)) {
            val barWidth = (size.width / (heights.size * 1.85f)).coerceAtLeast(3f)
            val gap = (size.width - barWidth * heights.size) / (heights.size - 1).coerceAtLeast(1)
            heights.forEachIndexed { idx, ratio ->
                val barH = size.height * ratio
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(idx * (barWidth + gap), (size.height - barH) * 0.5f),
                    size = Size(barWidth, barH),
                    cornerRadius = CornerRadius(barWidth * 0.5f, barWidth * 0.5f)
                )
            }
        }
        Text("ECHO CODE", style = Echo.type.caption1, color = c.textSecondary)
    }
}

/** Single-line `fill` r12 text field for sheets and alerts (44 dp min height). */
@Composable
internal fun EchoTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Done,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    onImeAction: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = Echo.colors
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = Echo.spacing.minHitArea)
            .clip(Echo.shapes.squircle(Echo.radius.r12))
            .background(c.fill)
            .padding(start = Echo.spacing.s3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).padding(vertical = Echo.spacing.s3), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, style = Echo.type.body, color = c.textSecondary, maxLines = 1)
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = Echo.type.body.copy(color = c.textPrimary),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(capitalization = capitalization, imeAction = imeAction),
                keyboardActions = KeyboardActions(onDone = { onImeAction?.invoke() }, onSearch = { onImeAction?.invoke() }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
            )
        }
        if (trailing != null) trailing() else Box(Modifier.size(Echo.spacing.s3))
    }
}

/** Interactive AI DJ sheet. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiDjBottomSheet(
    state: AiDjState,
    onSelectPersona: (DjPersona) -> Unit,
    onToggleVoice: () -> Unit,
    onSubmitPrompt: (String) -> Unit,
    onNextSegment: () -> Unit,
    onPlayCurrentSegment: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = Echo.colors
    var promptDraft by remember(state.lastPrompt) { mutableStateOf(state.lastPrompt) }
    val activeSegment = state.segments.getOrNull(state.activeSegmentIndex)

    EchoSheet(onDismiss = onDismiss, title = "AI DJ") {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(Echo.spacing.avatarMedium).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) {
                    LivingEqualizer(isPlaying = state.isActive, barCount = 4, barColor = c.onAccent)
                }
                Column(Modifier.weight(1f).padding(start = Echo.spacing.s3)) {
                    Text(state.selectedPersona.displayName, style = Echo.type.headline, color = c.textPrimary, maxLines = 1)
                    Text(state.selectedPersona.badge, style = Echo.type.subhead, color = c.textSecondary, maxLines = 1)
                }
                EchoIconButton(
                    if (state.voiceEnabled) Icons.Rounded.RecordVoiceOver else Icons.Rounded.VoiceOverOff,
                    "Toggle DJ voice host",
                    onToggleVoice,
                    tint = if (state.voiceEnabled) c.accent else c.textSecondary,
                )
            }

            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                DjPersona.entries.forEach { persona ->
                    EchoChip(persona.displayName, state.selectedPersona == persona, { onSelectPersona(persona) })
                }
            }

            if (activeSegment != null) {
                Column(
                    Modifier.fillMaxWidth().clip(Echo.shapes.card).background(c.fill).padding(Echo.spacing.s4),
                    verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3),
                ) {
                    Text(activeSegment.blockTitle.uppercase(), style = Echo.type.caption1, color = c.accent)
                    Text("\"${activeSegment.commentary}\"", style = Echo.type.callout, color = c.textPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                        activeSegment.tracks.take(4).forEach { tr ->
                            EchoArtworkImage(
                                imageUrl = tr.coverArtUrl,
                                contentDescription = tr.title,
                                modifier = Modifier
                                    .size(Echo.spacing.artMini)
                                    .clip(Echo.shapes.thumb)
                                    .border(Echo.spacing.hairline, c.separator, Echo.shapes.thumb),
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s3)) {
                        EchoButton(
                            "Play Set (${activeSegment.tracks.size})",
                            onPlayCurrentSegment,
                            leadingIcon = Icons.Rounded.PlayArrow,
                            modifier = Modifier.weight(1f),
                        )
                        EchoButton("Next Vibe", onNextSegment, style = EchoButtonStyle.Tinted, leadingIcon = Icons.Rounded.SkipNext)
                    }
                }
            }

            EchoTextField(
                value = promptDraft,
                onValueChange = { promptDraft = it },
                placeholder = "Ask DJ for a vibe, movie, or mood...",
                imeAction = ImeAction.Send,
                onImeAction = { if (promptDraft.isNotBlank()) onSubmitPrompt(promptDraft) },
                trailing = {
                    EchoIconButton(
                        Icons.Rounded.AutoAwesome,
                        "Send prompt to DJ",
                        { if (promptDraft.isNotBlank()) onSubmitPrompt(promptDraft) },
                        tint = c.accent,
                    )
                },
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                state.suggestedPrompts.forEach { chip ->
                    EchoChip(chip, false, { promptDraft = chip; onSubmitPrompt(chip) })
                }
            }
        }
    }
}

/**
 * Self-contained host for [TasteBlendBottomSheet] that handles off-main-thread blend calculation,
 * mix balance updates, code parsing, and catalog enrichment across Discover, Create, and Library.
 */
@Composable
fun TasteBlendSheetHost(
    favorites: List<Track>,
    recentlyPlayed: List<Track>,
    catalogPool: List<Track>,
    onPlayTracks: (Track, List<Track>) -> Unit,
    onSaveBlend: ((TasteMatchResult) -> Unit)? = null,
    initialPartnerCode: String? = null,
    onDismiss: () -> Unit,
) {
    val userName by UserProfileManager.userName.collectAsState()
    val scope = rememberCoroutineScope()
    var blendJob by remember { mutableStateOf<Job?>(null) }

    val enrichedPool = remember(catalogPool, favorites, recentlyPlayed) {
        (catalogPool + favorites + recentlyPlayed + SampleCatalog.sampleTracks)
            .distinctBy { it.id }
    }
    val userShortCode = remember(favorites, recentlyPlayed) {
        TasteBlendEngine.exportUserShortCode(favorites, recentlyPlayed)
    }
    val userTasteCode = remember(favorites, recentlyPlayed, userName) {
        TasteBlendEngine.exportUserTasteCode(
            favorites = favorites,
            recentlyPlayed = recentlyPlayed,
            ownerName = userName.takeIf { it.isNotBlank() && !it.equals("Listener", ignoreCase = true) },
        )
    }

    val initialParsed = remember(initialPartnerCode) {
        initialPartnerCode?.let { TasteBlendEngine.parseTasteCodeWithName(it) }
    }

    var partnerName by remember(initialParsed) {
        mutableStateOf(initialParsed?.label ?: TasteBlendEngine.partnerPresets.first().name)
    }
    var partnerVector by remember(initialParsed) {
        mutableStateOf(initialParsed?.vector ?: TasteBlendEngine.partnerPresets.first().tasteVector)
    }
    var blendBalance by remember { mutableFloatStateOf(0.5f) }
    var activeResult by remember { mutableStateOf<TasteMatchResult?>(null) }
    var codeError by remember { mutableStateOf<String?>(null) }
    var savedSignature by remember { mutableStateOf<String?>(null) }

    fun recompute(name: String, vector: FloatArray, balance: Float) {
        blendJob?.cancel()
        blendJob = scope.launch {
            activeResult = TasteBlendEngine.computeBlendAsync(
                partnerName = name,
                partnerVector = vector,
                favorites = favorites,
                recentlyPlayed = recentlyPlayed,
                catalogPool = enrichedPool,
                blendBalance = balance,
            )
        }
    }

    LaunchedEffect(enrichedPool.size) {
        recompute(partnerName, partnerVector, blendBalance)
    }

    val currentSig = remember(activeResult) {
        activeResult?.let { "${it.partnerName}_${it.blendBalance}_${it.blendedPlaylist.tracks.size}" }
    }
    val isSaved = savedSignature != null && savedSignature == currentSig

    TasteBlendBottomSheet(
        userTasteCode = userTasteCode,
        userShortCode = userShortCode,
        activeResult = activeResult,
        onSelectPreset = { name, vector ->
            codeError = null
            partnerName = name
            partnerVector = vector
            recompute(name, vector, blendBalance)
        },
        onApplyCustomCode = { rawCode ->
            val parsed = TasteBlendEngine.parseTasteCodeWithName(rawCode)
            if (parsed == null) {
                codeError = "Enter a 6-digit code or Blend link"
            } else {
                codeError = null
                val friendLabel = parsed.label ?: "Friend"
                partnerName = friendLabel
                partnerVector = parsed.vector
                recompute(friendLabel, parsed.vector, blendBalance)
            }
        },
        onPlayBlend = { playlist ->
            if (playlist.tracks.isNotEmpty()) {
                onPlayTracks(playlist.tracks.first(), playlist.tracks)
                onDismiss()
            }
        },
        onDismiss = onDismiss,
        userName = userName,
        blendBalance = blendBalance,
        onBlendBalanceChange = { newBalance ->
            blendBalance = newBalance
            recompute(partnerName, partnerVector, newBalance)
        },
        codeError = codeError,
        onClearCodeError = { codeError = null },
        isSaved = isSaved,
        onSaveBlend = onSaveBlend?.let { saveCallback ->
            { result ->
                saveCallback(result)
                savedSignature = currentSig
            }
        },
        onPlayTrackAt = { tracks, index ->
            val chosen = tracks.getOrNull(index) ?: return@TasteBlendBottomSheet
            onPlayTracks(chosen, tracks)
            onDismiss()
        },
    )
}

/** Blend and taste-match sheet. */
@Composable
fun TasteBlendBottomSheet(
    userTasteCode: String,
    activeResult: TasteMatchResult?,
    onSelectPreset: (String, FloatArray) -> Unit,
    onApplyCustomCode: (String) -> Unit,
    onPlayBlend: (Playlist) -> Unit,
    onDismiss: () -> Unit,
    userShortCode: String = "",
    userName: String = "You",
    blendBalance: Float = 0.5f,
    onBlendBalanceChange: ((Float) -> Unit)? = null,
    codeError: String? = null,
    onClearCodeError: (() -> Unit)? = null,
    isSaved: Boolean = false,
    onSaveBlend: ((TasteMatchResult) -> Unit)? = null,
    onPlayTrackAt: ((List<Track>, Int) -> Unit)? = null,
) {
    val c = Echo.colors
    val s = Echo.spacing
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var partnerCode by remember { mutableStateOf("") }
    var justCopied by remember { mutableStateOf(false) }
    var showAllTracks by remember { mutableStateOf(false) }

    LaunchedEffect(justCopied) {
        if (justCopied) {
            delay(2_000)
            justCopied = false
        }
    }

    LaunchedEffect(activeResult?.partnerName) {
        showAllTracks = false
    }

    val userInitial = remember(userName) {
        userName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
    }

    EchoSheet(
        onDismiss = onDismiss,
        title = "Taste Blend",
        detents = setOf(EchoSheetDetent.Large),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(s.s4),
        ) {
            // 1. Clean Invite & Friend Join card
            BlendCodeCard(
                userInitial = userInitial,
                userShortCode = userShortCode,
                userInviteLink = userTasteCode,
                justCopied = justCopied,
                partnerCode = partnerCode,
                codeError = codeError,
                onCopy = {
                    clipboard.setText(AnnotatedString(userTasteCode))
                    justCopied = true
                    Toast.makeText(context, "Invite link copied", Toast.LENGTH_SHORT).show()
                },
                onShare = {
                    val codeLine = if (userShortCode.isNotBlank()) "Code: $userShortCode\n" else ""
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(
                            Intent.EXTRA_TEXT,
                            "Let's blend our music taste on ECHO!\n$codeLine$userTasteCode",
                        )
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(shareIntent, "Invite to Taste Blend"))
                    }
                },
                onPartnerCodeChange = {
                    partnerCode = it
                    onClearCodeError?.invoke()
                },
                onPasteCode = {
                    val clip = clipboard.getText()?.text?.trim().orEmpty()
                    if (clip.isNotEmpty()) {
                        partnerCode = clip
                        onClearCodeError?.invoke()
                        onApplyCustomCode(clip)
                    } else {
                        Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                    }
                },
                onApplyCode = {
                    if (partnerCode.isNotBlank()) onApplyCustomCode(partnerCode)
                },
            )

            // 2. Simple Vibe Pills
            Column(verticalArrangement = Arrangement.spacedBy(s.s2)) {
                Text("Quick Vibes", style = Echo.type.subhead, fontWeight = FontWeight.SemiBold, color = c.textSecondary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(s.s2)) {
                    items(TasteBlendEngine.partnerPresets, key = { it.id }) { preset ->
                        EchoChip(
                            text = preset.name,
                            selected = activeResult?.partnerName == preset.name,
                            onClick = { onSelectPreset(preset.name, preset.tasteVector) },
                        )
                    }
                }
            }

            // 3. Simplified Hero Result Card + Actions + Playlist Share Link
            if (activeResult != null) {
                val playlistLink = remember(activeResult.partnerName, userName) {
                    TasteBlendEngine.buildPlaylistShareLink(activeResult, userName)
                }
                BlendHeroCard(
                    userInitial = userInitial,
                    result = activeResult,
                    blendBalance = blendBalance,
                    isSaved = isSaved,
                    playlistShareLink = playlistLink,
                    onBlendBalanceChange = onBlendBalanceChange,
                    onPlayBlend = { onPlayBlend(activeResult.blendedPlaylist) },
                    onSaveBlend = onSaveBlend?.let { cb -> { cb(activeResult) } },
                    onCopyPlaylistLink = {
                        clipboard.setText(AnnotatedString(playlistLink))
                        Toast.makeText(context, "Playlist link copied", Toast.LENGTH_SHORT).show()
                    },
                    onSharePlaylistLink = {
                        val message = TasteBlendEngine.buildPlaylistShareMessage(activeResult, userName)
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, message)
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(shareIntent, "Share Blend Playlist"))
                        }
                    },
                )

                // 4. Blended Tracklist Preview
                val tracks = activeResult.blendedPlaylist.tracks
                if (tracks.isNotEmpty()) {
                    BlendTrackPreviewSection(
                        tracks = tracks,
                        trackSources = activeResult.trackSources.associate { it.track.id to it.source },
                        showAll = showAllTracks,
                        onToggleShowAll = { showAllTracks = !showAllTracks },
                        onTrackClick = { idx ->
                            if (onPlayTrackAt != null) {
                                onPlayTrackAt(tracks, idx)
                            } else {
                                val rotated = tracks.drop(idx) + tracks.take(idx)
                                onPlayBlend(activeResult.blendedPlaylist.copy(tracks = rotated))
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun BlendCodeCard(
    userInitial: String,
    userShortCode: String,
    userInviteLink: String,
    justCopied: Boolean,
    partnerCode: String,
    codeError: String?,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onPartnerCodeChange: (String) -> Unit,
    onPasteCode: () -> Unit,
    onApplyCode: () -> Unit,
) {
    val c = Echo.colors
    val s = Echo.spacing
    Column(
        Modifier
            .fillMaxWidth()
            .clip(Echo.shapes.card)
            .background(c.surfaceRaised)
            .border(0.5.dp, c.separator, Echo.shapes.card),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = s.s3, end = s.s2, top = s.s2, bottom = s.s2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(c.accentFill),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    userInitial,
                    style = Echo.type.subhead,
                    fontWeight = FontWeight.Bold,
                    color = c.accent,
                )
            }
            Column(Modifier.weight(1f).padding(horizontal = s.s3)) {
                Text(
                    if (justCopied) "Invite link copied" else "Invite a Friend",
                    style = Echo.type.subhead,
                    fontWeight = FontWeight.SemiBold,
                    color = if (justCopied) c.success else c.textPrimary,
                )
                val subtitle = if (userShortCode.isNotBlank()) "Code: $userShortCode" else userInviteLink
                Text(
                    subtitle,
                    style = Echo.type.caption1.tabular(),
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            EchoIconButton(
                icon = if (justCopied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                contentDescription = "Copy invite link",
                onClick = onCopy,
                tint = if (justCopied) c.success else c.textSecondary,
            )
            EchoIconButton(
                icon = Icons.Rounded.Share,
                contentDescription = "Share invite",
                onClick = onShare,
                tint = c.accent,
            )
        }

        HorizontalDivider(thickness = 0.5.dp, color = c.separator)

        Column(Modifier.padding(s.s3), verticalArrangement = Arrangement.spacedBy(s.s2)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(s.s2),
            ) {
                EchoTextField(
                    value = partnerCode,
                    onValueChange = onPartnerCodeChange,
                    placeholder = "6-digit code or link",
                    imeAction = ImeAction.Done,
                    onImeAction = onApplyCode,
                    modifier = Modifier.weight(1f),
                    trailing = {
                        if (partnerCode.isNotEmpty()) {
                            EchoIconButton(
                                icon = Icons.Rounded.Close,
                                contentDescription = "Clear code",
                                onClick = { onPartnerCodeChange("") },
                                tint = c.textSecondary,
                            )
                        } else {
                            Text(
                                "Paste",
                                style = Echo.type.caption1,
                                fontWeight = FontWeight.SemiBold,
                                color = c.accent,
                                modifier = Modifier
                                    .clip(Echo.shapes.pill)
                                    .clickable(onClick = onPasteCode)
                                    .padding(horizontal = s.s3, vertical = s.s2),
                            )
                        }
                    },
                )
                EchoButton(
                    text = "Join",
                    onClick = onApplyCode,
                    enabled = partnerCode.isNotBlank(),
                    style = EchoButtonStyle.Tinted,
                    size = EchoButtonSize.Compact,
                )
            }
            if (!codeError.isNullOrBlank()) {
                Text(
                    codeError,
                    style = Echo.type.caption1,
                    color = c.danger,
                    modifier = Modifier.padding(start = s.s1),
                )
            }
        }
    }
}

@Composable
private fun BlendHeroCard(
    userInitial: String,
    result: TasteMatchResult,
    blendBalance: Float,
    isSaved: Boolean,
    playlistShareLink: String,
    onBlendBalanceChange: ((Float) -> Unit)?,
    onPlayBlend: () -> Unit,
    onSaveBlend: (() -> Unit)?,
    onCopyPlaylistLink: () -> Unit,
    onSharePlaylistLink: () -> Unit,
) {
    val c = Echo.colors
    val s = Echo.spacing
    val partnerInitial = remember(result.partnerName) {
        result.partnerName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "F"
    }
    val animatedPercent by animateIntAsState(
        targetValue = result.matchPercent.coerceIn(0, 100),
        animationSpec = tween(durationMillis = 450),
        label = "blend_match_pct",
    )
    val animatedSweep by animateFloatAsState(
        targetValue = (result.matchPercent.coerceIn(0, 100) / 100f) * 360f,
        animationSpec = tween(durationMillis = 550),
        label = "blend_match_arc",
    )

    Column(
        Modifier
            .fillMaxWidth()
            .clip(Echo.shapes.card)
            .background(c.surfaceRaised)
            .border(0.5.dp, c.separator, Echo.shapes.card)
            .padding(s.s4),
        verticalArrangement = Arrangement.spacedBy(s.s3),
    ) {
        // Overlapping dual-listener header + animated ring match score
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(s.s3),
        ) {
            Box(Modifier.width(68.dp).height(42.dp), contentAlignment = Alignment.CenterStart) {
                Box(
                    Modifier
                        .offset(x = 28.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(c.fillPressed)
                        .border(2.dp, c.surfaceRaised, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        partnerInitial,
                        style = Echo.type.subhead,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary,
                        modifier = Modifier.padding(start = 5.dp),
                    )
                }
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(c.accent)
                        .border(2.dp, c.surfaceRaised, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        userInitial,
                        style = Echo.type.subhead,
                        fontWeight = FontWeight.Bold,
                        color = c.onAccent,
                    )
                }
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    result.tier.label.uppercase(),
                    style = Echo.type.caption1,
                    fontWeight = FontWeight.SemiBold,
                    color = c.accent,
                    maxLines = 1,
                )
                Text(
                    "You + ${result.partnerName}",
                    style = Echo.type.headline,
                    color = c.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                val trackColor = c.separator
                val arcColor = c.accent
                Canvas(Modifier.size(52.dp)) {
                    val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = stroke,
                    )
                    drawArc(
                        color = arcColor,
                        startAngle = -90f,
                        sweepAngle = animatedSweep,
                        useCenter = false,
                        style = stroke,
                    )
                }
                Text(
                    "$animatedPercent%",
                    style = Echo.type.subhead.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary,
                )
            }
        }

        // Balance bias pills
        if (onBlendBalanceChange != null) {
            val shortPartner = remember(result.partnerName) {
                result.partnerName.substringBefore(" ").take(10).ifBlank { "Friend" }
            }
            val options = remember(shortPartner) {
                listOf(
                    0.25f to "More You",
                    0.50f to "50 / 50",
                    0.75f to "More $shortPartner",
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(Echo.shapes.squircle(Echo.radius.r12))
                    .background(c.fill)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                options.forEach { (value, label) ->
                    val selected = abs(blendBalance - value) < 0.08f
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(Echo.shapes.squircle(Echo.radius.r12))
                            .background(if (selected) c.surface else Color.Transparent)
                            .clickable { onBlendBalanceChange(value) }
                            .padding(vertical = 7.dp, horizontal = s.s1),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            style = Echo.type.caption1,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) c.textPrimary else c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        if (result.sharedArtists.isNotEmpty()) {
            Text(
                "Featuring ${result.sharedArtists.take(3).joinToString(", ")}",
                style = Echo.type.footnote,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Primary & Save actions
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(s.s2),
        ) {
            EchoButton(
                text = "Play (${result.blendedPlaylist.tracks.size})",
                onClick = onPlayBlend,
                leadingIcon = Icons.Rounded.PlayArrow,
                modifier = Modifier.weight(1f),
            )
            if (onSaveBlend != null) {
                EchoButton(
                    text = if (isSaved) "Saved" else "Save",
                    onClick = onSaveBlend,
                    enabled = !isSaved,
                    style = EchoButtonStyle.Tinted,
                    leadingIcon = if (isSaved) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.PlaylistAdd,
                )
            }
        }

        // Clean Share Playlist Link bar
        HorizontalDivider(thickness = 0.5.dp, color = c.separator)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(Echo.shapes.squircle(Echo.radius.r12))
                .background(c.fill)
                .clickable(onClick = onCopyPlaylistLink)
                .padding(start = s.s3, end = s.s1, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(s.s2),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Playlist Link",
                    style = Echo.type.caption1,
                    fontWeight = FontWeight.Medium,
                    color = c.textSecondary,
                )
                Text(
                    playlistShareLink,
                    style = Echo.type.caption1,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            EchoIconButton(
                icon = Icons.Rounded.ContentCopy,
                contentDescription = "Copy playlist link",
                onClick = onCopyPlaylistLink,
                tint = c.textSecondary,
            )
            EchoIconButton(
                icon = Icons.Rounded.Share,
                contentDescription = "Share playlist link",
                onClick = onSharePlaylistLink,
                tint = c.accent,
            )
        }
    }
}

@Composable
private fun BlendTrackPreviewSection(
    tracks: List<Track>,
    trackSources: Map<String, BlendTrackSource>,
    showAll: Boolean,
    onToggleShowAll: () -> Unit,
    onTrackClick: (Int) -> Unit,
) {
    val c = Echo.colors
    val s = Echo.spacing
    val displayed = if (showAll) tracks else tracks.take(5)
    Column(verticalArrangement = Arrangement.spacedBy(s.s2)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "Tracks in Mix (${tracks.size})",
                style = Echo.type.headline,
                color = c.textPrimary,
            )
            if (tracks.size > 5) {
                Text(
                    if (showAll) "Show less" else "See all ${tracks.size}",
                    style = Echo.type.caption1,
                    fontWeight = FontWeight.SemiBold,
                    color = c.accent,
                    modifier = Modifier
                        .clip(Echo.shapes.pill)
                        .clickable(onClick = onToggleShowAll)
                        .padding(horizontal = s.s2, vertical = 4.dp),
                )
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(Echo.shapes.card)
                .background(c.surfaceRaised)
                .border(0.5.dp, c.separator, Echo.shapes.card),
        ) {
            displayed.forEachIndexed { idx, track ->
                val src = trackSources[track.id] ?: BlendTrackSource.SHARED
                Row(
                    Modifier
                        .fillMaxWidth()
                        .echoPress(haptic = EchoHapticType.Selection, onClick = { onTrackClick(idx) })
                        .padding(horizontal = s.s3, vertical = s.s2),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(s.s3),
                ) {
                    EchoArtworkImage(
                        imageUrl = track.coverArtUrl,
                        contentDescription = track.title,
                        modifier = Modifier.size(42.dp),
                        seedKey = track.id,
                        cornerRadius = Echo.radius.r8,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            track.title,
                            style = Echo.type.subhead,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            track.artistName,
                            style = Echo.type.caption1,
                            color = c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val badgeBg = when (src) {
                        BlendTrackSource.SHARED -> c.accentFill
                        BlendTrackSource.YOURS -> c.fill
                        BlendTrackSource.PARTNER -> c.fill
                    }
                    val badgeFg = when (src) {
                        BlendTrackSource.SHARED -> c.accent
                        BlendTrackSource.YOURS -> c.textPrimary
                        BlendTrackSource.PARTNER -> c.textSecondary
                    }
                    Text(
                        src.label,
                        style = Echo.type.caption1,
                        fontWeight = FontWeight.Medium,
                        color = badgeFg,
                        modifier = Modifier
                            .clip(Echo.shapes.pill)
                            .background(badgeBg)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                if (idx < displayed.lastIndex) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = c.separator,
                        modifier = Modifier.padding(start = s.s3 + 42.dp + s.s3),
                    )
                }
            }
        }
    }
}

/** Sound code scanner and shareable code sheet for Search and sharing. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundCodeScannerBottomSheet(
    sampleTrack: Track?,
    onSubmitCode: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Echo.colors
    val clipboard = LocalClipboardManager.current
    var codeInput by remember { mutableStateOf("") }
    val previewCode = remember(sampleTrack) {
        if (sampleTrack != null) "echo:track:${sampleTrack.title.lowercase().replace(" ", "_")}" else "echo:track:chuttamalle"
    }
    val sampleCodes = remember {
        listOf(
            "echo:track:chuttamalle" to "Chuttamalle",
            "echo:artist:Anirudh Ravichander" to "Anirudh Ravichander",
            "echo:track:blinding_lights" to "Blinding Lights",
        )
    }
    fun submit(code: String) {
        if (code.isNotBlank()) {
            onSubmitCode(code)
            onDismiss()
        }
    }

    EchoSheet(onDismiss = onDismiss, title = "Scan Sound Code") {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)) {
            Text("Open a song, artist, or playlist from an ECHO code.", style = Echo.type.subhead, color = c.textSecondary)

            if (sampleTrack != null) {
                Column(
                    Modifier.fillMaxWidth().clip(Echo.shapes.card).background(c.fill).padding(Echo.spacing.s4),
                    verticalArrangement = Arrangement.spacedBy(Echo.spacing.s2),
                ) {
                    Text("Now playing: ${sampleTrack.title}", style = Echo.type.subhead.copy(color = c.accent), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    EchoScannableBarcode(trackId = sampleTrack.id, trackTitle = sampleTrack.title, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(previewCode, style = Echo.type.footnote, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        EchoIconButton(Icons.Rounded.ContentCopy, "Copy sound code", { clipboard.setText(AnnotatedString(previewCode)) }, tint = c.accent)
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                EchoTextField(
                    value = codeInput,
                    onValueChange = { codeInput = it },
                    placeholder = "Paste echo: code or link",
                    imeAction = ImeAction.Go,
                    onImeAction = { submit(codeInput.trim()) },
                    modifier = Modifier.weight(1f),
                )
                EchoButton("Open", { submit(codeInput.trim()) }, style = EchoButtonStyle.Tinted, size = EchoButtonSize.Compact)
            }

            Text("Try a sample code", style = Echo.type.footnote, color = c.textSecondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                sampleCodes.forEach { (code, label) -> EchoChip(label, false, { submit(code) }) }
            }
        }
    }
}

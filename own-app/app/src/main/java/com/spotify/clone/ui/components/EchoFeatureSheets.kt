package com.spotify.clone.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.VoiceOverOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.LivingEqualizer
import com.spotify.clone.core.designsystem.tabular
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.recommendation.AiDjState
import com.spotify.clone.core.recommendation.DjPersona
import com.spotify.clone.core.recommendation.TasteBlendEngine
import com.spotify.clone.core.recommendation.TasteMatchResult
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

/** Blend and taste-match sheet. */
@Composable
fun TasteBlendBottomSheet(
    userTasteCode: String,
    activeResult: TasteMatchResult?,
    onSelectPreset: (String, FloatArray) -> Unit,
    onApplyCustomCode: (String) -> Unit,
    onPlayBlend: (Playlist) -> Unit,
    onDismiss: () -> Unit
) {
    val c = Echo.colors
    val clipboard = LocalClipboardManager.current
    var partnerCode by remember { mutableStateOf("") }

    EchoSheet(onDismiss = onDismiss, title = "Taste Blend") {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)) {
            Text("Make a shared playlist with a friend.", style = Echo.type.subhead, color = c.textSecondary)

            Row(
                Modifier.fillMaxWidth().clip(Echo.shapes.squircle(Echo.radius.r12)).background(c.fill).padding(start = Echo.spacing.s3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Your Blend Code", style = Echo.type.caption1, color = c.accent)
                    Text(userTasteCode, style = Echo.type.footnote, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                EchoIconButton(Icons.Rounded.ContentCopy, "Copy blend code", { clipboard.setText(AnnotatedString(userTasteCode)) }, tint = c.accent)
            }

            Text("Quick Blend Profiles", style = Echo.type.headline, color = c.textPrimary)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                TasteBlendEngine.partnerPresets.forEach { preset ->
                    EchoChip(preset.name, activeResult?.partnerName == preset.name, { onSelectPreset(preset.name, preset.tasteVector) })
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
                EchoTextField(
                    value = partnerCode,
                    onValueChange = { partnerCode = it },
                    placeholder = "Paste a friend's Blend code",
                    imeAction = ImeAction.Done,
                    onImeAction = { if (partnerCode.isNotBlank()) onApplyCustomCode(partnerCode) },
                    modifier = Modifier.weight(1f),
                )
                EchoButton(
                    "Match",
                    { if (partnerCode.isNotBlank()) onApplyCustomCode(partnerCode) },
                    style = EchoButtonStyle.Tinted,
                    size = EchoButtonSize.Compact,
                )
            }

            if (activeResult != null) {
                Column(
                    Modifier.fillMaxWidth().clip(Echo.shapes.card).background(c.fill).padding(Echo.spacing.s4),
                    verticalArrangement = Arrangement.spacedBy(Echo.spacing.s2),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(activeResult.tier.label, style = Echo.type.caption1, color = c.accent)
                            Text("You + ${activeResult.partnerName}", style = Echo.type.headline, color = c.textPrimary)
                        }
                        Text("${activeResult.matchPercent}%", style = Echo.type.title1.tabular(), color = c.accent)
                    }
                    if (activeResult.sharedArtists.isNotEmpty()) {
                        Text(
                            "Artists you both love: ${activeResult.sharedArtists.joinToString(", ")}",
                            style = Echo.type.footnote,
                            color = c.textSecondary,
                        )
                    }
                    EchoButton(
                        "Play Blend Mix (${activeResult.blendedPlaylist.tracks.size} songs)",
                        { onPlayBlend(activeResult.blendedPlaylist) },
                        leadingIcon = Icons.Rounded.PlayArrow,
                        modifier = Modifier.fillMaxWidth(),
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

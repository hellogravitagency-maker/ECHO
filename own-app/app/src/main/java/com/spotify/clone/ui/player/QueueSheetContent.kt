package com.spotify.clone.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.ShuffleOn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import com.spotify.clone.core.social.jam.JamConnectionStatus
import com.spotify.clone.core.social.jam.JamRepository
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoEmptyState
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.EchoTrackRow
import com.spotify.clone.core.designsystem.rememberEchoHaptics
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.model.PlaybackState
import com.spotify.clone.core.model.RepeatMode
import com.spotify.clone.core.model.ShuffleMode
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.recommendation.queue.SmartShuffle
import kotlin.math.abs
import kotlin.math.sign

private const val MOVE_THRESHOLD = 0.55f
private const val DRAG_LIFT_SCALE = 1.02f

/**
 * Queue (spec 4.6 / 5.6): the playing track on top, then "Up Next" rows keyed by [PlaybackState.queueSlotIds]
 * so a song queued twice keeps two stable rows. Rows drag by their handle (1:1, one `Selection` haptic per
 * step), swipe left to remove, and recommended songs from Smart Shuffle carry a tag.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheetContent(
    playbackState: PlaybackState,
    musicController: MusicController,
    onTrackClick: (Track) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = Echo.colors
    val context = LocalContext.current
    val jamState by remember { JamRepository.getInstance(context) }.roomState.collectAsState()
    val jamActive = jamState.status == JamConnectionStatus.CONNECTED && jamState.roomCode.isNotBlank()
    val activeGenreLock by musicController.activeGenreLock.collectAsState()
    val autoMatchGenre by musicController.autoMatchGenre.collectAsState()
    val autoplay by musicController.isSmartRadioEnabled.collectAsState()
    var showGenreSheet by remember { mutableStateOf(false) }

    val current = playbackState.currentTrack
    val queue = playbackState.queue
    val slotIds = playbackState.queueSlotIds
    val currentIndex = remember(queue, playbackState.queueIndex, current?.id) {
        if (playbackState.queueIndex in queue.indices) playbackState.queueIndex
        else if (current != null) queue.indexOfFirst { it.id == current.id } else -1
    }
    val upStart = if (currentIndex >= 0) currentIndex + 1 else 0
    val upcoming = remember(queue, upStart) { if (upStart < queue.size) queue.subList(upStart, queue.size) else emptyList() }
    val genre = remember(activeGenreLock, autoMatchGenre, current?.id) { musicController.getEffectiveGenre(current) }
    val shuffle = playbackState.smartShuffleMode
    val haptics = rememberEchoHaptics()

    Column(modifier.fillMaxWidth().navigationBarsPadding()) {
        if (jamActive) {
            Text(
                buildString {
                    append("Live Jam · ${jamState.roomCode} · ${jamState.participants.size} listening")
                    if (!jamState.canControlPlayback) append(" · Queue-only")
                },
                style = Echo.type.caption1,
                color = c.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = Echo.spacing.s1),
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (upcoming.isNotEmpty()) "${upcoming.size} up next, ${queue.size} in queue" else "${queue.size} in queue",
                style = Echo.type.footnote.tabularFigures(),
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            EchoIconButton(
                icon = when (shuffle) {
                    ShuffleMode.OFF -> Icons.Rounded.Shuffle
                    ShuffleMode.SHUFFLE -> Icons.Rounded.ShuffleOn
                    ShuffleMode.SMART_SHUFFLE -> Icons.Rounded.AutoAwesome
                },
                contentDescription = when (shuffle) {
                    ShuffleMode.OFF -> "Shuffle off. Tap for shuffle"
                    ShuffleMode.SHUFFLE -> "Shuffle on. Tap for smart shuffle"
                    ShuffleMode.SMART_SHUFFLE -> "Smart shuffle on. Tap to turn off"
                },
                onClick = { haptics.perform(EchoHapticType.Selection); musicController.cycleShuffleMode() },
                style = EchoIconButtonStyle.Tinted,
                tint = if (shuffle == ShuffleMode.OFF) c.textSecondary else c.accent,
            )
            EchoIconButton(
                icon = if (playbackState.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                contentDescription = when (playbackState.repeatMode) {
                    RepeatMode.OFF -> "Repeat off"
                    RepeatMode.ALL -> "Repeat all"
                    RepeatMode.ONE -> "Repeat one"
                },
                onClick = { haptics.perform(EchoHapticType.Selection); musicController.toggleRepeat() },
                style = EchoIconButtonStyle.Tinted,
                tint = if (playbackState.repeatMode == RepeatMode.OFF) c.textSecondary else c.accent,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)) {
            EchoChip(genre.shortLabel, selected = false, onClick = { showGenreSheet = true })
            if (upcoming.size > 1) EchoChip("Shuffle up next", selected = false, onClick = musicController::shuffleUpcomingQueue)
            if (upcoming.isNotEmpty()) EchoChip("Clear", selected = false, onClick = musicController::clearUpcomingQueue)
        }

        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            if (current != null) {
                item(key = "now_playing", contentType = "now_playing") {
                    Column {
                        QueueHeader("Now playing")
                        EchoTrackRow(track = current, isPlaying = playbackState.isPlaying, onClick = {}, showSeparator = false)
                    }
                }
            }
            item(key = "up_next_header", contentType = "header") { QueueHeader("Up next") }
            if (upcoming.isEmpty()) {
                item(key = "queue_empty", contentType = "empty") {
                    EchoEmptyState(
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        title = "Nothing else queued",
                        message = if (current != null) "Add songs from anywhere or keep autoplay on below." else "Play a song or add tracks to see what is next.",
                    )
                }
            }
            itemsIndexed(
                items = upcoming,
                key = { offset, track -> slotIds.getOrElse(upStart + offset) { "${track.id}#${upStart + offset}" } },
                contentType = { _, _ -> "queue_row" },
            ) { offset, track ->
                QueueRow(
                    track = track,
                    index = upStart + offset,
                    firstUpcoming = upStart,
                    lastIndex = queue.lastIndex,
                    showSeparator = offset < upcoming.lastIndex,
                    controller = musicController,
                    onClick = { musicController.playQueueIndex(upStart + offset); onTrackClick(track) },
                )
            }
            item(key = "autoplay", contentType = "autoplay") {
                EchoGroupSection(modifier = Modifier.padding(top = Echo.spacing.s4, bottom = Echo.spacing.s4)) {
                    switchRow(
                        icon = Icons.Rounded.AllInclusive,
                        title = "Autoplay similar songs",
                        subtitle = "Keep music going when the queue ends",
                        checked = autoplay,
                        onCheckedChange = musicController::setSmartRadioEnabled,
                    )
                }
            }
        }
    }

    if (showGenreSheet) {
        GenrePickerBottomSheet(musicController = musicController, onDismiss = { showGenreSheet = false })
    }
}

@Composable
private fun QueueHeader(text: String) {
    Text(
        text,
        style = Echo.type.headline,
        color = Echo.colors.textPrimary,
        modifier = Modifier.padding(top = Echo.spacing.s4, bottom = Echo.spacing.s1).semantics { contentDescription = text },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LazyItemScope.QueueRow(
    track: Track,
    index: Int,
    firstUpcoming: Int,
    lastIndex: Int,
    showSeparator: Boolean,
    controller: MusicController,
    onClick: () -> Unit,
) {
    val c = Echo.colors
    val haptics = rememberEchoHaptics()
    val currentIndex by rememberUpdatedState(index)
    val recommended = SmartShuffle.isRecommended(track)

    val dismiss = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                controller.removeFromQueue(currentIndex)
                true
            } else false
        },
    )
    LaunchedEffect(track.id, index) {
        if (dismiss.currentValue != SwipeToDismissBoxValue.Settled) dismiss.reset()
    }

    var rowHeight by remember { mutableIntStateOf(1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var pendingMove by remember { mutableStateOf(false) }
    var lastIndex0 by remember { mutableIntStateOf(index) }
    val latestFirstUpcoming by rememberUpdatedState(firstUpcoming)
    val latestLastIndex by rememberUpdatedState(lastIndex)
    LaunchedEffect(index) {
        // The list reordered under the finger: keep the row where the finger is.
        if (dragging) dragOffset -= (index - lastIndex0) * rowHeight
        lastIndex0 = index
        pendingMove = false
    }

    SwipeToDismissBox(
        state = dismiss,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = !dragging,
        modifier = Modifier
            .zIndex(if (dragging) 1f else 0f)
            .then(if (dragging) Modifier else Modifier.animateItem())
            .graphicsLayer {
                translationY = dragOffset
                val s = if (dragging) DRAG_LIFT_SCALE else 1f
                scaleX = s
                scaleY = s
            }
            .onSizeChanged { rowHeight = it.height.coerceAtLeast(1) },
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(c.danger).padding(horizontal = Echo.spacing.s5),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove from queue", tint = c.onArt)
            }
        },
    ) {
        EchoRow(
            leading = {
                EchoArtworkImage(
                    imageUrl = track.coverArtUrl,
                    contentDescription = null,
                    seedKey = "${track.title}_${track.artistName}",
                    iconSize = Echo.spacing.iconInline,
                    modifier = Modifier.size(Echo.spacing.artRow).clip(Echo.shapes.thumb),
                )
            },
            title = track.title,
            subtitle = track.artistName,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (recommended) {
                        Text(
                            "Recommended",
                            style = Echo.type.caption2,
                            color = c.accent,
                            modifier = Modifier
                                .clip(Echo.shapes.pill)
                                .background(c.accentFill)
                                .padding(horizontal = Echo.spacing.s2, vertical = Echo.spacing.s1),
                        )
                    }
                    EchoIconButton(
                        Icons.Rounded.Close,
                        if (recommended) "Remove recommended song" else "Remove from queue",
                        onClick = { controller.removeFromQueue(index) },
                        tint = c.textSecondary,
                    )
                    Box(
                        Modifier
                            .size(Echo.spacing.minHitArea)
                            .semantics { contentDescription = "Reorder" }
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { dragging = true },
                                    onDragEnd = { dragging = false; dragOffset = 0f },
                                    onDragCancel = { dragging = false; dragOffset = 0f },
                                    onDrag = { change, delta ->
                                        change.consume()
                                        dragOffset += delta.y
                                        if (!pendingMove && abs(dragOffset) > rowHeight * MOVE_THRESHOLD) {
                                            val target = currentIndex + sign(dragOffset).toInt()
                                            if (target in latestFirstUpcoming..latestLastIndex) {
                                                pendingMove = true
                                                haptics.perform(EchoHapticType.Selection)
                                                controller.moveQueueItem(currentIndex, target)
                                            }
                                        }
                                    },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.DragHandle, contentDescription = null, tint = c.textTertiary)
                    }
                }
            },
            onClick = onClick,
            showSeparator = showSeparator,
            modifier = Modifier.background(c.surface),
        )
    }
}

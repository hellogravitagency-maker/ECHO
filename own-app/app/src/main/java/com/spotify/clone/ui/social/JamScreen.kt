package com.spotify.clone.ui.social

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicVideo
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAction
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoAvatar
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoEmptyState
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoIconButtonStyle
import com.spotify.clone.core.designsystem.EchoNavBar
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.EchoSearchField
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.designsystem.echoPress
import com.spotify.clone.core.designsystem.tabular
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.social.jam.JamChatMessage
import com.spotify.clone.core.social.jam.JamConnectionStatus
import com.spotify.clone.core.social.jam.JamParticipationMode
import com.spotify.clone.core.social.jam.JamProtocol
import com.spotify.clone.core.social.jam.JamRepository
import com.spotify.clone.core.social.jam.JamRoomState
import com.spotify.clone.ui.components.EchoTextField
import com.spotify.clone.ui.player.SyncedVideoPlayer
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CollapseDistance = 52.dp
private const val TAB_QUEUE = 0
private const val TAB_CHAT = 1

@Composable
fun JamScreen(
    musicController: MusicController? = null,
    currentTrack: Track? = null,
    onNavigateBack: () -> Unit = {},
    onOpenPlayer: () -> Unit = {}
) {
    val context = LocalContext.current
    val c = Echo.colors
    val jamRepository = remember { JamRepository.getInstance(context) }
    val state by jamRepository.roomState.collectAsState()
    val nearbySessions by jamRepository.nearbySessions.collectAsState()
    val playbackState = musicController?.playbackState?.collectAsState()?.value
    val playbackSpeed = musicController?.playbackSpeed?.collectAsState()?.value ?: 1.0f

    var displayNameInput by remember(state.localUserName) { mutableStateOf(state.localUserName) }
    var allowGuestControls by remember { mutableStateOf(false) }
    var joinCodeInput by remember { mutableStateOf("") }
    var useCustomServer by remember { mutableStateOf(false) }
    var serverUrlInput by remember { mutableStateOf("") }
    var showAdvancedSheet by remember { mutableStateOf(false) }

    var activeTab by remember { mutableIntStateOf(TAB_QUEUE) }
    var lastSeenChatCount by remember { mutableIntStateOf(0) }
    var chatInput by remember { mutableStateOf("") }
    var showAddSongSheet by remember { mutableStateOf(false) }
    var showPeopleSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    val inRoom = state.roomCode.isNotBlank() &&
        (state.status == JamConnectionStatus.CONNECTED || state.status == JamConnectionStatus.AWAITING_APPROVAL)
    val isConnecting = state.status == JamConnectionStatus.CONNECTING
    val activeTrack = currentTrack ?: playbackState?.currentTrack

    var prevStatus by remember { mutableStateOf(state.status) }
    LaunchedEffect(state.status) {
        if (prevStatus == JamConnectionStatus.AWAITING_APPROVAL && state.status == JamConnectionStatus.CONNECTED) {
            Toast.makeText(context, "Host approved your request! Joined Jam ${state.roomCode}", Toast.LENGTH_SHORT).show()
        }
        prevStatus = state.status
    }

    LaunchedEffect(activeTab, state.chatMessages.size) {
        if (activeTab == TAB_CHAT) {
            lastSeenChatCount = state.chatMessages.size
        }
    }
    val unreadChatCount = (state.chatMessages.size - lastSeenChatCount).coerceAtLeast(0)

    DisposableEffect(inRoom) {
        if (!inRoom) jamRepository.startNearbyDiscovery()
        else jamRepository.stopNearbyDiscovery()
        onDispose { jamRepository.stopNearbyDiscovery() }
    }

    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + Echo.insets.navBarHeight
    val lobbyScroll = rememberScrollState()
    val chatListState = rememberLazyListState()
    val queueListState = rememberLazyListState()
    val collapsePx = with(LocalDensity.current) { CollapseDistance.toPx() }
    val progress = remember(inRoom, lobbyScroll, queueListState, activeTab, collapsePx) {
        {
            when {
                !inRoom -> (lobbyScroll.value / collapsePx).coerceIn(0f, 1f)
                activeTab == TAB_QUEUE -> {
                    if (queueListState.firstVisibleItemIndex == 0) {
                        (queueListState.firstVisibleItemScrollOffset / collapsePx).coerceIn(0f, 1f)
                    } else 1f
                }
                else -> 1f
            }
        }
    }

    LaunchedEffect(state.chatMessages.size, activeTab) {
        if (activeTab == TAB_CHAT && state.chatMessages.isNotEmpty()) {
            chatListState.animateScrollToItem(state.chatMessages.lastIndex)
        }
    }

    val onPrevAction = {
        if (musicController != null) musicController.skipPrevious()
        else jamRepository.requestSkipPrevious()
    }
    val onTogglePlayAction = {
        if (musicController != null) {
            musicController.togglePlayPause()
        } else {
            val currentPosMs = JamProtocol.extrapolatePositionMs(
                positionMs = state.positionMs,
                stateTimestampMs = state.stateTimestampMs,
                isPlaying = state.isPlaying,
                clockOffsetMs = state.clockOffsetMs,
                durationMs = state.currentTrack?.durationMs ?: 0L
            )
            jamRepository.requestTogglePlay(!state.isPlaying, currentPosMs)
        }
    }
    val onNextAction = {
        if (musicController != null) musicController.skipNext()
        else jamRepository.requestSkipNext()
    }
    val onSeekAction: (Long) -> Unit = { pos ->
        if (musicController != null) musicController.seekTo(pos)
        else jamRepository.requestSeek(pos)
    }
    val onToggleVideoAction = {
        if ((state.currentTrack ?: activeTrack) == null) {
            Toast.makeText(context, "Play or add a song first to watch its video", Toast.LENGTH_SHORT).show()
        } else {
            jamRepository.setVideoEnabled(!state.isVideoEnabled)
        }
    }

    Box(Modifier.fillMaxSize().background(c.bgGrouped)) {
        if (!inRoom) {
            // Simple, uncluttered pre-join lobby
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(lobbyScroll)
                    .padding(top = topInset, bottom = Echo.spacing.s6)
                    .navigationBarsPadding()
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)
            ) {
                Column(Modifier.padding(horizontal = Echo.spacing.screenMargin)) {
                    Text("Listen Together", style = Echo.type.largeTitle, color = c.textPrimary)
                    Text(
                        "Listen and watch music videos in sync with friends",
                        style = Echo.type.callout,
                        color = c.textSecondary,
                    )
                }

                Column(
                    Modifier
                        .padding(horizontal = Echo.spacing.screenMargin)
                        .fillMaxWidth()
                        .clip(Echo.shapes.card)
                        .background(c.surface)
                        .padding(Echo.spacing.s4),
                    verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Start a Jam", style = Echo.type.title3, color = c.textPrimary)
                        Text("Wi-Fi & Online", style = Echo.type.caption1, color = c.accent)
                    }
                    EchoTextField(
                        value = displayNameInput,
                        onValueChange = { displayNameInput = it },
                        placeholder = "Your display name",
                        capitalization = KeyboardCapitalization.Words,
                    )
                    EchoGroupSection {
                        switchRow(
                            icon = Icons.Rounded.Tune,
                            title = "Guests can control playback",
                            checked = allowGuestControls,
                            onCheckedChange = { allowGuestControls = it },
                            subtitle = if (allowGuestControls) {
                                "Joined friends can play, pause, skip & queue"
                            } else {
                                "Only you control playback; guests can add songs"
                            },
                        )
                    }
                    EchoButton(
                        text = "Start a Jam",
                        onClick = {
                            val pos = musicController?.positionState?.value?.currentPositionMs ?: 0L
                            jamRepository.createRoom(
                                serverUrl = if (useCustomServer) serverUrlInput else "",
                                hostName = displayNameInput,
                                guestControlsEnabled = allowGuestControls,
                                initialTrack = activeTrack,
                                initialQueue = playbackState?.queue.orEmpty(),
                                initialQueueIndex = playbackState?.queueIndex ?: 0,
                                initialPositionMs = pos,
                                initialPlaying = playbackState?.isPlaying == true
                            )
                        },
                        leadingIcon = Icons.Rounded.Group,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (nearbySessions.isNotEmpty()) {
                    EchoGroupSection(header = "Nearby on Wi-Fi") {
                        nearbySessions.forEach { session ->
                            val subtitle = if (session.trackTitle.isNotBlank()) {
                                "${session.trackTitle} · ${session.participantCount} listening"
                            } else {
                                "${session.participantCount} listening"
                            }
                            row(
                                icon = Icons.Rounded.WifiTethering,
                                title = "${session.hostName}'s Jam (${session.roomCode})",
                                subtitle = subtitle,
                                value = "Join",
                                onClick = { jamRepository.joinNearbySession(session, displayNameInput) },
                            )
                        }
                    }
                } else {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Echo.spacing.screenMargin),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)
                    ) {
                        Icon(
                            Icons.Rounded.WifiTethering,
                            contentDescription = null,
                            tint = c.textTertiary,
                            modifier = Modifier.size(Echo.spacing.iconInline)
                        )
                        Text(
                            "Scanning Wi-Fi for nearby Jams…",
                            style = Echo.type.footnote,
                            color = c.textSecondary
                        )
                    }
                }

                Column(
                    Modifier
                        .padding(horizontal = Echo.spacing.screenMargin)
                        .fillMaxWidth()
                        .clip(Echo.shapes.card)
                        .background(c.surface)
                        .padding(Echo.spacing.s4),
                    verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)
                ) {
                    Text("Join a Friend", style = Echo.type.title3, color = c.textPrimary)
                    EchoTextField(
                        value = joinCodeInput,
                        onValueChange = {
                            joinCodeInput = it
                            if (state.errorMessage != null) jamRepository.clearError()
                        },
                        placeholder = "6-letter room code or invite link",
                        capitalization = KeyboardCapitalization.Characters,
                        onImeAction = {
                            if (!isConnecting && joinCodeInput.trim().length >= 4) {
                                jamRepository.joinRoom(
                                    roomCodeOrInvite = joinCodeInput,
                                    serverUrl = if (useCustomServer) serverUrlInput else "",
                                    userName = displayNameInput
                                )
                            }
                        }
                    )
                    EchoButton(
                        text = if (isConnecting) "Joining ${state.roomCode}…" else "Join Jam",
                        onClick = {
                            jamRepository.joinRoom(
                                roomCodeOrInvite = joinCodeInput,
                                serverUrl = if (useCustomServer) serverUrlInput else "",
                                userName = displayNameInput
                            )
                        },
                        style = EchoButtonStyle.Tinted,
                        enabled = !isConnecting && joinCodeInput.trim().length >= 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                state.errorMessage?.let { err ->
                    Row(
                        Modifier
                            .padding(horizontal = Echo.spacing.screenMargin)
                            .fillMaxWidth()
                            .clip(Echo.shapes.card)
                            .background(c.danger.copy(alpha = 0.14f))
                            .padding(horizontal = Echo.spacing.s4, vertical = Echo.spacing.s3),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            err,
                            style = Echo.type.footnote,
                            color = c.danger,
                            modifier = Modifier.weight(1f)
                        )
                        EchoIconButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Dismiss error",
                            onClick = { jamRepository.clearError() },
                            tint = c.danger
                        )
                    }
                }

                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    EchoButton(
                        text = "Custom relay server",
                        onClick = { showAdvancedSheet = true },
                        style = EchoButtonStyle.Plain,
                        size = EchoButtonSize.Compact
                    )
                }
            }
        } else if (state.status == JamConnectionStatus.AWAITING_APPROVAL) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(top = topInset, start = Echo.spacing.screenMargin, end = Echo.spacing.screenMargin)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.Center
            ) {
                EchoEmptyState(
                    icon = Icons.Rounded.Lock,
                    title = "Waiting for Host Approval",
                    message = "${state.hostName.ifBlank { "The host" }} needs to accept your request to join Jam ${state.roomCode}.",
                    action = EchoAction("Cancel Request", onClick = { jamRepository.leaveRoom() })
                )
            }
        } else {
            val displayedTrack = state.currentTrack ?: activeTrack
            val upcomingQueue = remember(state.queue, state.queueIndex, displayedTrack?.id) {
                if (state.queue.isEmpty()) emptyList()
                else {
                    val curIdx = if (state.queueIndex in state.queue.indices) state.queueIndex
                    else displayedTrack?.let { dt -> state.queue.indexOfFirst { it.track.id == dt.id } } ?: 0
                    val nextStart = (curIdx + 1).coerceAtMost(state.queue.size)
                    state.queue.mapIndexed { idx, item -> idx to item }.drop(nextStart)
                }
            }

            Column(
                Modifier
                    .fillMaxSize()
                    .padding(top = topInset)
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                // Spacious, lightweight tab pill right below the top bar
                JamSegmentedTabs(
                    activeTab = activeTab,
                    queueCount = upcomingQueue.size,
                    unreadChatCount = unreadChatCount,
                    onSelectTab = { activeTab = it },
                    modifier = Modifier.padding(
                        horizontal = Echo.spacing.screenMargin,
                        vertical = Echo.spacing.s2
                    )
                )

                if (activeTab == TAB_QUEUE) {
                    // Everything scrolls freely in ONE LazyColumn so nothing feels tight or pinned!
                    LazyColumn(
                        state = queueListState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(top = Echo.spacing.s1, bottom = Echo.spacing.s6),
                        verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)
                    ) {
                        // 1. Airy Session Strip (no heavy card border)
                        item(key = "session_strip") {
                            JamAirySessionStrip(
                                state = state,
                                onCopyCode = {
                                    copyText(context, "ECHO Jam Code", state.roomCode, "Copied code ${state.roomCode}")
                                },
                                onShareInvite = {
                                    shareJamInvite(context, state.roomCode, jamRepository.buildCurrentInviteLink())
                                },
                                onOpenPeople = { showPeopleSheet = true },
                                onLeave = { jamRepository.leaveRoom() },
                            )
                        }

                        if (state.isHost && state.pendingJoinRequests.isNotEmpty()) {
                            item(key = "pending_banner") {
                                Row(
                                    Modifier
                                        .padding(horizontal = Echo.spacing.screenMargin)
                                        .fillMaxWidth()
                                        .clip(Echo.shapes.card)
                                        .background(c.accent.copy(alpha = 0.14f))
                                        .echoPress(onClick = { showPeopleSheet = true })
                                        .padding(horizontal = Echo.spacing.s3, vertical = Echo.spacing.s2),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "${state.pendingJoinRequests.size} join request waiting",
                                        style = Echo.type.subhead,
                                        color = c.accent
                                    )
                                    Text("Review", style = Echo.type.subhead.copy(fontWeight = FontWeight.SemiBold), color = c.accent)
                                }
                            }
                        }

                        // 2. Clean Now Playing + Synced Video Card
                        item(key = "now_playing_card") {
                            JamNowPlayingCard(
                                state = state,
                                displayedTrack = displayedTrack,
                                musicController = musicController,
                                playbackSpeed = playbackSpeed,
                                onPrev = onPrevAction,
                                onTogglePlay = onTogglePlayAction,
                                onNext = onNextAction,
                                onSeekTo = onSeekAction,
                                onToggleVideo = onToggleVideoAction,
                                onOpenPlayer = onOpenPlayer,
                                onVideoUnavailable = {
                                    Toast.makeText(context, "No music video found for this song", Toast.LENGTH_SHORT).show()
                                    jamRepository.setVideoEnabled(false)
                                },
                                onCloseVideo = { jamRepository.setVideoEnabled(false) }
                            )
                        }

                        // 3. Up Next Header + Add Song
                        item(key = "queue_header") {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Echo.spacing.screenMargin)
                                    .padding(top = Echo.spacing.s1),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Up Next (${upcomingQueue.size})",
                                    style = Echo.type.title3,
                                    color = c.textPrimary
                                )
                                EchoButton(
                                    text = "Add Song",
                                    onClick = { showAddSongSheet = true },
                                    style = EchoButtonStyle.Tinted,
                                    size = EchoButtonSize.Compact,
                                    leadingIcon = Icons.Rounded.Add
                                )
                            }
                        }

                        if (upcomingQueue.isEmpty()) {
                            item(key = "queue_empty") {
                                EchoEmptyState(
                                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                    title = "Queue is empty",
                                    message = "Add songs together to listen or watch videos in sync.",
                                    action = EchoAction("Add Song", icon = Icons.Rounded.Add, onClick = { showAddSongSheet = true })
                                )
                            }
                        } else {
                            itemsIndexed(
                                upcomingQueue,
                                key = { _, pair -> "q_${pair.second.slotId}" }
                            ) { _, (actualIdx, qItem) ->
                                val canRemove = state.isHost || state.guestControlsEnabled || qItem.addedByUserId == state.localUserId
                                EchoRow(
                                    leading = {
                                        EchoArtworkImage(
                                            imageUrl = qItem.track.coverArtUrl,
                                            contentDescription = null,
                                            seedKey = "${qItem.track.title}_${qItem.track.artistName}",
                                            iconSize = Echo.spacing.iconDefault,
                                            modifier = Modifier.size(Echo.spacing.artRow).clip(Echo.shapes.thumb),
                                        )
                                    },
                                    title = qItem.track.title,
                                    subtitle = "${qItem.track.artistName} · Added by ${qItem.addedByName}",
                                    onClick = if (state.canControlPlayback) {
                                        {
                                            if (musicController != null) musicController.playQueueIndex(actualIdx)
                                            else jamRepository.requestPlayTrack(qItem.track, 0L)
                                        }
                                    } else null,
                                    trailing = if (canRemove) {
                                        {
                                            EchoIconButton(
                                                Icons.Rounded.DeleteOutline,
                                                "Remove ${qItem.track.title}",
                                                { jamRepository.requestRemoveFromQueue(actualIdx) }
                                            )
                                        }
                                    } else null
                                )
                            }
                        }
                    }
                } else {
                    // Chat tab: slim 1-line mini pill at the top + spacious full-height bubble chat
                    JamSlimMiniBar(
                        state = state,
                        displayedTrack = displayedTrack,
                        onTogglePlay = onTogglePlayAction,
                        onToggleVideo = {
                            onToggleVideoAction()
                            if (!state.isVideoEnabled && displayedTrack != null) {
                                activeTab = TAB_QUEUE
                            }
                        },
                        modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin)
                    )

                    Spacer(Modifier.height(Echo.spacing.s2))

                    if (state.chatMessages.isEmpty()) {
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = Echo.spacing.screenMargin),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(Echo.spacing.s2)
                            ) {
                                Text("No messages yet", style = Echo.type.headline, color = c.textPrimary)
                                Text(
                                    "Say hi or tap a reaction below",
                                    style = Echo.type.footnote,
                                    color = c.textSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            state = chatListState,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(
                                horizontal = Echo.spacing.screenMargin,
                                vertical = Echo.spacing.s2
                            ),
                            verticalArrangement = Arrangement.spacedBy(Echo.spacing.s2)
                        ) {
                            items(state.chatMessages, key = { it.id }) { msg ->
                                JamChatBubbleItem(
                                    message = msg,
                                    isMine = msg.senderId == state.localUserId ||
                                        (msg.senderId.isBlank() && msg.senderName == state.localUserName)
                                )
                            }
                        }
                    }

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Echo.spacing.screenMargin, vertical = Echo.spacing.s1),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        listOf("🔥", "❤️", "🎧", "✨", "👏").forEach { emoji ->
                            EchoChip(emoji, selected = false, onClick = { jamRepository.sendReaction(emoji) })
                        }
                    }

                    JamChatComposer(
                        value = chatInput,
                        onValueChange = { chatInput = it },
                        onSend = {
                            if (chatInput.isNotBlank()) {
                                jamRepository.sendChatMessage(chatInput)
                                chatInput = ""
                            }
                        },
                        modifier = Modifier.padding(
                            horizontal = Echo.spacing.screenMargin,
                            vertical = Echo.spacing.s2
                        )
                    )
                }

                state.errorMessage?.let { err ->
                    Text(
                        err,
                        style = Echo.type.footnote,
                        color = c.danger,
                        modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin, vertical = Echo.spacing.s1)
                    )
                }
            }
        }

        EchoNavBar(
            title = if (inRoom) "Jam · ${state.roomCode}" else "Listen Together",
            onBack = onNavigateBack,
            actions = {
                if (inRoom) {
                    EchoIconButton(
                        icon = Icons.Rounded.Group,
                        contentDescription = "Participants (${state.participants.size})",
                        onClick = { showPeopleSheet = true },
                        style = EchoIconButtonStyle.Tinted,
                        tint = if (state.pendingJoinRequests.isNotEmpty()) c.accent else c.textPrimary
                    )
                    EchoIconButton(
                        icon = Icons.Rounded.Tune,
                        contentDescription = "Jam settings",
                        onClick = { showSettingsSheet = true },
                        style = EchoIconButtonStyle.Tinted,
                    )
                }
            },
            progress = progress
        )
    }

    if (showAddSongSheet) {
        JamAddSongSheet(
            onDismiss = { showAddSongSheet = false },
            onAddToQueue = { track, playNext ->
                if (musicController != null) {
                    if (playNext) musicController.playNext(track) else musicController.addToQueue(track)
                } else {
                    jamRepository.requestAddToQueue(track, playNext = playNext)
                }
                Toast.makeText(
                    context,
                    if (playNext) "Playing next: ${track.title}" else "Added ${track.title} to Jam",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }

    if (showPeopleSheet && inRoom) {
        JamPeopleSheet(
            state = state,
            onApprove = { jamRepository.approveJoinRequest(it) },
            onReject = { jamRepository.rejectJoinRequest(it) },
            onRejectAll = { jamRepository.rejectAllJoinRequests() },
            onKick = { jamRepository.kickParticipant(it) },
            onDismiss = { showPeopleSheet = false }
        )
    }

    if (showSettingsSheet && inRoom) {
        JamSettingsSheet(
            state = state,
            onToggleGuestControls = { jamRepository.setGuestControlsEnabled(it) },
            onToggleApproval = { jamRepository.setRequireHostApproval(it) },
            onSelectMode = { jamRepository.setParticipationMode(it) },
            onDismiss = { showSettingsSheet = false }
        )
    }

    if (showAdvancedSheet) {
        EchoSheet(
            onDismiss = { showAdvancedSheet = false },
            title = "Relay Server",
            trailingAction = EchoAction("Done", onClick = { showAdvancedSheet = false })
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)) {
                EchoGroupSection(footer = "Leave off to use Echo's built-in Wi-Fi and encrypted online relay.") {
                    switchRow(
                        title = "Use custom WebSocket relay",
                        checked = useCustomServer,
                        onCheckedChange = { useCustomServer = it },
                    )
                    if (useCustomServer) {
                        custom {
                            EchoTextField(
                                value = serverUrlInput,
                                onValueChange = { serverUrlInput = it },
                                placeholder = "wss://your-relay.example/ws",
                                modifier = Modifier.padding(Echo.spacing.s3)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JamAirySessionStrip(
    state: JamRoomState,
    onCopyCode: () -> Unit,
    onShareInvite: () -> Unit,
    onOpenPeople: () -> Unit,
    onLeave: () -> Unit,
) {
    val c = Echo.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Echo.spacing.screenMargin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            Modifier
                .weight(1f)
                .echoPress(onClick = onOpenPeople),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (state.status == JamConnectionStatus.CONNECTED) c.accent else c.textTertiary)
                )
                Text(state.roomCode, style = Echo.type.title2.tabular(), color = c.textPrimary)
            }
            val meta = buildString {
                append("${state.participants.size} listening")
                if (!state.guestControlsEnabled) append(" · Queue-only")
            }
            Text(meta, style = Echo.type.footnote, color = c.textSecondary)
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s1)
        ) {
            EchoIconButton(Icons.Rounded.ContentCopy, "Copy room code", onCopyCode, style = EchoIconButtonStyle.Tinted)
            EchoIconButton(Icons.Rounded.Share, "Share invite", onShareInvite, style = EchoIconButtonStyle.Tinted)
            EchoButton(
                text = if (state.isHost) "End" else "Leave",
                onClick = onLeave,
                style = EchoButtonStyle.Destructive,
                size = EchoButtonSize.Compact
            )
        }
    }
}

@Composable
private fun JamNowPlayingCard(
    state: JamRoomState,
    displayedTrack: Track?,
    musicController: MusicController?,
    playbackSpeed: Float,
    onPrev: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleVideo: () -> Unit,
    onOpenPlayer: () -> Unit,
    onVideoUnavailable: () -> Unit,
    onCloseVideo: () -> Unit,
) {
    val c = Echo.colors
    var videoAspect by remember(displayedTrack?.id) { mutableFloatStateOf(16f / 9f) }
    val playerPositionState = musicController?.positionState?.collectAsState()?.value
    var livePositionMs by remember { mutableLongStateOf(state.positionMs) }
    LaunchedEffect(state.positionMs, state.stateTimestampMs, state.isPlaying, state.clockOffsetMs, state.currentTrack?.durationMs) {
        while (true) {
            livePositionMs = JamProtocol.extrapolatePositionMs(
                positionMs = state.positionMs,
                stateTimestampMs = state.stateTimestampMs,
                isPlaying = state.isPlaying,
                clockOffsetMs = state.clockOffsetMs,
                durationMs = state.currentTrack?.durationMs ?: 0L
            )
            if (!state.isPlaying) break
            delay(500L)
        }
    }
    val syncedVideoPosMs = if (state.participationMode != JamParticipationMode.REMOTE_CONTROL) {
        playerPositionState?.currentPositionMs?.takeIf { it > 0L } ?: livePositionMs
    } else {
        livePositionMs
    }

    Column(
        Modifier
            .padding(horizontal = Echo.spacing.screenMargin)
            .fillMaxWidth()
            .clip(Echo.shapes.card)
            .background(c.surface)
            .padding(Echo.spacing.s4),
        verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)
    ) {
        if (state.isVideoEnabled && displayedTrack != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(videoAspect.coerceIn(1.33f, 2.2f))
                    .clip(Echo.shapes.squircle(Echo.radius.r12))
                    .background(Color.Black)
            ) {
                SyncedVideoPlayer(
                    track = displayedTrack,
                    currentPositionMs = syncedVideoPosMs,
                    durationMs = displayedTrack.durationMs,
                    isPlaying = state.isPlaying,
                    playbackSpeed = playbackSpeed,
                    onTogglePlayPause = onTogglePlay,
                    onSeekTo = onSeekTo,
                    onSkipPrevious = onPrev,
                    onSkipNext = onNext,
                    onVideoAspectRatioChange = { videoAspect = it },
                    onCloseVideo = onCloseVideo,
                    onVideoUnavailable = onVideoUnavailable,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .echoPress(enabled = displayedTrack != null, onClick = onOpenPlayer),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s3)
        ) {
            if (!state.isVideoEnabled || displayedTrack == null) {
                EchoArtworkImage(
                    imageUrl = displayedTrack?.coverArtUrl.orEmpty(),
                    contentDescription = null,
                    seedKey = "${displayedTrack?.title}_${displayedTrack?.artistName}",
                    iconSize = Echo.spacing.iconDefault,
                    modifier = Modifier.size(56.dp).clip(Echo.shapes.thumb),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    displayedTrack?.title ?: "Nothing playing",
                    style = Echo.type.headline,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    displayedTrack?.artistName ?: "Add a song below to start",
                    style = Echo.type.subhead,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            EchoIconButton(
                icon = Icons.Rounded.MusicVideo,
                contentDescription = if (state.isVideoEnabled) "Hide video" else "Watch video",
                onClick = onToggleVideo,
                style = EchoIconButtonStyle.Tinted,
                tint = if (state.isVideoEnabled) c.accent else c.textSecondary,
                enabled = state.canControlPlayback
            )
        }

        val durMs = (displayedTrack?.durationMs ?: 0L).coerceAtLeast(1L)
        val frac = if (displayedTrack != null && displayedTrack.durationMs > 0L) {
            (syncedVideoPosMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
        } else 0f
        LinearProgressIndicator(
            progress = { frac },
            modifier = Modifier.fillMaxWidth().height(3.dp).clip(Echo.shapes.pill),
            color = c.accent,
            trackColor = c.fill
        )

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            EchoIconButton(Icons.Rounded.SkipPrevious, "Previous track", onPrev, enabled = state.canControlPlayback)
            EchoIconButton(
                icon = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (state.isPlaying) "Pause Jam" else "Play Jam",
                onClick = onTogglePlay,
                tint = if (state.canControlPlayback) c.accent else c.textTertiary,
                enabled = state.canControlPlayback
            )
            EchoIconButton(Icons.Rounded.SkipNext, "Next track", onNext, enabled = state.canControlPlayback)
        }

        if (!state.canControlPlayback) {
            Text(
                "Queue-only mode: host controls playback, you can add songs.",
                style = Echo.type.caption1,
                color = c.textSecondary,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }
}

@Composable
private fun JamSlimMiniBar(
    state: JamRoomState,
    displayedTrack: Track?,
    onTogglePlay: () -> Unit,
    onToggleVideo: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = Echo.colors
    Row(
        modifier
            .fillMaxWidth()
            .clip(Echo.shapes.pill)
            .background(c.surface)
            .padding(start = Echo.spacing.s2, end = Echo.spacing.s2, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)
    ) {
        EchoArtworkImage(
            imageUrl = displayedTrack?.coverArtUrl.orEmpty(),
            contentDescription = null,
            seedKey = "${displayedTrack?.title}_${displayedTrack?.artistName}",
            iconSize = Echo.spacing.iconInline,
            modifier = Modifier.size(34.dp).clip(CircleShape),
        )
        Column(Modifier.weight(1f)) {
            Text(
                displayedTrack?.title ?: "Jam ${state.roomCode}",
                style = Echo.type.subhead,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${state.participants.size} listening",
                style = Echo.type.caption2,
                color = c.textSecondary,
                maxLines = 1
            )
        }
        EchoIconButton(
            icon = Icons.Rounded.MusicVideo,
            contentDescription = if (state.isVideoEnabled) "Video on" else "Watch video",
            onClick = onToggleVideo,
            tint = if (state.isVideoEnabled) c.accent else c.textSecondary,
            enabled = state.canControlPlayback
        )
        EchoIconButton(
            icon = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (state.isPlaying) "Pause Jam" else "Play Jam",
            onClick = onTogglePlay,
            tint = if (state.canControlPlayback) c.accent else c.textTertiary,
            enabled = state.canControlPlayback
        )
    }
}

@Composable
private fun JamSegmentedTabs(
    activeTab: Int,
    queueCount: Int,
    unreadChatCount: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = Echo.colors
    Row(
        modifier
            .fillMaxWidth()
            .clip(Echo.shapes.pill)
            .background(c.fill)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val tabs = listOf(
            TAB_QUEUE to "Up Next ($queueCount)",
            TAB_CHAT to if (unreadChatCount > 0) "Chat ($unreadChatCount)" else "Chat"
        )
        tabs.forEach { (tabId, label) ->
            val selected = activeTab == tabId
            Box(
                Modifier
                    .weight(1f)
                    .clip(Echo.shapes.pill)
                    .background(if (selected) c.surface else c.fill.copy(alpha = 0f))
                    .echoPress(onClick = { onSelectTab(tabId) })
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        label,
                        style = Echo.type.subhead.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (selected) c.textPrimary else c.textSecondary,
                        maxLines = 1
                    )
                    if (tabId == TAB_CHAT && unreadChatCount > 0 && !selected) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(c.accent)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun JamChatBubbleItem(
    message: JamChatMessage,
    isMine: Boolean
) {
    val c = Echo.colors
    val timeText = remember(message.timestampMs) {
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(message.timestampMs))
    }

    if (message.isReaction) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                "${if (isMine) "You" else message.senderName} reacted ${message.text}",
                style = Echo.type.caption1,
                color = c.textSecondary,
                modifier = Modifier
                    .clip(Echo.shapes.pill)
                    .background(c.fill)
                    .padding(horizontal = Echo.spacing.s3, vertical = 4.dp)
            )
        }
        return
    }

    if (isMine) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier.widthIn(max = 280.dp)
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp))
                        .background(c.accent)
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                ) {
                    Text(message.text, style = Echo.type.callout, color = c.onAccent)
                }
                Text(
                    timeText,
                    style = Echo.type.caption2,
                    color = c.textTertiary,
                    modifier = Modifier.padding(top = 2.dp, end = 4.dp)
                )
            }
        }
    } else {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.Bottom
        ) {
            EchoAvatar(
                initial = message.senderName.take(1).ifBlank { "E" },
                size = 28.dp,
                modifier = Modifier.padding(bottom = 16.dp)
            )
            Spacer(Modifier.size(Echo.spacing.s2))
            Column(
                horizontalAlignment = Alignment.Start,
                modifier = Modifier.widthIn(max = 264.dp)
            ) {
                Text(
                    message.senderName,
                    style = Echo.type.caption1,
                    color = c.textSecondary,
                    modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)
                )
                Box(
                    Modifier
                        .clip(RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp))
                        .background(c.surface)
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                ) {
                    Text(message.text, style = Echo.type.callout, color = c.textPrimary)
                }
                Text(
                    timeText,
                    style = Echo.type.caption2,
                    color = c.textTertiary,
                    modifier = Modifier.padding(top = 2.dp, start = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun JamChatComposer(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = Echo.colors
    Row(
        modifier
            .fillMaxWidth()
            .clip(Echo.shapes.pill)
            .background(c.surface)
            .padding(start = Echo.spacing.s4, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s2)
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text("Message Jam…", style = Echo.type.body, color = c.textSecondary, maxLines = 1)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = Echo.type.body.copy(color = c.textPrimary),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Send
                ),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Message Jam…" }
            )
        }
        val canSend = value.isNotBlank()
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (canSend) c.accent else c.fill)
                .echoPress(enabled = canSend, onClick = onSend),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.Send,
                contentDescription = "Send",
                tint = if (canSend) c.onAccent else c.textTertiary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun JamPeopleSheet(
    state: JamRoomState,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit,
    onRejectAll: () -> Unit,
    onKick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val c = Echo.colors
    EchoSheet(
        onDismiss = onDismiss,
        title = "Listening (${state.participants.size})",
        trailingAction = EchoAction("Done", onClick = onDismiss)
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)
        ) {
            if (state.isHost && state.pendingJoinRequests.isNotEmpty()) {
                EchoGroupSection(header = "Waiting to Join") {
                    state.pendingJoinRequests.forEach { req ->
                        row(
                            icon = Icons.Rounded.Group,
                            title = req.displayName,
                            trailing = {
                                Row {
                                    EchoIconButton(Icons.Rounded.Check, "Approve ${req.displayName}", { onApprove(req.userId) }, tint = c.accent)
                                    EchoIconButton(Icons.Rounded.Close, "Decline ${req.displayName}", { onReject(req.userId) }, tint = c.danger)
                                }
                            }
                        )
                    }
                    if (state.pendingJoinRequests.size > 1) {
                        row(title = "Decline all", danger = true, onClick = onRejectAll)
                    }
                }
            }

            EchoGroupSection(header = "Participants") {
                state.participants.forEach { participant ->
                    val isMe = participant.id == state.localUserId
                    row(
                        title = if (isMe) "${participant.displayName} (You)" else participant.displayName,
                        subtitle = if (participant.isHost) "Host" else "Participant",
                        trailing = if (state.isHost && !participant.isHost && state.isLocalHosted) {
                            {
                                EchoIconButton(
                                    Icons.Rounded.PersonRemove,
                                    "Remove ${participant.displayName}",
                                    { onKick(participant.id) },
                                    tint = c.danger
                                )
                            }
                        } else null
                    )
                }
            }
        }
    }
}

@Composable
private fun JamSettingsSheet(
    state: JamRoomState,
    onToggleGuestControls: (Boolean) -> Unit,
    onToggleApproval: (Boolean) -> Unit,
    onSelectMode: (JamParticipationMode) -> Unit,
    onDismiss: () -> Unit
) {
    EchoSheet(
        onDismiss = onDismiss,
        title = "Jam Settings",
        trailingAction = EchoAction("Done", onClick = onDismiss)
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)
        ) {
            if (state.isHost) {
                EchoGroupSection(header = "Host Controls") {
                    switchRow(
                        icon = Icons.Rounded.Tune,
                        title = "Guests can control playback",
                        checked = state.guestControlsEnabled,
                        onCheckedChange = onToggleGuestControls,
                        subtitle = if (state.guestControlsEnabled) "Guests can play, pause, skip, and queue"
                        else "Queue-only mode: guests can only add songs"
                    )
                    switchRow(
                        icon = Icons.Rounded.Lock,
                        title = "Require approval to join",
                        checked = state.requireHostApproval,
                        onCheckedChange = onToggleApproval
                    )
                }
            } else {
                EchoGroupSection(
                    header = "Listening Mode",
                    footer = if (state.participationMode == JamParticipationMode.LISTEN_ALONG) {
                        "Plays synced audio on your own phone."
                    } else {
                        "Controls the host's speaker without playing audio on your phone."
                    }
                ) {
                    row(
                        icon = Icons.Rounded.Headphones,
                        title = "Listen Together (Synced Audio)",
                        value = if (state.participationMode == JamParticipationMode.LISTEN_ALONG) "Active" else null,
                        onClick = { onSelectMode(JamParticipationMode.LISTEN_ALONG) }
                    )
                    row(
                        icon = Icons.Rounded.SpeakerGroup,
                        title = "Remote DJ (Host Speaker Only)",
                        value = if (state.participationMode == JamParticipationMode.REMOTE_CONTROL) "Active" else null,
                        onClick = { onSelectMode(JamParticipationMode.REMOTE_CONTROL) }
                    )
                }
            }
        }
    }
}

@Composable
private fun JamAddSongSheet(
    onDismiss: () -> Unit,
    onAddToQueue: (Track, Boolean) -> Unit
) {
    val context = LocalContext.current
    val c = Echo.colors
    val repo = remember { AudioRepository(context.applicationContext) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        delay(220L)
        isSearching = true
        results = runCatching { repo.search(query) }.getOrDefault(emptyList())
        isSearching = false
    }

    EchoSheet(
        onDismiss = onDismiss,
        title = "Add to Jam",
        trailingAction = EchoAction("Done", onClick = onDismiss)
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 520.dp),
            verticalArrangement = Arrangement.spacedBy(Echo.spacing.s3)
        ) {
            EchoSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search songs, artists, albums…"
            )
            if (isSearching && results.isEmpty()) {
                Text("Searching…", style = Echo.type.footnote, color = c.textSecondary)
            } else {
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    itemsIndexed(results, key = { idx, track -> "add_${track.id}_$idx" }) { _, track ->
                        EchoRow(
                            leading = {
                                EchoArtworkImage(
                                    imageUrl = track.coverArtUrl,
                                    contentDescription = null,
                                    seedKey = "${track.title}_${track.artistName}",
                                    iconSize = Echo.spacing.iconDefault,
                                    modifier = Modifier.size(Echo.spacing.artRow).clip(Echo.shapes.thumb),
                                )
                            },
                            title = track.title,
                            subtitle = if (track.genre.isNotBlank() && !track.genre.equals("All", ignoreCase = true)) {
                                "${track.artistName} · ${track.genre}"
                            } else {
                                track.artistName
                            },
                            onClick = { onAddToQueue(track, false) },
                            trailing = {
                                EchoIconButton(
                                    Icons.Rounded.Add,
                                    "Add to Jam",
                                    { onAddToQueue(track, false) },
                                    tint = c.accent
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

private fun copyText(context: Context, label: String, text: String, toastMessage: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
}

private fun shareJamInvite(context: Context, code: String, inviteLink: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(
            Intent.EXTRA_TEXT,
            "Listen together with me on ECHO! Join Jam with code $code or open: $inviteLink"
        )
    }
    context.startActivity(Intent.createChooser(intent, "Invite Friends to Jam"))
}

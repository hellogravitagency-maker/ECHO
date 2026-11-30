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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoAvatar
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoChip
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoNavBar
import com.spotify.clone.core.designsystem.EchoRow
import com.spotify.clone.core.designsystem.EchoShelfHeader
import com.spotify.clone.core.designsystem.tabular
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.social.jam.JamConnectionStatus
import com.spotify.clone.core.social.jam.JamRepository
import com.spotify.clone.ui.components.EchoTextField

private val CollapseDistance = 52.dp

@Composable
fun JamScreen(
    currentTrack: Track? = null,
    onNavigateBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val c = Echo.colors
    val jamRepository = remember { JamRepository.getInstance(context) }
    val state by jamRepository.roomState.collectAsState()

    var displayNameInput by remember(state.localUserName) { mutableStateOf(state.localUserName) }
    var joinCodeInput by remember { mutableStateOf("") }
    var serverUrlInput by remember { mutableStateOf(JamRepository.DEFAULT_JAM_SERVER) }
    var showAdvancedServer by remember { mutableStateOf(false) }
    var chatInput by remember { mutableStateOf("") }

    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + Echo.insets.navBarHeight
    val scrollState = rememberScrollState()
    val listState = rememberLazyListState()
    val collapsePx = with(LocalDensity.current) { CollapseDistance.toPx() }
    val inRoom = state.roomCode.isNotBlank()
    val progress = remember(inRoom, scrollState, listState, collapsePx) {
        {
            if (!inRoom) (scrollState.value / collapsePx).coerceIn(0f, 1f)
            else if (listState.firstVisibleItemIndex == 0) (listState.firstVisibleItemScrollOffset / collapsePx).coerceIn(0f, 1f)
            else 1f
        }
    }

    Box(Modifier.fillMaxSize().background(c.bgGrouped)) {
        if (!inRoom) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(top = topInset, bottom = Echo.spacing.s4)
                    .navigationBarsPadding()
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(Echo.spacing.s5)
            ) {
                Column(Modifier.padding(horizontal = Echo.spacing.screenMargin)) {
                    Text("Listen Together", style = Echo.type.largeTitle, color = c.textPrimary)
                    Text("Jam with friends in real time", style = Echo.type.callout, color = c.textSecondary)
                }

                EchoGroupSection(header = "Start a Jam", footer = "Invite friends with a room code and listen together.") {
                    custom {
                        EchoTextField(
                            displayNameInput,
                            { displayNameInput = it },
                            "Your display name",
                            Modifier.padding(Echo.spacing.s3),
                        )
                    }
                }
                EchoButton(
                    "Start a Jam",
                    {
                        jamRepository.createRoom(
                            serverUrl = serverUrlInput,
                            hostName = displayNameInput,
                            initialTrack = currentTrack
                        )
                    },
                    leadingIcon = Icons.Rounded.Group,
                    modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin).fillMaxWidth(),
                )

                EchoGroupSection(header = "Join a Friend's Jam", footer = "Enter the 6-character code from your friend.") {
                    custom {
                        EchoTextField(
                            joinCodeInput,
                            { joinCodeInput = it.uppercase().take(8) },
                            "Room code, e.g. X9K2M4",
                            Modifier.padding(Echo.spacing.s3),
                        )
                    }
                }
                EchoButton(
                    "Join Jam",
                    {
                        jamRepository.joinRoom(
                            roomCode = joinCodeInput,
                            serverUrl = serverUrlInput,
                            userName = displayNameInput
                        )
                    },
                    style = EchoButtonStyle.Tinted,
                    enabled = joinCodeInput.trim().length >= 4,
                    modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin).fillMaxWidth(),
                )

                EchoGroupSection {
                    row(
                        title = "Advanced Server Settings",
                        value = if (showAdvancedServer) "Hide" else "Show",
                        onClick = { showAdvancedServer = !showAdvancedServer },
                    )
                    if (showAdvancedServer) {
                        custom {
                            EchoTextField(serverUrlInput, { serverUrlInput = it }, "Jam server address", Modifier.padding(Echo.spacing.s3))
                        }
                    }
                }

                state.errorMessage?.let { err ->
                    Text(err, style = Echo.type.footnote, color = c.danger, modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin))
                }
            }
        } else {
            val displayedTrack = state.currentTrack ?: currentTrack
            Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(top = topInset, bottom = Echo.spacing.s3),
                    verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)
                ) {
                    item(key = "jam_title") {
                        Text(
                            "Listen Together",
                            style = Echo.type.largeTitle,
                            color = c.textPrimary,
                            modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin),
                        )
                    }

                    item(key = "jam_invite") {
                        Column(
                            Modifier
                                .padding(horizontal = Echo.spacing.screenMargin)
                                .fillMaxWidth()
                                .clip(Echo.shapes.squircle(Echo.radius.r12))
                                .background(c.fill)
                                .padding(Echo.spacing.s4),
                            verticalArrangement = Arrangement.spacedBy(Echo.spacing.s1)
                        ) {
                            Text("INVITE CODE", style = Echo.type.caption1, color = c.accent)
                            Text(state.roomCode, style = Echo.type.title1.tabular(), color = c.textPrimary)
                            Text(
                                when (state.status) {
                                    JamConnectionStatus.CONNECTED -> "Live · ${state.participants.size} listening"
                                    JamConnectionStatus.CONNECTING -> "Connecting…"
                                    JamConnectionStatus.ERROR -> state.errorMessage ?: "Connection issue"
                                    JamConnectionStatus.DISCONNECTED -> "Offline"
                                },
                                style = Echo.type.footnote,
                                color = c.textSecondary,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(Echo.spacing.s1)) {
                                EchoButton("Copy", { copyJamCode(context, state.roomCode) }, style = EchoButtonStyle.Plain, size = EchoButtonSize.Compact, leadingIcon = Icons.Rounded.ContentCopy)
                                EchoButton("Share", { shareJamInvite(context, state.roomCode) }, style = EchoButtonStyle.Plain, size = EchoButtonSize.Compact, leadingIcon = Icons.Rounded.Share)
                            }
                            EchoButton(
                                "Leave",
                                { jamRepository.leaveRoom() },
                                style = EchoButtonStyle.Destructive,
                                size = EchoButtonSize.Compact,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    item(key = "jam_now_playing") {
                        EchoRow(
                            leading = {
                                EchoArtworkImage(
                                    imageUrl = displayedTrack?.coverArtUrl.orEmpty(),
                                    contentDescription = null,
                                    seedKey = "${displayedTrack?.title}_${displayedTrack?.artistName}",
                                    iconSize = Echo.spacing.iconDefault,
                                    modifier = Modifier.size(Echo.spacing.artRow).clip(Echo.shapes.thumb),
                                )
                            },
                            title = displayedTrack?.title ?: "Nothing playing yet",
                            subtitle = displayedTrack?.artistName ?: "Tap Sync to share your song",
                            showSeparator = false,
                            trailing = {
                                Row {
                                    EchoIconButton(
                                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        "Play or pause room",
                                        {
                                            jamRepository.syncPlayback(
                                                track = displayedTrack,
                                                positionMs = state.positionMs,
                                                isPlaying = !state.isPlaying
                                            )
                                        },
                                    )
                                    EchoIconButton(
                                        Icons.Rounded.Sync,
                                        "Sync my song",
                                        {
                                            jamRepository.syncPlayback(
                                                track = currentTrack ?: state.currentTrack,
                                                positionMs = state.positionMs,
                                                isPlaying = state.isPlaying
                                            )
                                        },
                                        tint = c.accent,
                                    )
                                }
                            },
                        )
                    }

                    item(key = "jam_reactions") {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = Echo.spacing.screenMargin),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            listOf("🔥", "❤️", "🎧", "✨", "👏").forEach { emoji ->
                                EchoChip(emoji, false, { jamRepository.sendReaction(emoji) })
                            }
                        }
                    }

                    item(key = "jam_participants_header") { EchoShelfHeader("Participants") }
                    items(state.participants, key = { "p_${it.displayName}_${it.isHost}" }) { participant ->
                        EchoRow(
                            leading = { EchoAvatar(participant.displayName.take(1).ifBlank { "E" }, size = Echo.spacing.avatarMedium) },
                            title = participant.displayName,
                            subtitle = if (participant.isHost) "Host" else null,
                        )
                    }

                    if (state.chatMessages.isNotEmpty()) {
                        item(key = "jam_chat_header") { EchoShelfHeader("Chat") }
                        items(state.chatMessages, key = { it.id }) { msg ->
                            Column(Modifier.fillMaxWidth().padding(horizontal = Echo.spacing.screenMargin)) {
                                Text(msg.senderName, style = Echo.type.footnote, color = c.textSecondary)
                                Text(
                                    if (msg.isReaction) "Reacted ${msg.text}" else msg.text,
                                    style = Echo.type.callout,
                                    color = c.textPrimary,
                                )
                            }
                        }
                    }
                }

                EchoTextField(
                    value = chatInput,
                    onValueChange = { chatInput = it },
                    placeholder = "Say something…",
                    onImeAction = {
                        if (chatInput.isNotBlank()) {
                            jamRepository.sendChatMessage(chatInput)
                            chatInput = ""
                        }
                    },
                    trailing = {
                        EchoIconButton(
                            Icons.AutoMirrored.Rounded.Send,
                            "Send",
                            {
                                jamRepository.sendChatMessage(chatInput)
                                chatInput = ""
                            },
                            tint = c.accent,
                            enabled = chatInput.isNotBlank(),
                        )
                    },
                    modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin, vertical = Echo.spacing.s2),
                )
            }
        }

        EchoNavBar(title = "Listen Together", onBack = onNavigateBack, progress = progress)
    }
}

private fun copyJamCode(context: Context, code: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText("ECHO Jam Code", code))
    Toast.makeText(context, "Copied Jam code $code", Toast.LENGTH_SHORT).show()
}

private fun shareJamInvite(context: Context, code: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, "Listen together with me on ECHO! Join Jam with code: $code")
    }
    context.startActivity(Intent.createChooser(intent, "Invite Friends to Jam"))
}

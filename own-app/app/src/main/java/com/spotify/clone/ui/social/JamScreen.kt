package com.spotify.clone.ui.social

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.EchoTonalIconBadge
import com.spotify.clone.core.designsystem.echoPressable
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.social.jam.JamConnectionStatus
import com.spotify.clone.core.social.jam.JamRepository
import com.spotify.clone.ui.common.AppleGlassHeader
import com.spotify.clone.ui.common.GlassHeaderLayout

@Composable
fun JamScreen(
    currentTrack: Track? = null,
    onNavigateBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val jamRepository = remember { JamRepository.getInstance(context) }
    val state by jamRepository.roomState.collectAsState()

    var displayNameInput by remember(state.localUserName) { mutableStateOf(state.localUserName) }
    var joinCodeInput by remember { mutableStateOf("") }
    var serverUrlInput by remember { mutableStateOf(JamRepository.DEFAULT_JAM_SERVER) }
    var showAdvancedServer by remember { mutableStateOf(false) }
    var chatInput by remember { mutableStateOf("") }

    GlassHeaderLayout(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
        header = { modifier ->
            AppleGlassHeader(
                title = "Listen Together",
                subtitle = "Jam with friends in real time",
                onBack = onNavigateBack,
                modifier = modifier
            )
        }
    ) { topInset ->
        if (state.roomCode.isBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(top = topInset + 12.dp, start = 20.dp, end = 20.dp, bottom = 12.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Start a Jam card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(EchoRadius.xl))
                        .background(colors.surfaceContainerLow)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        EchoTonalIconBadge(
                            icon = Icons.Rounded.Group,
                            size = 44.dp,
                            iconSize = 22.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Start a Jam",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = colors.onSurface
                            )
                            Text(
                                text = "Invite friends with a room code and listen together.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }

                    OutlinedTextField(
                        value = displayNameInput,
                        onValueChange = { displayNameInput = it },
                        label = { Text("Your display name") },
                        singleLine = true,
                        shape = RoundedCornerShape(EchoRadius.md),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            jamRepository.createRoom(
                                serverUrl = serverUrlInput,
                                hostName = displayNameInput,
                                initialTrack = currentTrack
                            )
                        },
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Icon(Icons.Rounded.Group, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Start a Jam", fontWeight = FontWeight.SemiBold)
                    }
                }

                // Join by Code card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(EchoRadius.xl))
                        .background(colors.surfaceContainerLow)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Join a Friend's Jam",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.onSurface
                    )
                    Text(
                        text = "Enter the 6-character code from your friend.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = joinCodeInput,
                        onValueChange = { joinCodeInput = it.uppercase().take(8) },
                        label = { Text("Room code") },
                        placeholder = { Text("e.g. X9K2M4") },
                        singleLine = true,
                        shape = RoundedCornerShape(EchoRadius.md),
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilledTonalButton(
                        onClick = {
                            jamRepository.joinRoom(
                                roomCode = joinCodeInput,
                                serverUrl = serverUrlInput,
                                userName = displayNameInput
                            )
                        },
                        enabled = joinCodeInput.trim().length >= 4,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text("Join Jam", fontWeight = FontWeight.SemiBold)
                    }
                }

                // Progressive disclosure: hide technical WebSocket URL unless user needs custom server
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(EchoRadius.lg))
                        .background(colors.surfaceContainerLow)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .echoPressable(scaleOnPress = 0.99f) { showAdvancedServer = !showAdvancedServer }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Advanced Server Settings",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = colors.onSurfaceVariant
                        )
                        Icon(
                            imageVector = if (showAdvancedServer) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant
                        )
                    }
                    AnimatedVisibility(visible = showAdvancedServer) {
                        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                            OutlinedTextField(
                                value = serverUrlInput,
                                onValueChange = { serverUrlInput = it },
                                label = { Text("Jam server address") },
                                singleLine = true,
                                shape = RoundedCornerShape(EchoRadius.md),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                state.errorMessage?.let { err ->
                    Text(
                        text = err,
                        color = colors.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = topInset + 10.dp, start = 16.dp, end = 16.dp)
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                // Invite & Status Hero Banner
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(EchoRadius.xl))
                        .background(colors.primaryContainer)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "INVITE CODE",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                                color = colors.onPrimaryContainer.copy(alpha = 0.72f)
                            )
                            Text(
                                text = state.roomCode,
                                style = MaterialTheme.typography.headlineMedium.tabularFigures().copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 2.sp
                                ),
                                color = colors.onPrimaryContainer
                            )
                            Text(
                                text = when (state.status) {
                                    JamConnectionStatus.CONNECTED -> "Live · ${state.participants.size} listening"
                                    JamConnectionStatus.CONNECTING -> "Connecting…"
                                    JamConnectionStatus.ERROR -> state.errorMessage ?: "Connection issue"
                                    JamConnectionStatus.DISCONNECTED -> "Offline"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onPrimaryContainer.copy(alpha = 0.82f)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            IconButton(
                                onClick = { copyJamCode(context, state.roomCode) },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(colors.onPrimaryContainer.copy(alpha = 0.10f))
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy code",
                                    tint = colors.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { shareJamInvite(context, state.roomCode) },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(colors.onPrimaryContainer.copy(alpha = 0.10f))
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = "Share invite",
                                    tint = colors.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            OutlinedButton(
                                onClick = { jamRepository.leaveRoom() },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Text("Leave", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.participants) { participant ->
                        Surface(
                            shape = CircleShape,
                            color = colors.secondaryContainer
                        ) {
                            Text(
                                text = if (participant.isHost) "${participant.displayName} · Host" else participant.displayName,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSecondaryContainer
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                val displayedTrack = state.currentTrack ?: currentTrack
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(EchoRadius.lg))
                        .background(colors.surfaceContainerHigh)
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EchoArtworkImage(
                        imageUrl = displayedTrack?.coverArtUrl.orEmpty(),
                        contentDescription = displayedTrack?.title ?: "Now playing",
                        seedKey = "${displayedTrack?.title}_${displayedTrack?.artistName}",
                        iconSize = 22.dp,
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayedTrack?.title ?: "Nothing playing yet",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = displayedTrack?.artistName ?: "Tap Sync to share your song",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = {
                        jamRepository.syncPlayback(
                            track = displayedTrack,
                            positionMs = state.positionMs,
                            isPlaying = !state.isPlaying
                        )
                    }) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Play or pause room",
                            tint = colors.onSurface
                        )
                    }
                    IconButton(onClick = {
                        jamRepository.syncPlayback(
                            track = currentTrack ?: state.currentTrack,
                            positionMs = state.positionMs,
                            isPlaying = state.isPlaying
                        )
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = "Sync my song",
                            tint = colors.primary
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    listOf("🔥", "❤️", "🎧", "✨", "👏").forEach { emoji ->
                        FilledTonalButton(
                            onClick = { jamRepository.sendReaction(emoji) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            shape = CircleShape
                        ) {
                            Text(emoji)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.chatMessages, key = { it.id }) { msg ->
                        Surface(
                            shape = RoundedCornerShape(EchoRadius.md),
                            color = colors.surfaceContainerLow
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (msg.isReaction) "${msg.senderName} reacted ${msg.text}" else "${msg.senderName}: ${msg.text}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurface
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = chatInput,
                        onValueChange = { chatInput = it },
                        placeholder = { Text("Say something…") },
                        singleLine = true,
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            jamRepository.sendChatMessage(chatInput)
                            chatInput = ""
                        },
                        enabled = chatInput.isNotBlank()
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send")
                    }
                }
            }
        }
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

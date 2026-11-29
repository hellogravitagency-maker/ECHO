package com.spotify.clone.ui.player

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotify.clone.core.designsystem.AppleEmptyState
import com.spotify.clone.core.designsystem.EchoAccentCoral
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.LivingEqualizer
import com.spotify.clone.core.designsystem.echoPressable
import com.spotify.clone.core.designsystem.tabularFigures
import com.spotify.clone.core.model.PlaybackState
import com.spotify.clone.core.model.ShuffleMode
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.MusicController
import androidx.compose.material.icons.automirrored.rounded.QueueMusic

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheetContent(
    playbackState: PlaybackState,
    musicController: MusicController,
    onTrackClick: (Track) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val textPrimary = colors.onSurface
    val textSecondary = colors.onSurfaceVariant
    val primaryColor = colors.primary
    val cardBg = colors.surfaceContainerHigh

    val activeGenreLock by musicController.activeGenreLock.collectAsState()
    val autoMatchGenre by musicController.autoMatchGenre.collectAsState()
    val isSmartRadioEnabled by musicController.isSmartRadioEnabled.collectAsState()
    var showGenreSheet by remember { mutableStateOf(false) }

    val currentTrack = playbackState.currentTrack
    val queue = playbackState.queue
    val currentQueueIndex = playbackState.queueIndex
    val resolvedCurrentIndex = remember(queue, currentQueueIndex, currentTrack?.id) {
        if (currentQueueIndex in queue.indices) currentQueueIndex
        else if (currentTrack != null) queue.indexOfFirst { it.id == currentTrack.id }
        else -1
    }
    val upcomingStartIndex = if (resolvedCurrentIndex >= 0) resolvedCurrentIndex + 1 else 0
    val upcomingTracks = remember(queue, upcomingStartIndex) {
        if (upcomingStartIndex < queue.size) queue.subList(upcomingStartIndex, queue.size)
        else emptyList()
    }
    val effectiveGenre = remember(activeGenreLock, autoMatchGenre, currentTrack?.id) {
        musicController.getEffectiveGenre(currentTrack)
    }
    val upcomingCount = upcomingTracks.size
    val isSmartShuffle = playbackState.smartShuffleMode == ShuffleMode.SMART_SHUFFLE
    val isRegularShuffle = playbackState.smartShuffleMode == ShuffleMode.SHUFFLE

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(top = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Playing Next",
                    color = textPrimary,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = if (upcomingCount > 0) {
                        "$upcomingCount songs up next · ${queue.size} in queue"
                    } else {
                        "${queue.size} songs in queue"
                    },
                    color = textSecondary,
                    style = MaterialTheme.typography.bodySmall.tabularFigures(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Smart Shuffle Sparkle Toggle Pill
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            when {
                                isSmartShuffle -> primaryColor
                                isRegularShuffle -> colors.primaryContainer
                                else -> cardBg
                            }
                        )
                        .echoPressable(scaleOnPress = 0.94f, hapticOnClick = true) {
                            musicController.cycleShuffleMode()
                        }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isSmartShuffle) Icons.Rounded.AutoAwesome else Icons.Filled.Shuffle,
                        contentDescription = "Smart Shuffle",
                        tint = when {
                            isSmartShuffle -> colors.onPrimary
                            isRegularShuffle -> colors.onPrimaryContainer
                            else -> textSecondary
                        },
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = when {
                            isSmartShuffle -> "Smart"
                            isRegularShuffle -> "Shuffle"
                            else -> "Order"
                        },
                        color = when {
                            isSmartShuffle -> colors.onPrimary
                            isRegularShuffle -> colors.onPrimaryContainer
                            else -> textSecondary
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Genre Radio Picker Pill
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.primaryContainer)
                        .echoPressable(scaleOnPress = 0.94f, hapticOnClick = true) { showGenreSheet = true }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Radio,
                        contentDescription = "Genre Radio",
                        tint = colors.onPrimaryContainer,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = effectiveGenre.shortLabel,
                        color = colors.onPrimaryContainer,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Session modifier controls
        if (queue.size > currentQueueIndex + 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(cardBg)
                        .echoPressable(scaleOnPress = 0.94f, hapticOnClick = true) {
                            musicController.shuffleUpcomingQueue()
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shuffle,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Shuffle Up Next",
                        color = textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(cardBg)
                        .echoPressable(scaleOnPress = 0.94f, hapticOnClick = true) {
                            musicController.clearUpcomingQueue()
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteSweep,
                        contentDescription = null,
                        tint = textSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Clear Up Next",
                        color = textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (currentTrack != null) {
                item(key = "now_playing_header", contentType = "now_playing_header") {
                    Text(
                        text = "NOW PLAYING",
                        color = primaryColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(EchoRadius.lg))
                            .background(colors.primaryContainer.copy(alpha = 0.72f))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EchoArtworkImage(
                            imageUrl = currentTrack.coverArtUrl,
                            contentDescription = currentTrack.title,
                            seedKey = "${currentTrack.title}_${currentTrack.artistName}",
                            iconSize = 20.dp,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentTrack.title,
                                color = colors.onPrimaryContainer,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = currentTrack.artistName,
                                color = colors.onPrimaryContainer.copy(alpha = 0.78f),
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        LivingEqualizer(
                            isPlaying = playbackState.isPlaying,
                            barCount = 3,
                            barColor = colors.onPrimaryContainer,
                            maxHeight = 15.dp
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }
            }

            item(key = "up_next_header", contentType = "section_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "UP NEXT",
                        color = textSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    if (upcomingTracks.isNotEmpty()) {
                        Text(
                            text = "Swipe left to remove",
                            color = textSecondary.copy(alpha = 0.72f),
                            fontSize = 11.sp
                        )
                    }
                }
            }

            if (upcomingTracks.isEmpty()) {
                item(key = "queue_empty", contentType = "empty") {
                    AppleEmptyState(
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        title = "Nothing else queued",
                        subtitle = if (currentTrack != null) {
                            "Add songs from anywhere or keep Autoplay on below."
                        } else {
                            "Play a song or add tracks to Queue to see what's coming up next."
                        },
                        modifier = Modifier.padding(vertical = 20.dp)
                    )
                }
            }

            itemsIndexed(
                items = upcomingTracks,
                key = { offset, track -> "${track.id}_${upcomingStartIndex + offset}" },
                contentType = { _, _ -> "queue_track_row" }
            ) { offset, track ->
                val actualIndex = upcomingStartIndex + offset

                val dismissState = rememberSwipeToDismissBoxState(
                    confirmValueChange = { value ->
                        if (value == SwipeToDismissBoxValue.EndToStart) {
                            musicController.removeFromQueue(actualIndex)
                            true
                        } else {
                            false
                        }
                    }
                )
                LaunchedEffect(track.id, actualIndex) {
                    if (dismissState.currentValue != SwipeToDismissBoxValue.Settled) {
                        dismissState.reset()
                    }
                }

                SwipeToDismissBox(
                    state = dismissState,
                    enableDismissFromStartToEnd = false,
                    enableDismissFromEndToStart = true,
                    backgroundContent = {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(14.dp))
                                .background(EchoAccentCoral.copy(alpha = 0.18f))
                                .padding(horizontal = 18.dp),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Remove from queue",
                                tint = EchoAccentCoral
                            )
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.surface)
                            .echoPressable(scaleOnPress = 0.985f) {
                                musicController.playQueueIndex(actualIndex)
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EchoArtworkImage(
                            imageUrl = track.coverArtUrl,
                            contentDescription = track.title,
                            seedKey = "${track.title}_${track.artistName}",
                            iconSize = 18.dp,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                color = textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artistName,
                                color = textSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (offset > 0) {
                            IconButton(
                                onClick = { musicController.moveQueueItem(actualIndex, actualIndex - 1) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.KeyboardArrowUp,
                                    contentDescription = "Move Up",
                                    tint = textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        if (offset < upcomingTracks.lastIndex) {
                            IconButton(
                                onClick = { musicController.moveQueueItem(actualIndex, actualIndex + 1) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.KeyboardArrowDown,
                                    contentDescription = "Move Down",
                                    tint = textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = { musicController.removeFromQueue(actualIndex) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Remove",
                                tint = textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Autoplay / Endless Play card at bottom of queue
            item(key = "queue_autoplay_card", contentType = "autoplay_toggle") {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(EchoRadius.lg))
                        .background(cardBg.copy(alpha = 0.7f))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AllInclusive,
                        contentDescription = null,
                        tint = if (isSmartRadioEnabled) primaryColor else textSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Autoplay Similar Songs",
                            color = textPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Keep music playing seamlessly when your queue ends",
                            color = textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = isSmartRadioEnabled,
                        onCheckedChange = { musicController.setSmartRadioEnabled(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.onPrimary,
                            checkedTrackColor = primaryColor
                        )
                    )
                }
            }

            item(key = "queue_bottom_spacer", contentType = "spacer") { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }

    if (showGenreSheet) {
        GenrePickerBottomSheet(
            musicController = musicController,
            onDismiss = { showGenreSheet = false }
        )
    }
}

package com.spotify.clone.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.spotify.clone.core.designsystem.EchoTrackRow
import com.spotify.clone.core.model.Track

@Deprecated(
    "Use EchoTrackRow",
    ReplaceWith("EchoTrackRow(track, isPlaying, onClick, onMoreClick, onSwipeQueue, onSwipeFavorite, modifier = modifier)"),
)
@Composable
fun TrackRowItem(
    track: Track,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onMoreClick: (() -> Unit)? = null,
    onSwipeQueue: (() -> Unit)? = null,
    onSwipeFavorite: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) = EchoTrackRow(
    track = track,
    isPlaying = isPlaying,
    onClick = onClick,
    onMore = onMoreClick,
    onSwipeQueue = onSwipeQueue,
    onSwipeFavorite = onSwipeFavorite,
    showSeparator = false,
    modifier = modifier,
)

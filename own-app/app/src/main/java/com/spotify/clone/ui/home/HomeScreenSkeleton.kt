package com.spotify.clone.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.echoShimmer

private const val FEATURE_ASPECT = 1.72f

@Composable
private fun SkeletonBlock(shape: Shape, modifier: Modifier) {
    Box(
        modifier
            .clip(shape)
            .background(Echo.colors.fill)
            .echoShimmer()
    )
}

/** `fill` blocks mirroring the Home layout with a diagonal shimmer sweep; static under reduced motion. */
@Composable
fun HomeScreenSkeleton(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val s = Echo.spacing
    val cardWidth = s.shelfCardWidth(LocalConfiguration.current.screenWidthDp.dp)
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = maxOf(contentPadding.calculateTopPadding(), statusTop + s.s3),
            bottom = contentPadding.calculateBottomPadding() + s.s8,
        ),
        verticalArrangement = Arrangement.spacedBy(s.s6),
        userScrollEnabled = false,
    ) {
        item {
            Column(Modifier.padding(horizontal = s.screenMargin), verticalArrangement = Arrangement.spacedBy(s.s4)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(verticalArrangement = Arrangement.spacedBy(s.s2)) {
                        SkeletonBlock(Echo.shapes.pill, Modifier.size(width = 88.dp, height = s.s6))
                        SkeletonBlock(Echo.shapes.badge, Modifier.size(width = 210.dp, height = s.s7))
                    }
                    SkeletonBlock(CircleShape, Modifier.size(s.avatarMedium))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(s.s2)) {
                    SkeletonBlock(Echo.shapes.pill, Modifier.size(width = 58.dp, height = s.s7))
                    SkeletonBlock(Echo.shapes.pill, Modifier.size(width = 74.dp, height = s.s7))
                    SkeletonBlock(Echo.shapes.pill, Modifier.size(width = 92.dp, height = s.s7))
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = s.screenMargin), verticalArrangement = Arrangement.spacedBy(s.s3)) {
                repeat(3) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(s.s3)) {
                        repeat(2) { SkeletonBlock(Echo.shapes.art, Modifier.weight(1f).height(s.artRowLarge)) }
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = s.screenMargin), verticalArrangement = Arrangement.spacedBy(s.s2)) {
                SkeletonBlock(Echo.shapes.badge, Modifier.size(width = cardWidth, height = s.s6))
                SkeletonBlock(Echo.shapes.feature, Modifier.fillMaxWidth().aspectRatio(FEATURE_ASPECT))
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(s.s3)) {
                SkeletonBlock(Echo.shapes.badge, Modifier.padding(horizontal = s.screenMargin).size(width = cardWidth, height = s.s6))
                Row(Modifier.padding(horizontal = s.screenMargin), horizontalArrangement = Arrangement.spacedBy(s.shelfCardGap)) {
                    repeat(3) {
                        Column(Modifier.width(cardWidth), verticalArrangement = Arrangement.spacedBy(s.s2)) {
                            SkeletonBlock(Echo.shapes.shelfArt, Modifier.size(cardWidth))
                            SkeletonBlock(Echo.shapes.badge, Modifier.size(width = cardWidth, height = s.s4))
                        }
                    }
                }
            }
        }
    }
}

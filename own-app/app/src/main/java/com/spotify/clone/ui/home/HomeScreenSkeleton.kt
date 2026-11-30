package com.spotify.clone.ui.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.echoShimmer
import com.spotify.clone.ui.common.rememberAmbientAnimationsAllowed

private const val FEATURE_ASPECT = 1.72f

@Composable
private fun SkeletonBlock(
    shape: Shape,
    modifier: Modifier,
    sharedPhase: State<Float>? = null,
    phaseOffset: Float = 0f,
) {
    Box(
        modifier
            .clip(shape)
            .background(Echo.colors.surfaceHigh)
            .echoShimmer(sharedPhase = sharedPhase, phaseOffset = phaseOffset)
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
    val sharedPhase = if (rememberAmbientAnimationsAllowed()) {
        val transition = rememberInfiniteTransition(label = "home_skeleton_shimmer")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1350, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "home_skeleton_phase",
        )
    } else null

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
                        SkeletonBlock(Echo.shapes.pill, Modifier.size(width = 88.dp, height = s.s6), sharedPhase, 0.00f)
                        SkeletonBlock(Echo.shapes.badge, Modifier.size(width = 210.dp, height = s.s7), sharedPhase, 0.04f)
                    }
                    SkeletonBlock(CircleShape, Modifier.size(s.avatarMedium), sharedPhase, 0.08f)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(s.s2)) {
                    SkeletonBlock(Echo.shapes.pill, Modifier.size(width = 58.dp, height = s.s7), sharedPhase, 0.10f)
                    SkeletonBlock(Echo.shapes.pill, Modifier.size(width = 74.dp, height = s.s7), sharedPhase, 0.14f)
                    SkeletonBlock(Echo.shapes.pill, Modifier.size(width = 92.dp, height = s.s7), sharedPhase, 0.18f)
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = s.screenMargin), verticalArrangement = Arrangement.spacedBy(s.s3)) {
                repeat(3) { rowIdx ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(s.s3)) {
                        repeat(2) { colIdx ->
                            SkeletonBlock(
                                Echo.shapes.art,
                                Modifier.weight(1f).height(s.artRowLarge),
                                sharedPhase,
                                0.20f + rowIdx * 0.06f + colIdx * 0.04f,
                            )
                        }
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = s.screenMargin), verticalArrangement = Arrangement.spacedBy(s.s2)) {
                SkeletonBlock(Echo.shapes.badge, Modifier.size(width = cardWidth, height = s.s6), sharedPhase, 0.40f)
                SkeletonBlock(Echo.shapes.feature, Modifier.fillMaxWidth().aspectRatio(FEATURE_ASPECT), sharedPhase, 0.45f)
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(s.s3)) {
                SkeletonBlock(Echo.shapes.badge, Modifier.padding(horizontal = s.screenMargin).size(width = cardWidth, height = s.s6), sharedPhase, 0.52f)
                Row(Modifier.padding(horizontal = s.screenMargin), horizontalArrangement = Arrangement.spacedBy(s.shelfCardGap)) {
                    repeat(3) { idx ->
                        Column(Modifier.width(cardWidth), verticalArrangement = Arrangement.spacedBy(s.s2)) {
                            SkeletonBlock(Echo.shapes.shelfArt, Modifier.size(cardWidth), sharedPhase, 0.56f + idx * 0.06f)
                            SkeletonBlock(Echo.shapes.badge, Modifier.size(width = cardWidth, height = s.s4), sharedPhase, 0.60f + idx * 0.06f)
                        }
                    }
                }
            }
        }
    }
}

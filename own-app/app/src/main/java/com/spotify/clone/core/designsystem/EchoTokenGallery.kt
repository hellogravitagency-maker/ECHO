package com.spotify.clone.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * DEBUG-ONLY token gallery. Not routed anywhere; mount it temporarily from a debug entry
 * (e.g. a long-press in Settings behind `BuildConfig.DEBUG`) to eyeball every token in light/dark.
 * It also hosts the backdrop-blur demo used to verify [EchoMaterial] on a device.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EchoTokenGallery(modifier: Modifier = Modifier) {
    val c = Echo.colors
    val t = Echo.type
    var fallbackOnly by remember { mutableStateOf(EchoMaterialDebug.forceFallback) }
    val haptics = rememberEchoHaptics()
    val backdrop = rememberEchoBackdrop()

    CompositionLocalProvider(LocalEchoBackdrop provides backdrop) {
        Box(modifier.fillMaxSize().background(c.bg)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .echoBackdropSource(backdrop)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Echo.spacing.screenMargin, vertical = Echo.spacing.s6),
                verticalArrangement = Arrangement.spacedBy(Echo.spacing.sectionGap),
            ) {
                Text("Token gallery", style = t.largeTitle, color = c.textPrimary)

                GallerySection("Colour") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "bg" to c.bg, "bgGrouped" to c.bgGrouped, "surface" to c.surface,
                            "surfaceRaised" to c.surfaceRaised, "fill" to c.fill, "fillPressed" to c.fillPressed,
                            "separator" to c.separator, "textPrimary" to c.textPrimary,
                            "textSecondary" to c.textSecondary, "textTertiary" to c.textTertiary,
                            "accent" to c.accent, "onAccent" to c.onAccent, "accentFill" to c.accentFill,
                            "love" to c.love, "danger" to c.danger, "success" to c.success, "scrim" to c.scrim,
                            "lowest" to c.surfaceLowest, "low" to c.surfaceLow, "container" to c.surfaceContainer,
                            "high" to c.surfaceHigh, "highest" to c.surfaceHighest,
                        ).forEach { (name, color) -> Swatch(name, color) }
                    }
                }

                GallerySection("Accent presets") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EchoAccent.entries.forEach { a ->
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(Echo.shapes.pill)
                                    .background(if (c.isDark) a.spec.dark else a.spec.light)
                                    .echoPress { ThemeManager.setAccent(a) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EchoTints.all.forEach { Box(Modifier.size(24.dp).clip(Echo.shapes.badge).background(it)) }
                    }
                }

                GallerySection("Type") {
                    listOf(
                        "display 48" to t.display, "largeTitle 34" to t.largeTitle, "title1 28" to t.title1,
                        "title2 22" to t.title2, "title3 20" to t.title3, "headline 17" to t.headline,
                        "body 17" to t.body, "callout 16" to t.callout, "subhead 15" to t.subhead,
                        "footnote 13" to t.footnote, "caption1 12" to t.caption1, "caption2 11" to t.caption2,
                        "nowPlayingTitle 24" to t.nowPlayingTitle, "lyric 32" to t.lyric,
                        "lyricBacking 22" to t.lyricBacking, "lyricSub 15" to t.lyricSub,
                    ).forEach { (name, style) -> Text(name, style = style, color = c.textPrimary) }
                    Text("0123456789 tabular", style = t.body.tabular(), color = c.textSecondary)
                }

                GallerySection("Spacing (4 dp grid)") {
                    listOf(
                        "s1" to Echo.spacing.s1, "s2" to Echo.spacing.s2, "s3" to Echo.spacing.s3,
                        "s4" to Echo.spacing.s4, "s5" to Echo.spacing.s5, "s6" to Echo.spacing.s6,
                        "s7" to Echo.spacing.s7, "s8" to Echo.spacing.s8, "s9" to Echo.spacing.s9,
                        "s10" to Echo.spacing.s10,
                    ).forEach { (name, d) -> Bar(name, d, c.accent) }
                }

                GallerySection("Radii / shapes") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            EchoRadius.r4, EchoRadius.r8, EchoRadius.r12, EchoRadius.r16,
                            EchoRadius.r20, EchoRadius.r24, EchoRadius.r28,
                        ).forEach { r ->
                            Box(Modifier.size(40.dp).clip(EchoShapes.squircle(r)).background(c.accentFill))
                        }
                    }
                }

                GallerySection("Motion: tap to feel press / row press") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .clip(Echo.shapes.card)
                            .background(c.accent)
                            .echoPress(haptic = EchoHapticType.Light) {},
                        contentAlignment = Alignment.Center,
                    ) { Text("echoPress", style = t.headline, color = c.onAccent) }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .background(c.surface)
                            .echoRowPress(haptic = EchoHapticType.Selection) {}
                            .padding(horizontal = 20.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) { Text("echoRowPress", style = t.body, color = c.textPrimary) }
                }

                GallerySection("Haptics") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        EchoHapticType.entries.forEach { type ->
                            Box(
                                Modifier
                                    .clip(Echo.shapes.pill)
                                    .background(c.fill)
                                    .echoPress { haptics.perform(type) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                            ) { Text(type.name, style = t.subhead, color = c.textPrimary) }
                        }
                    }
                }

                GallerySection("Materials (blur needs API 31+, content scrolls under)") {
                    Box(
                        Modifier
                            .clip(Echo.shapes.pill)
                            .background(c.fill)
                            .echoPress {
                                fallbackOnly = !fallbackOnly
                                EchoMaterialDebug.forceFallback = fallbackOnly
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(
                            if (fallbackOnly) "Showing fallback (tap for blur)" else "Showing blur (tap for fallback)",
                            style = t.subhead,
                            color = c.textPrimary,
                        )
                    }
                    // Colourful stripes so the blur is obvious
                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        EchoTints.all.forEach { tint ->
                            Box(Modifier.fillMaxWidth().height(36.dp).background(tint)) {
                                Text("Backdrop content row", style = t.footnote, color = Color.White, modifier = Modifier.padding(8.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(120.dp))
                }
            }

            // Floating chrome overlapping the scrolled content
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(EchoInsets.miniPlayerHeight)
                        .echoChromeShadow(Echo.shapes.card)
                        .echoMaterial(EchoMaterialKind.Chrome, Echo.shapes.card),
                    contentAlignment = Alignment.CenterStart,
                ) { Text("Chrome material (mini-player)", style = t.headline, color = c.textPrimary, modifier = Modifier.padding(start = 16.dp)) }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(EchoInsets.tabBarHeight)
                        .echoMaterial(EchoMaterialKind.Chrome, RectangleShape, edge = EchoMaterialEdge.Top),
                    contentAlignment = Alignment.Center,
                ) { Text("Tab bar", style = t.caption2, color = c.textSecondary) }
            }
        }
    }
}

@Composable
private fun GallerySection(title: String, content: @Composable () -> Unit) {
    val c = Echo.colors
    Column(verticalArrangement = Arrangement.spacedBy(Echo.spacing.sectionHeaderGap)) {
        Text(title, style = Echo.type.title2, color = c.textPrimary)
        content()
    }
}

@Composable
private fun Swatch(name: String, color: Color) {
    val c = Echo.colors
    Column(Modifier.width(76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(width = 76.dp, height = 40.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(c.textTertiary.copy(alpha = 0.25f))
                .padding(0.5.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(color),
        )
        Text(name, style = Echo.type.caption2, color = c.textSecondary, maxLines = 1)
    }
}

@Composable
private fun Bar(name: String, width: Dp, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, style = Echo.type.caption1, color = Echo.colors.textSecondary, modifier = Modifier.width(32.dp))
        Box(Modifier.width(width).height(8.dp).clip(Echo.shapes.pill).background(color))
    }
}

@Preview(name = "Gallery light", showBackground = true, heightDp = 1800)
@Composable
private fun EchoTokenGalleryLightPreview() {
    EchoTheme { EchoTokenGallery() }
}

@Preview(name = "Gallery dark", showBackground = true, heightDp = 1800, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun EchoTokenGalleryDarkPreview() {
    EchoTheme { EchoTokenGallery() }
}

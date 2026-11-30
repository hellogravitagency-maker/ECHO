package com.spotify.clone.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * ECHO spacing (spec 3.3). Base unit 4 dp: s0..s10.
 * Legacy `spaceN` / ad-hoc values remain for unmigrated screens; new code uses s0..s10 and
 * the named metrics below.
 */
object EchoSpacing {
    // ---- Calm scale (4 dp grid) ----
    val s0: Dp = 0.dp
    val s1: Dp = 4.dp
    val s2: Dp = 8.dp
    val s3: Dp = 12.dp
    val s4: Dp = 16.dp
    val s5: Dp = 20.dp
    val s6: Dp = 24.dp
    val s7: Dp = 32.dp
    val s8: Dp = 40.dp
    val s9: Dp = 48.dp
    val s10: Dp = 64.dp

    // ---- Layout metrics ----
    val screenMargin: Dp = 20.dp
    val sectionGap: Dp = 32.dp
    val sectionHeaderGap: Dp = 12.dp
    val shelfCardGap: Dp = 12.dp
    val rowMinHeight: Dp = 64.dp
    val rowMinHeightCompact: Dp = 52.dp
    val rowLeadingPadding: Dp = 20.dp
    val rowTrailingPadding: Dp = 8.dp
    val rowArtGap: Dp = 12.dp
    /** Hairline inset for track rows: 20 + art 48 + 12. */
    val trackHairlineInset: Dp = 80.dp
    /** 0.5 dp separator thickness. */
    val hairline: Dp = 0.5.dp
    /** Minimum hit area (also provided as LocalMinimumInteractiveComponentSize). */
    val minHitArea: Dp = 44.dp

    // Icon sizes
    val iconInline: Dp = 16.dp
    val iconRowTrailing: Dp = 20.dp
    val iconDefault: Dp = 24.dp
    val iconTransportSecondary: Dp = 28.dp
    val iconTransportSkip: Dp = 36.dp
    val iconPlayPause: Dp = 44.dp

    // Artwork sizes
    val artRow: Dp = 48.dp
    val artRowLarge: Dp = 56.dp
    val artMini: Dp = 44.dp
    val artDetailHero: Dp = 240.dp
    val avatarSmall: Dp = 32.dp
    val avatarMedium: Dp = 40.dp
    val avatarLarge: Dp = 96.dp

    /** Shelf card width: shows a peek of the next card. Pass screen width minus nothing. */
    fun shelfCardWidth(screenWidth: Dp): Dp =
        ((screenWidth - 20.dp) / 2.35f).coerceIn(140.dp, 180.dp)

    // ---- Legacy (deprecated, kept compiling) ----
    val space2: Dp = 2.dp
    val space4: Dp = 4.dp
    val space6: Dp = 6.dp
    val space8: Dp = 8.dp
    val space10: Dp = 10.dp
    val space12: Dp = 12.dp
    val space14: Dp = 14.dp
    val space16: Dp = 16.dp
    val space18: Dp = 18.dp
    val space20: Dp = 20.dp
    val space24: Dp = 24.dp
    val space28: Dp = 28.dp
    val space32: Dp = 32.dp
    val space40: Dp = 40.dp
    val space48: Dp = 48.dp
    val space56: Dp = 56.dp
    val space64: Dp = 64.dp
    val space80: Dp = 80.dp

    val screenHorizontalMargin: Dp = 20.dp
    val screenTopMargin: Dp = 16.dp
    val sectionSpacing: Dp = 28.dp
    val cardSpacing: Dp = 14.dp
    val itemSpacing: Dp = 10.dp

    val bottomNavHeight: Dp = 64.dp
    val miniPlayerHeight: Dp = 64.dp
    val topAppBarHeight: Dp = 60.dp
    val searchBarHeight: Dp = 54.dp
    val minTouchTarget: Dp = 48.dp

    val artworkMini: Dp = 46.dp
    val artworkRow: Dp = 52.dp
    val artworkMedium: Dp = 76.dp
    val artworkCard: Dp = 152.dp
    val artworkCardLarge: Dp = 168.dp
    val artworkHero: Dp = 308.dp
    val artistAvatarSmall: Dp = 44.dp
    val artistAvatarMedium: Dp = 76.dp
    val artistAvatarLarge: Dp = 98.dp

    val buttonSmall: Dp = 40.dp
    val buttonMedium: Dp = 48.dp
    val buttonLarge: Dp = 56.dp
    val playFabSmall: Dp = 48.dp
    val playFabStandard: Dp = 56.dp
    val playFabHero: Dp = 72.dp
}

/**
 * ECHO radii (spec 3.4): r4 badges, r8 thumbs up to 56 dp, r12 art up to 180 dp / fields / tiles,
 * r16 grouped containers / mini-player / cards, r20 feature cards / detail hero art,
 * r24 Now Playing art / dialogs, r28 sheet top corners, pill = capsule.
 * Use [EchoShapes] for the matching continuous-corner shapes.
 */
object EchoRadius {
    val r4: Dp = 4.dp
    val r8: Dp = 8.dp
    val r12: Dp = 12.dp
    val r16: Dp = 16.dp
    val r20: Dp = 20.dp
    val r24: Dp = 24.dp
    val r28: Dp = 28.dp
    val pill: Dp = 999.dp

    // ---- Legacy (kept compiling) ----
    val none: Dp = 0.dp
    val xs: Dp = 10.dp
    val sm: Dp = 16.dp
    val md: Dp = 20.dp
    val lg: Dp = 24.dp
    val xl: Dp = 28.dp
    val xxl: Dp = 32.dp
    val circular: Dp = 999.dp

    fun nested(outer: Dp, padding: Dp): Dp = (outer - padding).coerceAtLeast(r4)
}

/**
 * M3 shape scale mapped onto the Calm radii so stock widgets (dialogs, sheets, chips) match.
 * Plain rounded corners here (cheap); squircles are applied explicitly via [EchoShapes].
 */
val EchoExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(EchoRadius.r8),
    small = RoundedCornerShape(EchoRadius.r12),
    medium = RoundedCornerShape(EchoRadius.r16),
    large = RoundedCornerShape(EchoRadius.r20),
    extraLarge = RoundedCornerShape(EchoRadius.r28)
)

/**
 * Chrome metrics. The shell (WP2) provides [LocalEchoChromeBottom] with the measured height of
 * tab bar + mini-player + system inset; screens add it to their bottom content padding.
 */
object EchoInsets {
    val tabBarHeight: Dp = 49.dp
    val miniPlayerHeight: Dp = 62.dp
    val miniPlayerSideMargin: Dp = 16.dp
    /** Mini-player + its 8 dp gaps. */
    val miniPlayerClearance: Dp = 78.dp
    val navBarHeight: Dp = 44.dp
    val contentTailPadding: Dp = 16.dp

    fun contentBottom(systemBottomInset: Dp, hasMiniPlayer: Boolean): Dp =
        tabBarHeight + systemBottomInset + (if (hasMiniPlayer) miniPlayerClearance else 0.dp) + contentTailPadding
}

val LocalEchoChromeBottom = compositionLocalOf { 0.dp }

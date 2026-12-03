package com.spotify.clone.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.draw.drawWithContent
import com.spotify.clone.core.designsystem.ArtworkColors
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoEmptyState
import com.spotify.clone.core.designsystem.EchoHapticType
import com.spotify.clone.core.designsystem.EchoMotion
import com.spotify.clone.core.designsystem.LocalReducedMotion
import com.spotify.clone.core.designsystem.rememberEchoHaptics
import com.spotify.clone.core.lyrics.InstrumentalGap
import com.spotify.clone.core.lyrics.LyricsDoc
import com.spotify.clone.core.lyrics.LyricsPlayhead
import com.spotify.clone.core.lyrics.LyricsRepository
import com.spotify.clone.core.lyrics.PositionAnchor
import com.spotify.clone.core.lyrics.PositionClock
import com.spotify.clone.core.model.LyricsResult
import com.spotify.clone.core.model.PositionState
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.settings.SettingsManager
import com.spotify.clone.ui.player.np.rememberFrameTick
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val ANCHOR = 0.30f
private const val INACTIVE_ALPHA = 0.38f
private const val INACTIVE_SCALE = 0.96f
private const val FLOW_SCALE = 1.04f
private const val HALO_ALPHA = 0.18f
private const val USER_SCROLL_RESUME_MS = 3_000L
private const val SNAP_ROWS = 4
private const val FADE_MS = 160
private const val SUB_ALPHA = 0.6f

private class LyricRow(val line: Int, val gap: InstrumentalGap?)

private fun buildRows(doc: LyricsDoc): List<LyricRow> {
    val rows = ArrayList<LyricRow>(doc.size + 2)
    doc.gapAfter(-1)?.let { rows += LyricRow(-1, it) }
    for (i in 0 until doc.size) {
        rows += LyricRow(i, null)
        doc.gapAfter(i)?.let { rows += LyricRow(-1, it) }
    }
    return rows
}

/**
 * Lyrics list for Now Playing (spec 4.7). Left aligned, no card. The list never recomposes while playing:
 * [LyricsPlayhead] publishes only line changes, auto-scroll follows them with an Echo spring, and the
 * word fill and gap dots read the clock in draw lambdas.
 *
 * Sync types: UNSYNCED shows static text (no highlight, no seeking), LINE_SYNCED highlights the line,
 * SYLLABLE_SYNCED also fills the line word by word. Only real word times fill; estimates never do.
 *
 * Frozen parameters keep their meaning; [doc] and [clock] are the optional replacements for [lyricsResult]
 * and [currentPositionMs] and [offsetMs] is the per-track calibration. The view has no toolbar: the host
 * owns the overflow menu, so [onFullscreenClick], [onOffsetClick], [onSizeClick], [onShareClick] and the
 * playback arguments are accepted for source compatibility only.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun ModernLyricsView(
    lyricsResult: LyricsResult,
    currentPositionMs: Long,
    artworkColors: ArtworkColors,
    modifier: Modifier = Modifier,
    track: Track? = null,
    isPlaying: Boolean = true,
    playbackSpeed: Float = 1.0f,
    isDarkMode: Boolean = true,
    positionStateFlow: StateFlow<PositionState>? = null,
    onSeekTo: (Long) -> Unit = {},
    onFullscreenClick: (() -> Unit)? = null,
    onOffsetClick: (() -> Unit)? = null,
    onSizeClick: (() -> Unit)? = null,
    onShareClick: ((Int) -> Unit)? = null,
    doc: LyricsDoc? = null,
    clock: PositionClock? = null,
    offsetMs: Long = 0L,
) {
    val reduced = LocalReducedMotion.current
    val haptics = rememberEchoHaptics()
    val scope = rememberCoroutineScope()
    val lyricsDoc = doc ?: remember(lyricsResult, track?.id) { LyricsDoc.fromResult(lyricsResult, track?.id.orEmpty()) }

    if (lyricsDoc.isEmpty) {
        EchoEmptyState(
            icon = Icons.Rounded.Lyrics,
            title = "Lyrics unavailable",
            message = "There are no lyrics for this song yet.",
            modifier = modifier.fillMaxSize(),
        )
        return
    }

    val fallbackClock = remember(lyricsDoc) { MutableFixedPositionClock(currentPositionMs, isPlaying) }
    if (clock == null) {
        androidx.compose.runtime.SideEffect {
            fallbackClock.update(currentPositionMs, isPlaying)
        }
    }
    val posClock = clock ?: fallbackClock
    val sizeTierName by SettingsManager.lyricsSizeTier.collectAsState()
    val useRoman by SettingsManager.lyricsUseRomanized.collectAsState()
    val karaoke by PlayerChromePreferences.karaokeEnabled.collectAsState()
    val visualStyle by PlayerChromePreferences.lyricsVisualStyle.collectAsState()
    val translationLang by PlayerChromePreferences.translationLanguage.collectAsState()
    val sizeTier = remember(sizeTierName) { LyricsSizeTier.entries.find { it.name == sizeTierName } ?: LyricsSizeTier.STANDARD }

    var translated by remember(lyricsDoc) { mutableStateOf<Map<Int, String>>(emptyMap()) }
    LaunchedEffect(lyricsDoc, translationLang, track?.id) {
        val lang = translationLang
        translated = if (lang != null && track != null) {
            LyricsRepository.translateLyrics(track, lyricsDoc.toResult().lines, lang)
        } else emptyMap()
    }

    val synced = lyricsDoc.isSynced
    val playhead = remember(lyricsDoc, posClock) { LyricsPlayhead(lyricsDoc, posClock) }
    SideEffect { playhead.offsetMs = offsetMs }
    LaunchedEffect(playhead) { playhead.run() }
    val activeLine = playhead.activeIndex.collectAsState()
    val activeGap = playhead.activeGap.collectAsState()
    val tick = rememberFrameTick(isPlaying && synced, positionStateFlow)

    val rows = remember(lyricsDoc) { buildRows(lyricsDoc) }
    val rowOfLine = remember(rows) { IntArray(lyricsDoc.size).also { m -> rows.forEachIndexed { r, row -> if (row.line >= 0) m[row.line] = r } } }

    val active = Echo.colors.textPrimary
    val lineStyle = scaled(Echo.type.lyric, sizeTier.fontSizeSp / LyricsSizeTier.STANDARD.fontSizeSp)
    val subStyle = Echo.type.lyricSub

    val listState = rememberLazyListState()
    var userScrolling by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val anchorDp = maxHeight * ANCHOR
        val tailDp = maxHeight * (1f - ANCHOR)

        suspend fun follow(row: Int, previous: Int) {
            val anchorPx = (listState.layoutInfo.viewportSize.height * ANCHOR).toInt()
            val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == row + 1 }
            val near = info != null && previous >= 0 && abs(row - previous) < SNAP_ROWS
            if (near && !reduced) {
                listState.animateScrollBy((info!!.offset - anchorPx).toFloat(), EchoMotion.Smooth)
            } else {
                listState.scrollToItem(row + 1, -anchorPx)
            }
        }

        LaunchedEffect(playhead, rows) {
            var previous = -1
            snapshotFlow {
                val gap = activeGap.value
                when {
                    !synced -> -1
                    gap != null -> rows.indexOfFirst { it.gap?.afterIndex == gap.afterIndex }
                    else -> rowOfLine.getOrElse(activeLine.value) { -1 }
                } to userScrolling
            }.collectLatest { (row, scrolling) ->
                if (row >= 0 && !scrolling) follow(row, previous)
                if (row >= 0) previous = row
            }
        }
        LaunchedEffect(listState) {
            var resume: Job? = null
            listState.interactionSource.interactions.collect { event ->
                when (event) {
                    is DragInteraction.Start -> {
                        resume?.cancel()
                        userScrolling = true
                    }
                    is DragInteraction.Stop, is DragInteraction.Cancel -> {
                        resume?.cancel()
                        resume = scope.launch {
                            delay(USER_SCROLL_RESUME_MS)
                            userScrolling = false
                        }
                    }
                }
            }
        }

        val fade = Brush.verticalGradient(0f to Color.Transparent, 0.06f to Color.Black, 0.9f to Color.Black, 1f to Color.Transparent)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(fade, blendMode = BlendMode.DstIn)
                },
        ) {
            item(key = "anchor", contentType = "spacer") { Spacer(Modifier.height(anchorDp)) }
            itemsIndexed(
                rows,
                key = { _, r -> if (r.line >= 0) "l${r.line}" else "g${r.gap?.afterIndex}" },
                contentType = { _, r -> if (r.line >= 0) "line" else "gap" },
            ) { _, row ->
                val gap = row.gap
                if (gap != null) {
                    val current by remember(gap, playhead) { derivedStateOf { activeGap.value?.afterIndex == gap.afterIndex } }
                    InstrumentalBreakIndicator(
                        progress = { if (current) { tick.value; playhead.gapProgress() ?: 0f } else 0f },
                        breathing = current && isPlaying,
                        color = active,
                        modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin).graphicsLayer {
                            alpha = if (current) 1f else INACTIVE_ALPHA
                        },
                    )
                } else {
                    val i = row.line
                    val hasWordTimes = karaoke && lyricsDoc.hasRealWordTimings && !lyricsDoc.wordTimingsEstimated[i]
                    LyricLineItem(
                        text = lyricsDoc.text[i],
                        roman = if (useRoman) lyricsDoc.roman[i] else null,
                        translation = translated[i],
                        isActive = remember(i, playhead, synced) { derivedStateOf { synced && activeLine.value == i } },
                        synced = synced,
                        fill = hasWordTimes,
                        rtl = lyricsDoc.isRtl,
                        progress = { tick.value; playhead.charProgress(i) },
                        style = lineStyle,
                        subStyle = subStyle,
                        activeColor = active,
                        scaleActive = if (visualStyle == LyricsVisualStyle.FLOW) FLOW_SCALE else 1f,
                        halo = visualStyle == LyricsVisualStyle.HALO,
                        onClick = if (synced) {
                            {
                                haptics.perform(EchoHapticType.Selection)
                                userScrolling = false
                                onSeekTo((lyricsDoc.startMs[i] - offsetMs).coerceAtLeast(0L))
                            }
                        } else null,
                    )
                }
            }
            item(key = "credit", contentType = "credit") {
                Column {
                    Text(
                        text = if (synced) "Lyrics from ${lyricsDoc.provider}" else "Lyrics from ${lyricsDoc.provider}, not time-synced",
                        style = Echo.type.footnote,
                        color = Echo.colors.textTertiary,
                        modifier = Modifier.padding(horizontal = Echo.spacing.screenMargin, vertical = Echo.spacing.s5),
                    )
                    Spacer(Modifier.height(tailDp))
                }
            }
        }
    }
}

private fun scaled(style: TextStyle, factor: Float): TextStyle =
    if (factor == 1f) style else style.copy(fontSize = style.fontSize * factor, lineHeight = style.lineHeight * factor)

@Composable
private fun LyricLineItem(
    text: String,
    roman: String?,
    translation: String?,
    isActive: State<Boolean>,
    synced: Boolean,
    fill: Boolean,
    rtl: Boolean,
    progress: () -> Float,
    style: TextStyle,
    subStyle: TextStyle,
    activeColor: Color,
    scaleActive: Float,
    halo: Boolean,
    onClick: (() -> Unit)?,
) {
    val reduced = LocalReducedMotion.current
    val on = isActive.value
    val alpha = animateFloatAsState(
        targetValue = if (!synced || on) 1f else INACTIVE_ALPHA,
        animationSpec = if (reduced) tween(FADE_MS) else EchoMotion.Effects,
        label = "lyric_alpha",
    )
    val scale = animateFloatAsState(
        targetValue = if (reduced || !synced) 1f else if (on) scaleActive else INACTIVE_SCALE,
        animationSpec = EchoMotion.Smooth,
        label = "lyric_scale",
    )
    val haloAlpha = animateFloatAsState(if (halo && on) HALO_ALPHA else 0f, tween(FADE_MS), label = "lyric_halo")
    val interaction = remember { MutableInteractionSource() }
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                this.alpha = alpha.value
                scaleX = scale.value
                scaleY = scale.value
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .drawBehind { if (haloAlpha.value > 0f) drawRect(activeColor.copy(alpha = haloAlpha.value)) }
            .then(
                if (onClick != null) {
                    Modifier.clickable(interaction, null, role = Role.Button, onClickLabel = "Seek to this line", onClick = onClick)
                } else Modifier
            )
            .semantics { selected = on }
            .padding(horizontal = Echo.spacing.screenMargin, vertical = Echo.spacing.s2),
    ) {
        if (fill && on) {
            ModernLyricsKaraokeCanvas(
                text = text,
                progress = progress,
                style = style,
                activeColor = activeColor,
                inactiveColor = activeColor.copy(alpha = INACTIVE_ALPHA),
                rtl = rtl,
            )
        } else {
            Text(text = text, style = style, color = activeColor)
        }
        val subs = listOfNotNull(roman, translation)
        subs.forEach { Text(it, style = subStyle, color = Echo.colors.textPrimary.copy(alpha = SUB_ALPHA)) }
    }
}

private class MutableFixedPositionClock(initialPosMs: Long, initialPlaying: Boolean) : PositionClock {
    @Volatile
    override var anchor: PositionAnchor = PositionAnchor(initialPosMs, 0L, initialPlaying, 1f)
        private set

    fun update(positionMs: Long, isPlaying: Boolean) {
        if (anchor.positionMs != positionMs || anchor.isPlaying != isPlaying) {
            anchor = PositionAnchor(positionMs, 0L, isPlaying, 1f)
        }
    }

    override fun nowNanos(): Long = 0L
}

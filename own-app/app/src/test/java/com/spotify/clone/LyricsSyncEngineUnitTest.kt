package com.spotify.clone

import com.spotify.clone.core.lyrics.ExtrapolatingPositionClock
import com.spotify.clone.core.lyrics.FixedPositionClock
import com.spotify.clone.core.lyrics.LyricsConfidence
import com.spotify.clone.core.lyrics.LyricsDoc
import com.spotify.clone.core.lyrics.LyricsPlayhead
import com.spotify.clone.core.lyrics.LyricsSyncEngine
import com.spotify.clone.core.model.LyricLine
import com.spotify.clone.core.model.LyricsResult
import com.spotify.clone.core.model.LyricsSyncType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsSyncEngineUnitTest {

    private fun docOf(vararg startsMs: Long): LyricsDoc = LyricsDoc.build(
        "k", "test", LyricsSyncType.LINE_SYNCED, LyricsConfidence.EXACT,
        startsMs.mapIndexed { i, t -> LyricLine(t, "line ${i + 1} la la test") }
    )

    private class FakeNanos {
        var ms = 0L
        fun now() = ms * 1_000_000L
    }

    @Test
    fun `plain lyrics stay unsynced and receive no timestamps`() {
        val plain = LyricsResult(
            syncType = LyricsSyncType.UNSYNCED,
            lines = listOf(LyricLine(-1L, "line one"), LyricLine(-1L, "line two"), LyricLine(-1L, "line three")),
            provider = "Test"
        )
        val prepared = LyricsSyncEngine.prepareEnglishSyncedLyrics(plain, trackDurationMs = 180_000L)
        assertEquals(LyricsSyncType.UNSYNCED, prepared.syncType)
        assertEquals("Test", prepared.provider)
        assertTrue(prepared.lines.all { it.timestampMs == -1L })

        val doc = LyricsDoc.fromResult(plain, "k")
        assertFalse(doc.isSynced)
        assertEquals(LyricsConfidence.UNSYNCED, doc.confidence)
        assertTrue(doc.instrumentalGaps.isEmpty())
        val playhead = LyricsPlayhead(doc, FixedPositionClock(60_000L))
        assertEquals(-1, playhead.tick())
    }

    @Test
    fun `binary search picks the last line at or before position plus lookahead`() {
        val starts = longArrayOf(1_000L, 5_000L, 9_000L, 9_000L, 20_000L)
        assertEquals(0, LyricsSyncEngine.activeLineIndex(starts, 0L, lookaheadMs = 0L))
        assertEquals(-1, LyricsSyncEngine.activeLineIndex(starts, 0L, lookaheadMs = 0L, clampToFirst = false))
        assertEquals(0, LyricsSyncEngine.activeLineIndex(starts, 4_999L, lookaheadMs = 0L))
        assertEquals(1, LyricsSyncEngine.activeLineIndex(starts, 5_000L, lookaheadMs = 0L))
        assertEquals(3, LyricsSyncEngine.activeLineIndex(starts, 9_000L, lookaheadMs = 0L))
        assertEquals(4, LyricsSyncEngine.activeLineIndex(starts, 999_999L, lookaheadMs = 0L))
        assertEquals(-1, LyricsSyncEngine.activeLineIndex(LongArray(0), 10L))
    }

    @Test
    fun `default lookahead is 150 ms and shows the next line early`() {
        assertEquals(150L, LyricsSyncEngine.DEFAULT_LOOKAHEAD_MS)
        val starts = longArrayOf(0L, 10_000L)
        assertEquals(0, LyricsSyncEngine.activeLineIndex(starts, 9_849L))
        assertEquals(1, LyricsSyncEngine.activeLineIndex(starts, 9_850L))
        assertEquals(0, LyricsSyncEngine.activeLineIndex(starts, 9_899L, lookaheadMs = 0L))
    }

    @Test
    fun `list overload agrees with the array version and rejects unsynced lines`() {
        val lines = listOf(LyricLine(1_000L, "a"), LyricLine(2_000L, "b"), LyricLine(3_000L, "c"))
        for (pos in 0L..4_000L step 50L) {
            assertEquals(
                LyricsSyncEngine.activeLineIndex(longArrayOf(1_000L, 2_000L, 3_000L), pos),
                LyricsSyncEngine.activeLineIndex(lines, pos)
            )
        }
        assertEquals(-1, LyricsSyncEngine.activeLineIndex(listOf(LyricLine(-1L, "a")), 5_000L))
    }

    @Test
    fun `incremental pointer matches binary search across forward play, seeks and pause`() {
        val starts = LongArray(40) { 2_000L + it * 3_700L }
        val doc = docOf(*starts)
        val nanos = FakeNanos()
        val clock = ExtrapolatingPositionClock(nanos::now)
        val playhead = LyricsPlayhead(doc, clock, lookaheadMs = 150L)

        clock.setAnchor(0L, isPlaying = true)
        val seeks = mapOf(1_000 to 120_000L, 1_500 to 5_000L, 2_000 to 0L, 2_400 to 140_000L)
        for (frame in 0 until 4_000) {
            seeks[frame]?.let { clock.setAnchor(it, isPlaying = true) }
            if (frame == 3_000) clock.setAnchor(clock.positionMs(), isPlaying = false)
            nanos.ms += 33
            val expected = LyricsSyncEngine.activeLineIndex(starts, clock.positionMs(), 150L)
            assertEquals("frame $frame", expected, playhead.tick())
        }
    }

    @Test
    fun `active index flow only changes when the line changes`() {
        val doc = docOf(1_000L, 5_000L, 9_000L)
        val nanos = FakeNanos()
        val clock = ExtrapolatingPositionClock(nanos::now)
        clock.setAnchor(0L, isPlaying = true)
        val playhead = LyricsPlayhead(doc, clock, lookaheadMs = 0L)
        val seen = mutableListOf<Int>()
        var last = playhead.activeIndex.value
        seen += last
        repeat(400) {
            nanos.ms += 25
            playhead.tick()
            val v = playhead.activeIndex.value
            if (v != last) {
                seen += v
                last = v
            }
        }
        assertEquals(listOf(0, 1, 2), seen)
    }

    @Test
    fun `per track offset shifts the active line`() {
        val doc = docOf(1_000L, 5_000L)
        val playhead = LyricsPlayhead(doc, FixedPositionClock(4_000L), lookaheadMs = 0L, offsetMs = 0L)
        assertEquals(0, playhead.tick())
        playhead.offsetMs = 1_000L
        assertEquals(1, playhead.tick())
        playhead.offsetMs = -2_000L
        assertEquals(0, playhead.tick())
    }

    @Test
    fun `clock extrapolates with speed and freezes on pause and buffering`() {
        val nanos = FakeNanos()
        val clock = ExtrapolatingPositionClock(nanos::now)
        clock.setAnchor(10_000L, isPlaying = true, speed = 1f)
        nanos.ms = 1_000
        assertEquals(11_000L, clock.positionMs())
        clock.setAnchor(clock.positionMs(), isPlaying = true, speed = 2f)
        nanos.ms = 2_000
        assertEquals(13_000L, clock.positionMs())
        clock.setAnchor(clock.positionMs(), isPlaying = false)
        nanos.ms = 9_000
        assertEquals(13_000L, clock.positionMs())
        clock.setAnchor(13_000L, isPlaying = true, isBuffering = true)
        nanos.ms = 12_000
        assertEquals(13_000L, clock.positionMs())
    }

    @Test
    fun `resync ignores small drift and corrects large drift`() {
        val nanos = FakeNanos()
        val clock = ExtrapolatingPositionClock(nanos::now)
        clock.setAnchor(0L, isPlaying = true)
        nanos.ms = 1_000
        clock.resync(actualPositionMs = 1_050L, isPlaying = true)
        assertEquals(1_000L, clock.positionMs())
        clock.resync(actualPositionMs = 1_300L, isPlaying = true)
        assertEquals(1_300L, clock.positionMs())
    }

    @Test
    fun `instrumental gaps are found for intro and long breaks only`() {
        val lines = listOf(
            LyricLine(12_000L, "line one", durationMs = 2_000L),
            LyricLine(15_000L, "line two", durationMs = 2_000L),
            LyricLine(30_000L, "line three", durationMs = 2_000L),
            LyricLine(33_000L, "line four", durationMs = 2_000L)
        )
        val doc = LyricsDoc.build("k", "t", LyricsSyncType.LINE_SYNCED, LyricsConfidence.EXACT, lines)
        val gaps = doc.instrumentalGaps
        assertEquals(2, gaps.size)
        assertEquals(-1, gaps[0].afterIndex)
        assertEquals(0L, gaps[0].startMs)
        assertEquals(12_000L, gaps[0].endMs)
        assertEquals(1, gaps[1].afterIndex)
        assertEquals(17_000L, gaps[1].startMs)
        assertEquals(30_000L, gaps[1].endMs)
        assertNull(doc.gapAfter(0))

        val nanos = FakeNanos()
        val clock = ExtrapolatingPositionClock(nanos::now)
        clock.setAnchor(23_500L, isPlaying = false)
        val playhead = LyricsPlayhead(doc, clock, lookaheadMs = 0L)
        playhead.tick()
        assertNotNull(playhead.activeGap.value)
        assertEquals(0.5f, playhead.gapProgress()!!, 0.01f)
        clock.setAnchor(31_000L, isPlaying = false)
        playhead.tick()
        assertNull(playhead.activeGap.value)
    }

    @Test
    fun `estimated word timings split a line by character weight and stay monotonic`() {
        val doc = docOf(0L, 4_000L)
        assertTrue(doc.wordTimingsEstimated[0])
        val words = doc.words[0]
        assertEquals(doc.text[0].length, words.sumOf { it.numChars })
        for (i in 1 until words.size) assertTrue(words[i].startMs >= words[i - 1].endMs)
        assertEquals(0f, doc.charProgress(0, 0L), 0.001f)
        assertEquals(1f, doc.charProgress(0, doc.endMs[0] + 10), 0.001f)
        val mid = doc.charProgress(0, doc.endMs[0] / 2)
        assertTrue(mid > 0.2f && mid < 0.8f)
        var prev = 0f
        for (t in 0L..doc.endMs[0] step 50L) {
            val p = doc.charProgress(0, t)
            assertTrue(p >= prev)
            prev = p
        }
    }

    @Test
    fun `existing romanized text is preserved and Indic text is transliterated`() {
        assertEquals("line roman", LyricsSyncEngine.toEnglishText(LyricLine(10_270L, "line", "line roman")))
        assertEquals("Dil se", LyricsSyncEngine.toEnglishText(LyricLine(0L, "दिल से")))
        val telugu = LyricsSyncEngine.toEnglishText(LyricLine(0L, "నమస్తే లోకం"))
        assertTrue(telugu.isNotBlank() && telugu.none { it.code in 0x0900..0x0D7F })
    }
}

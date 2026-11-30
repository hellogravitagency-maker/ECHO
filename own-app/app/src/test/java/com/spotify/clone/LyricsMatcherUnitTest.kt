package com.spotify.clone

import com.spotify.clone.core.lyrics.LyricsConfidence
import com.spotify.clone.core.lyrics.LyricsMatcher
import com.spotify.clone.core.lyrics.LyricsMatcher.Candidate
import com.spotify.clone.core.lyrics.LyricsSyncEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsMatcherUnitTest {

    private fun eval(title: String, artist: String, durMs: Long, c: Candidate) =
        LyricsMatcher.evaluate(title, artist, durMs, c)

    @Test
    fun `exact title artist and duration is accepted as EXACT`() {
        val r = eval("Test Anthem", "The Placeholders", 200_000L, Candidate("Test Anthem", "The Placeholders", 201.0, true))
        assertTrue(r.accepted)
        assertEquals(LyricsConfidence.EXACT, r.confidence)
    }

    @Test
    fun `duration within 5 s is APPROX and beyond is rejected`() {
        val near = eval("Test Anthem", "The Placeholders", 200_000L, Candidate("Test Anthem", "The Placeholders", 204.0, true))
        assertTrue(near.accepted)
        assertEquals(LyricsConfidence.APPROX, near.confidence)
        val far = eval("Test Anthem", "The Placeholders", 200_000L, Candidate("Test Anthem", "The Placeholders", 208.0, true))
        assertFalse(far.accepted)
    }

    @Test
    fun `different song same artist is rejected even with matching duration and synced lyrics`() {
        assertFalse(eval("Test Anthem", "The Placeholders", 200_000L, Candidate("Other Melody", "The Placeholders", 200.0, true)).accepted)
    }

    @Test
    fun `same title different artist is rejected`() {
        assertFalse(eval("Test Anthem", "The Placeholders", 200_000L, Candidate("Test Anthem", "Someone Else", 200.0, true)).accepted)
    }

    @Test
    fun `substring and empty-string tricks do not earn a match`() {
        assertFalse(eval("Love", "Band A", 180_000L, Candidate("Love Me Do Tonight", "Band A", 180.0, true)).accepted)
        assertFalse(eval("Test Anthem", "Band A", 180_000L, Candidate("", "Band A", 180.0, true)).accepted)
        assertFalse(eval("Test Anthem", "Band A", 180_000L, Candidate("Test Anthem", "", 180.0, true)).accepted)
        assertFalse(eval("", "Band A", 180_000L, Candidate("Test Anthem", "Band A", 180.0, true)).accepted)
    }

    @Test
    fun `live remix and instrumental versions do not match the studio track`() {
        val studio = Candidate("Test Anthem", "Band A", 200.0, true)
        assertFalse(eval("Test Anthem (Live)", "Band A", 200_000L, studio).accepted)
        assertFalse(eval("Test Anthem", "Band A", 200_000L, Candidate("Test Anthem (Remix)", "Band A", 200.0, true)).accepted)
        assertFalse(eval("Test Anthem", "Band A", 200_000L, Candidate("Test Anthem - Instrumental", "Band A", 200.0, true)).accepted)
        assertTrue(eval("Test Anthem (Live)", "Band A", 200_000L, Candidate("Test Anthem - Live", "Band A", 200.0, true)).accepted)
    }

    @Test
    fun `catalog noise and featured artists are normalised away`() {
        val r = eval(
            "Test Anthem (From \"Some Film\") [Official Audio]", "Band A, Guest B", 200_000L,
            Candidate("Test Anthem", "Guest B", 200.0, true)
        )
        assertTrue(r.accepted)
        assertTrue(eval("Test Anthem - Remastered 2011", "Band A feat. Guest B", 200_000L, Candidate("Test Anthem", "Band A", 200.0, false)).accepted)
    }

    @Test
    fun `artist names starting with feat-like letters are not split`() {
        assertEquals(listOf("feather group"), LyricsMatcher.artistNames("Feather Group"))
        assertEquals(listOf("band a", "guest b", "guest c"), LyricsMatcher.artistNames("Band A feat. Guest B & Guest C"))
        assertEquals("Band A", LyricsMatcher.primaryArtist("Band A feat. Guest B"))
    }

    @Test
    fun `unknown duration needs a near exact title and is APPROX`() {
        val ok = eval("Test Anthem", "Band A", 30_000L, Candidate("Test Anthem", "Band A", 200.0, true))
        assertTrue(ok.accepted)
        assertEquals(LyricsConfidence.APPROX, ok.confidence)
        assertFalse(eval("Test Anthem Song", "Band A", 30_000L, Candidate("Test Anthem Tune", "Band A", 200.0, true)).accepted)
    }

    @Test
    fun `selectBest returns the right candidate among look-alikes`() {
        val list = listOf(
            Candidate("Test Anthem (Live)", "Band A", 250.0, true),
            Candidate("Test Anthem", "Band B", 200.0, true),
            Candidate("Test Anthem", "Band A", 199.0, false),
            Candidate("Test Anthem", "Band A", 200.0, true)
        )
        val best = LyricsMatcher.selectBest("Test Anthem", "Band A", 200_000L, list)
        assertNotNull(best)
        assertEquals(3, best!!.first)
        assertNull(LyricsMatcher.selectBest("Unrelated", "Nobody", 100_000L, list))
    }

    @Test
    fun `non Latin titles compare without losing characters`() {
        assertTrue(eval("दिल से", "कलाकार", 200_000L, Candidate("दिल से", "कलाकार", 200.0, true)).accepted)
        assertFalse(eval("दिल से", "कलाकार", 200_000L, Candidate("दिल तक", "कलाकार", 200.0, true)).accepted)
    }

    @Test
    fun `legacy score function rejects wrong songs and prefers the right one`() {
        val good = LyricsSyncEngine.scoreCandidateMatch("Test Anthem", "Band A", 200_000L, "Test Anthem", "Band A", 200.0, true)
        val bad = LyricsSyncEngine.scoreCandidateMatch("Test Anthem", "Band A", 200_000L, "Completely Different", "Other Singer", 400.0, false)
        assertTrue(good > bad)
        assertTrue(bad < 0)
    }

    @Test
    fun `track keys separate versions and are stable`() {
        val studio = LyricsMatcher.trackKey("Test Anthem", "Band A", 200_100L)
        assertEquals(studio, LyricsMatcher.trackKey("Test Anthem (From \"Film\")", "Band A, Guest B", 200_900L))
        assertTrue(studio != LyricsMatcher.trackKey("Test Anthem (Live)", "Band A", 200_100L))
        assertTrue(studio != LyricsMatcher.trackKey("Test Anthem", "Band A", 260_000L))
    }
}

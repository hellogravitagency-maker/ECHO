package com.spotify.clone

import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.automix.CamelotClassifier
import com.spotify.clone.core.player.automix.CamelotKey
import com.spotify.clone.core.player.automix.TrackAnalyzer
import com.spotify.clone.core.player.automix.TransitionPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerChromeUnitTest {

    @Test
    fun `camelot classifier scores identical, relative, adjacent, and distant keys accurately`() {
        val cMajor = CamelotClassifier.fromPitchClass(0, isMajor = true) // 8B
        val aMinor = CamelotClassifier.fromPitchClass(9, isMajor = false) // 8A
        val gMajor = CamelotClassifier.fromPitchClass(7, isMajor = true) // 9B
        val fSharpMajor = CamelotClassifier.fromPitchClass(6, isMajor = true) // 2B

        assertEquals(CamelotKey(8, CamelotKey.Mode.B), cMajor)
        assertEquals(CamelotKey(8, CamelotKey.Mode.A), aMinor)
        assertEquals(1.0f, CamelotClassifier.compatibilityScore(cMajor, cMajor), 0.001f)
        assertTrue(CamelotClassifier.compatibilityScore(cMajor, aMinor) >= 0.9f)
        assertTrue(CamelotClassifier.compatibilityScore(cMajor, gMajor) >= 0.85f)
        assertTrue(CamelotClassifier.areHarmonicCompatible(cMajor, aMinor))
        assertFalse(CamelotClassifier.areHarmonicCompatible(cMajor, fSharpMajor))
    }

    @Test
    fun `track analyzer produces valid deterministic audio profile`() {
        val track = Track(
            id = "track_edm_1",
            title = "Midnight Horizon",
            artistName = "Echo Synth",
            albumName = "Neon Dreams",
            coverArtUrl = "",
            durationMs = 210_000L,
            mediaUri = "",
            genre = "Electronic"
        )

        val profile1 = TrackAnalyzer.analyze(track)
        val profile2 = TrackAnalyzer.analyze(track)

        assertEquals(profile1, profile2)
        assertTrue(profile1.bpm in 120f..134f)
        assertTrue(profile1.energy in 0.25f..0.95f)
        assertTrue(profile1.introEndMs < profile1.outroStartMs)
        assertTrue(profile1.outroStartMs < track.durationMs)
    }

    @Test
    fun `transition planner produces beat-aligned plan within tempo and duration bounds`() {
        val outgoing = Track(
            id = "out_1",
            title = "Sunrise",
            artistName = "Artist A",
            albumName = "Album A",
            coverArtUrl = "",
            durationMs = 200_000L,
            mediaUri = "",
            genre = "Dance"
        )
        val incoming = Track(
            id = "in_1",
            title = "Moonlight",
            artistName = "Artist B",
            albumName = "Album B",
            coverArtUrl = "",
            durationMs = 190_000L,
            mediaUri = "",
            genre = "Electronic"
        )

        val outProfile = TrackAnalyzer.analyze(outgoing)
        val inProfile = TrackAnalyzer.analyze(incoming)
        val plan = TransitionPlanner.planTransition(
            outgoing = outgoing,
            outgoingProfile = outProfile,
            incoming = incoming,
            incomingProfile = inProfile,
            maxDurationMs = 12_000L
        )

        assertEquals(outgoing.id, plan.outgoingTrackId)
        assertEquals(incoming.id, plan.incomingTrackId)
        assertTrue(plan.durationMs in 2_500L..12_000L)
        assertTrue(plan.outgoingStartMs in 0L until outgoing.durationMs)
        assertTrue(plan.tempoRatio in 0.92f..1.08f)
        assertTrue(plan.harmonicScore in 0f..1f)
        assertTrue(plan.reason.isNotBlank())
    }
}

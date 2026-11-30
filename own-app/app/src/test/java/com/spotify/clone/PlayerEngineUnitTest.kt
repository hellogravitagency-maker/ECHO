package com.spotify.clone

import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.CacheKeys
import com.spotify.clone.core.player.CrossfadeCurve
import com.spotify.clone.core.player.ListeningTracker
import com.spotify.clone.core.player.QueuePreResolver
import com.spotify.clone.core.recommendation.model.OutcomeKind
import com.spotify.clone.core.recommendation.model.TrackOutcome
import com.spotify.clone.core.signals.EndReason
import com.spotify.clone.core.signals.PlayEvent
import com.spotify.clone.core.signals.PlaySource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerEngineUnitTest {

    private fun track(id: String, durationMs: Long = 200_000L, uri: String = "") = Track(
        id = id, title = "Song $id", artistName = "Artist $id", albumName = "Album",
        coverArtUrl = "", durationMs = durationMs, mediaUri = uri
    )

    @Test
    fun `listening tracker counts heard time and emits one event per start with the right end reason`() {
        var now = 1_000_000L
        val events = mutableListOf<PlayEvent>()
        val outcomes = mutableListOf<TrackOutcome>()
        val tracker = ListeningTracker({ now }, events::add, outcomes::add)

        // Early skip: 15 s heard, a seek in between adds nothing.
        tracker.start(track("a"), PlaySource.USER, 0, shuffled = false, playing = true)
        now += 10_000
        now += 5_000
        tracker.end(EndReason.SKIPPED_EARLY)
        assertEquals(1, events.size)
        assertEquals(15_000L, events[0].listenedMs)
        assertEquals(EndReason.SKIPPED_EARLY, events[0].endReason)
        assertEquals(OutcomeKind.SKIP_EARLY, outcomes[0].kind)

        // Pause time is not listened time; 60 s heard of 200 s then a skip is a late skip.
        tracker.start(track("b"), PlaySource.AUTO_ADVANCE, 1, shuffled = false, playing = true)
        now += 40_000
        tracker.setPlaying(false)
        now += 90_000
        tracker.setPlaying(true)
        now += 20_000
        tracker.end(EndReason.SKIPPED_EARLY)
        assertEquals(60_000L, events[1].listenedMs)
        assertEquals(EndReason.SKIPPED_LATE, events[1].endReason)
        assertEquals(OutcomeKind.LISTEN_PARTIAL, outcomes[1].kind)

        // Played to the end.
        tracker.start(track("c"), PlaySource.AUTO_ADVANCE, 2, shuffled = true, playing = true)
        now += 195_000
        tracker.end(EndReason.COMPLETED)
        assertEquals(OutcomeKind.COMPLETION, outcomes[2].kind)

        // A start without an explicit end closes the previous play once; a second end is a no-op.
        tracker.start(track("d"), PlaySource.USER, 0, shuffled = false, playing = true)
        tracker.start(track("e"), PlaySource.USER, 0, shuffled = false, playing = true)
        tracker.end(EndReason.USER_PAUSED_EXIT)
        tracker.end(EndReason.USER_PAUSED_EXIT)
        assertEquals(listOf("a", "b", "c", "d", "e"), events.map { it.trackId })
        assertEquals(EndReason.REPLACED, events[3].endReason)
    }

    @Test
    fun `pre resolver cancel drops pending work and update resolves only the next three`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val applied = mutableListOf<String>()
        val resolver = QueuePreResolver(
            scope = this,
            needsResolve = { it.mediaUri.isBlank() },
            resolve = { gate.await(); it.copy(mediaUri = "https://cdn/${it.id}.mp3") },
            onResolved = { applied += it.id }
        )
        val upcoming = (1..6).map { track("t$it") }

        resolver.update(upcoming)
        runCurrent()
        resolver.cancel()
        gate.complete(Unit)
        runCurrent()
        assertTrue(applied.isEmpty())

        resolver.update(upcoming)
        runCurrent()
        assertEquals(listOf("t1", "t2", "t3"), applied)
    }

    @Test
    fun `crossfade gain is equal power, fades both ends and is off when disabled or track too short`() {
        val dur = 200_000L
        val fade = 8_000L
        assertEquals(0f, CrossfadeCurve.gain(0, dur, fade), 1e-4f)
        assertEquals(1f, CrossfadeCurve.gain(100_000, dur, fade), 0f)
        assertEquals(0f, CrossfadeCurve.gain(dur, dur, fade), 1e-4f)
        // Equal power: in^2 + out^2 == 1 at the same progress.
        for (p in listOf(0.1f, 0.5f, 0.9f)) {
            val sum = CrossfadeCurve.incomingGain(p).let { it * it } + CrossfadeCurve.outgoingGain(p).let { it * it }
            assertTrue(abs(sum - 1f) < 1e-4f)
        }
        assertEquals(1f, CrossfadeCurve.gain(0, dur, 0), 0f)
        assertEquals(1f, CrossfadeCurve.gain(0, 10_000, fade), 0f)
    }

    @Test
    fun `cache key ignores the signed token but not the quality`() {
        val a = CacheKeys.forTrack("t1", "https://cdn.example/x/abc_320.mp4?auth=1")
        assertEquals(a, CacheKeys.forTrack("t1", "https://cdn.example/x/abc_320.mp4?auth=2"))
        assertNotEquals(a, CacheKeys.forTrack("t1", "https://cdn.example/x/abc_160.mp4?auth=1"))
        assertNull(CacheKeys.forTrack("t1", "file:///sdcard/Music/t1.mp3"))
    }
}

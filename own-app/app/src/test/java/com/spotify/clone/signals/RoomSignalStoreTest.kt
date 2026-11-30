package com.spotify.clone.signals

import com.spotify.clone.core.signals.ArmStats
import com.spotify.clone.core.signals.EndReason
import com.spotify.clone.core.signals.ExplicitSignal
import com.spotify.clone.core.signals.PlayEvent
import com.spotify.clone.core.signals.PlayOutcome
import com.spotify.clone.core.signals.RoomSignalStore
import com.spotify.clone.core.signals.ShelfImpression
import com.spotify.clone.core.signals.ShelfOutcome
import com.spotify.clone.core.signals.SignalConfig
import com.spotify.clone.core.signals.TimeDecay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class RoomSignalStoreTest {

    private val day = TimeDecay.DAY_MS
    private val t0 = 1_700_000_000_000L

    private fun TestScope.store(db: FakeSignalDb, config: SignalConfig = SignalConfig(), now: () -> Long = { t0 }): RoomSignalStore {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return RoomSignalStore(db.daos, db.transactor, config, now, ZoneOffset.UTC, dispatcher, CoroutineScope(SupervisorJob() + dispatcher))
    }

    private fun play(
        track: String,
        at: Long,
        listened: Long = 200_000,
        end: EndReason = EndReason.COMPLETED,
        artist: String = "artist_$track",
        duration: Long = 200_000
    ) = PlayEvent(trackKey = track, artistKey = artist, startedAt = at, listenedMs = listened, durationMs = duration, endReason = end)

    @Test
    fun completionWritesEventAndAggregates() = runTest {
        val db = FakeSignalDb()
        val s = store(db)
        val outcome = s.recordPlay(play("a", t0))
        assertEquals(PlayOutcome.COMPLETE, outcome)
        assertEquals(1, db.events.rows.size)
        val row = db.events.rows.single()
        assertEquals("COMPLETE", row.outcome)
        assertEquals(1.0f, row.reward, 0f)
        val stat = db.tracks.rows.getValue("a")
        assertEquals(1, stat.plays); assertEquals(1, stat.completes); assertEquals(0, stat.skips)
        assertEquals(1, db.artists.rows.getValue("artist_a").plays)
        assertEquals(1.0, s.trackAffinity("a", t0), 1e-9)
        assertEquals(1L, s.eventRevision.value)
    }

    @Test
    fun earlySkipIsNegativeAndRaisesSkipRate() = runTest {
        val db = FakeSignalDb()
        val s = store(db)
        s.recordPlay(play("a", t0, listened = 3_000, end = EndReason.SKIPPED_EARLY))
        s.recordPlay(play("a", t0 + 60_000, listened = 4_000, end = EndReason.SKIPPED_EARLY))
        s.recordPlay(play("a", t0 + 120_000))
        val stat = s.trackStats("a", t0 + 400_000)!!
        assertEquals(3, stat.plays)
        assertEquals(2, stat.skips)
        assertEquals(2.0f / 5.0f, s.skipRate("a"), 1e-6f)
        assertEquals(0f, s.skipRate("never-played"), 0f)
        assertTrue(s.trackAffinity("a", t0 + 130_000) < 0.0)
    }

    @Test
    fun ignoredPlayDoesNotCountAsPlay() = runTest {
        val db = FakeSignalDb()
        val s = store(db)
        s.recordPlay(play("a", t0, listened = 2_000, end = EndReason.USER_PAUSED_EXIT))
        assertEquals(0, db.tracks.rows.getValue("a").plays)
        assertEquals(0.0, s.trackAffinity("a", t0), 0.0)
    }

    @Test
    fun sessionsSplitOnGapAndRepeatIsDetected() = runTest {
        val db = FakeSignalDb()
        val s = store(db)
        s.recordPlay(play("a", t0))
        val o2 = s.recordPlay(play("a", t0 + 200_000)) // immediately again after completion
        assertEquals(PlayOutcome.REPEAT, o2)
        s.recordPlay(play("b", t0 + 400_000))
        // 2 h later => new session
        s.recordPlay(play("c", t0 + 2 * 3_600_000L))
        val ids = db.events.rows.sortedBy { it.startedAt }.map { it.sessionId }
        assertEquals(ids[0], ids[1]); assertEquals(ids[1], ids[2])
        assertTrue(ids[3] != ids[0])
        val sessions = s.recentSessions(10)
        assertEquals(2, sessions.size)
        assertEquals(listOf("c"), sessions[0].trackKeys)
        assertEquals(listOf("a", "a", "b"), sessions[1].trackKeys)
        assertEquals(1, db.tracks.rows.getValue("a").repeats)
    }

    @Test
    fun repeatNeedsPreviousPlayToBeSameTrack() = runTest {
        val db = FakeSignalDb()
        val s = store(db)
        s.recordPlay(play("a", t0))
        s.recordPlay(play("b", t0 + 200_000))
        val o = s.recordPlay(play("a", t0 + 400_000))
        assertEquals(PlayOutcome.COMPLETE, o)
    }

    @Test
    fun likeUnlikeDismissAndSnooze() = runTest {
        val db = FakeSignalDb()
        val s = store(db)
        s.recordExplicit("a", "art", ExplicitSignal.LIKE, t0)
        s.recordExplicit("b", "art", ExplicitSignal.LIKE, t0 + 1000)
        assertEquals(listOf("b", "a"), s.likedTrackKeys(10))
        assertEquals(3.0, s.trackAffinity("a", t0), 1e-9)
        s.recordExplicit("a", "art", ExplicitSignal.UNLIKE, t0 + 2000)
        assertEquals(listOf("b"), s.likedTrackKeys(10))
        s.recordExplicit("z", "art", ExplicitSignal.DISMISS, t0)
        assertEquals(setOf("z"), s.snoozedTrackKeys(t0 + 29 * day))
        assertTrue(s.snoozedTrackKeys(t0 + 31 * day).isEmpty())
        assertTrue(s.trackAffinity("z", t0) < 0)
        // Artist got half of every explicit reward: 0.5*(3+3-3-3) = 0
        assertEquals(0.0, s.artistAffinity("art", t0 + 3000), 1e-6)
    }

    @Test
    fun affinityDecaysLazilyAtReadTime() = runTest {
        val db = FakeSignalDb()
        val s = store(db)
        s.recordPlay(play("a", t0))
        assertEquals(0.5, s.trackAffinity("a", t0 + 21 * day), 1e-6)
        assertEquals(0.25, s.trackAffinity("a", t0 + 42 * day), 1e-6)
        // Stored row must not change on read.
        assertEquals(1.0, db.tracks.rows.getValue("a").score, 1e-9)
    }

    @Test
    fun topArtistsAreRankedByDecayedAffinity() = runTest {
        val db = FakeSignalDb()
        val s = store(db)
        // Old burst vs recent single listen.
        repeat(5) { s.recordPlay(play("old$it", t0 + it * 1000L, artist = "old")) }
        val later = t0 + 100 * day
        s.recordPlay(play("new", later, artist = "new"))
        val top = s.topArtists(2, later + 1000)
        assertEquals("new", top[0].key)
        assertEquals(2, top.size)
    }

    @Test
    fun coPlayPairsFromPositiveNeighboursInSession() = runTest {
        val db = FakeSignalDb()
        val s = store(db)
        s.recordPlay(play("a", t0))
        s.recordPlay(play("b", t0 + 200_000))
        s.recordPlay(play("x", t0 + 400_000, listened = 2_000, end = EndReason.SKIPPED_EARLY))
        s.recordPlay(play("c", t0 + 410_000))
        val pairs = s.coPlayPairs(window = 3, minWeight = 0.4f).associate { (it.a + it.b) to it.weight }
        assertEquals(1.0f, pairs.getValue("ab"), 1e-6f)
        assertEquals(1.0f, pairs.getValue("bc"), 1e-6f)
        assertEquals(0.5f, pairs.getValue("ac"), 1e-6f)
        assertFalse(pairs.keys.any { it.contains("x") })
    }

    @Test
    fun asyncRecordingPreservesOrderAndUsesOneRowPerEvent() = runTest {
        val db = FakeSignalDb()
        val s = store(db)
        s.recordPlayAsync(play("a", t0))
        s.recordPlayAsync(play("a", t0 + 200_000)) // repeat only detectable if ordered
        s.recordPlayAsync(play("b", t0 + 400_000))
        advanceUntilIdle()
        assertEquals(3, db.events.rows.size)
        assertEquals(1, db.tracks.rows.getValue("a").repeats)
    }

    @Test
    fun pruneDropsOldRawEventsButKeepsAggregates() = runTest {
        val db = FakeSignalDb()
        val cfg = SignalConfig(eventRetentionDays = 400, maxEvents = 3)
        val s = store(db, cfg)
        val old = t0 - 500 * day
        s.recordPlay(play("old", old))
        repeat(5) { s.recordPlay(play("t$it", t0 + it * 300_000L)) }
        s.prune(t0 + 2_000_000)
        assertEquals(3, db.events.rows.size)
        assertTrue(db.events.rows.none { it.trackKey == "old" })
        assertNotNull(db.tracks.rows["old"])
    }

    @Test
    fun staleStatsAreDroppedButLikedOnesKept() = runTest {
        val db = FakeSignalDb()
        val s = store(db, now = { t0 - 800 * day })
        s.recordPlay(play("gone", t0 - 800 * day))
        s.recordExplicit("kept", "k", ExplicitSignal.LIKE, t0 - 800 * day)
        s.prune(t0)
        assertNull(db.tracks.rows["gone"])
        assertNotNull(db.tracks.rows["kept"])
    }

    @Test
    fun impressionsOutcomesAndArmStats() = runTest {
        val db = FakeSignalDb()
        val now = t0 + 2 * day
        val s = store(db, now = { now })
        val feats = floatArrayOf(0.1f, -0.5f, 2f)
        s.recordImpressions(
            listOf(
                ShelfImpression("mix:eve", "a", t0, 0, feats),
                ShelfImpression("mix:eve", "b", t0, 1, feats),
                ShelfImpression("radar", "c", t0, 0, null),
                ShelfImpression("radar", "d", now - 60_000, 1, null) // pending, inside grace window
            )
        )
        s.recordShelfOutcome("mix:eve", "a", ShelfOutcome.PLAYED, now)
        s.recordShelfOutcome("mix:eve", "a", ShelfOutcome.IGNORED, now) // no pending row left: no-op
        val arms = s.shelfArmStats(now, dailyDiscount = 0.5, lookbackDays = 30)
        val eve: ArmStats = arms.getValue("mix:eve")
        // Impressions: a (played) and b (old pending => ignored), both 2 days old => weight 0.25 each.
        assertEquals(0.5, eve.impressions, 1e-9)
        assertEquals(0.25, eve.plays, 1e-9)
        assertEquals(0.25, eve.failures, 1e-9)
        assertEquals(0.25, arms.getValue("radar").impressions, 1e-9) // fresh pending skipped
        val labeled = s.labeledImpressions(10)
        assertEquals(1, labeled.size)
        assertEquals(1f, labeled[0].label, 0f)
        assertEquals(feats.toList(), labeled[0].features.toList())
    }

    @Test
    fun modelBlobRoundTripAndSizeCap() = runTest {
        val db = FakeSignalDb()
        val s = store(db, SignalConfig(maxModelBlobBytes = 8))
        assertTrue(s.saveModelBlob("taste", 2, byteArrayOf(1, 2, 3)))
        assertFalse(s.saveModelBlob("big", 1, ByteArray(9)))
        val b = s.loadModelBlob("taste")!!
        assertEquals(2, b.version)
        assertEquals(listOf<Byte>(1, 2, 3), b.data.toList())
        assertNull(s.loadModelBlob("big"))
    }

    @Test
    fun clearAllWipesEverythingAndResetsSession() = runTest {
        val db = FakeSignalDb()
        val s = store(db)
        s.recordPlay(play("a", t0))
        s.recordImpressions(listOf(ShelfImpression("x", "a", t0)))
        s.saveModelBlob("m", 1, byteArrayOf(1))
        s.clearAll()
        assertTrue(db.events.rows.isEmpty() && db.tracks.rows.isEmpty() && db.artists.rows.isEmpty())
        assertTrue(db.impressions.rows.isEmpty() && db.blobs.rows.isEmpty())
        // First play after reset must start a fresh session and cannot be flagged as repeat.
        assertEquals(PlayOutcome.COMPLETE, s.recordPlay(play("a", t0 + 1000)))
    }

    @Test
    fun followIsStoredOnArtist() = runTest {
        val db = FakeSignalDb()
        val s = store(db)
        s.setFollowed("art", true, t0)
        assertEquals(t0, db.artists.rows.getValue("art").followedAt)
        s.setFollowed("art", false, t0 + 1)
        assertEquals(0L, db.artists.rows.getValue("art").followedAt)
    }
}

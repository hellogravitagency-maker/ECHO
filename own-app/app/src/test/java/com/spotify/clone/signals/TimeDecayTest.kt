package com.spotify.clone.signals

import com.spotify.clone.core.database.TrackStatEntity
import com.spotify.clone.core.signals.ExplicitSignal
import com.spotify.clone.core.signals.SignalAggregator
import com.spotify.clone.core.signals.SignalConfig
import com.spotify.clone.core.signals.TimeDecay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeDecayTest {

    private val noStat: TrackStatEntity? = null

    private val day = TimeDecay.DAY_MS

    @Test
    fun valueHalvesAfterOneHalfLife() {
        assertEquals(0.5, TimeDecay.decayed(1.0, 0L + 1, 1 + 21 * day, 21.0), 1e-9)
        assertEquals(0.25, TimeDecay.decayed(1.0, 1, 1 + 42 * day, 21.0), 1e-9)
        assertEquals(0.5, TimeDecay.decayed(3.0, 1, 1 + 120 * day, 120.0) / 3.0, 1e-9)
    }

    @Test
    fun noDecayForZeroOrNegativeElapsed() {
        assertEquals(1.0, TimeDecay.factor(0, 21.0), 0.0)
        assertEquals(1.0, TimeDecay.factor(-5 * day, 21.0), 0.0)
        assertEquals(2.0, TimeDecay.decayed(2.0, 1_000, 500, 21.0), 0.0)
    }

    @Test
    fun updateIsDecayThenAdd() {
        val v = TimeDecay.update(1.0, 1, 1 + 21 * day, 21.0, 1.0)
        assertEquals(1.5, v, 1e-9)
    }

    @Test
    fun decayIsSplittable() {
        // decay(a->c) == decay(decay(a->b), b->c): lazy updates must not drift.
        val direct = TimeDecay.decayed(4.0, 1, 1 + 30 * day, 21.0)
        val mid = TimeDecay.decayed(4.0, 1, 1 + 10 * day, 21.0)
        val stepped = TimeDecay.decayed(mid, 1 + 10 * day, 1 + 30 * day, 21.0)
        assertEquals(direct, stepped, 1e-9)
    }

    @Test
    fun confidenceAndSquash() {
        assertEquals(21.0, TimeDecay.confidence(1.0), 1e-9)
        assertEquals(1.0, TimeDecay.confidence(-1.0), 1e-9)
        assertTrue(TimeDecay.squash(10.0) < 1.0)
        assertTrue(TimeDecay.squash(-10.0) > -1.0)
        assertEquals(0.0, TimeDecay.squash(0.0), 0.0)
    }

    @Test
    fun likeScoreUsesLongHalfLifePlayScoreUsesShort() {
        val cfg = SignalConfig()
        val t0 = 1_000_000L
        val liked = SignalAggregator.applyExplicit(noStat, "t", ExplicitSignal.LIKE, t0, cfg)
        val queued = SignalAggregator.applyExplicit(noStat, "t", ExplicitSignal.ADD_TO_QUEUE, t0, cfg)
        val later = t0 + 120 * day
        // Like: 3.0 with 120 d half-life -> 1.5 after 120 d.
        assertEquals(1.5, SignalAggregator.affinity(liked, later, cfg), 1e-9)
        // Queue add: 0.8 with 21 d half-life -> far smaller after 120 d.
        assertTrue(SignalAggregator.affinity(queued, later, cfg) < 0.02)
    }

    @Test
    fun configurableHalfLife() {
        val cfg = SignalConfig(playHalfLifeDays = 7.0, explicitHalfLifeDays = 7.0)
        val s = SignalAggregator.applyExplicit(noStat, "t", ExplicitSignal.LIKE, 1, cfg)
        assertEquals(1.5, SignalAggregator.affinity(s, 1 + 7 * day, cfg), 1e-9)
    }
}

package com.spotify.clone.signals

import com.spotify.clone.core.signals.EndReason
import com.spotify.clone.core.signals.PlayOutcome
import com.spotify.clone.core.signals.RewardClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RewardClassifierTest {

    private val dur = 200_000L // 3:20

    private fun c(listened: Long, d: Long = dur, end: EndReason, repeat: Boolean = false) =
        RewardClassifier.classify(listened, d, end, repeat)

    @Test
    fun earlySkipBoundaryIsThirtySeconds() {
        assertEquals(PlayOutcome.SKIP_EARLY, c(29_999, end = EndReason.SKIPPED_EARLY))
        assertEquals(PlayOutcome.PARTIAL, c(30_000, end = EndReason.SKIPPED_LATE))
        assertEquals(PlayOutcome.SKIP_EARLY, c(0, end = EndReason.SKIPPED_LATE))
    }

    @Test
    fun shortTrackUsesTenPercent() {
        // 40 s track: early threshold is 4 s.
        assertEquals(PlayOutcome.SKIP_EARLY, c(3_999, d = 40_000, end = EndReason.SKIPPED_EARLY))
        assertEquals(PlayOutcome.PARTIAL, c(4_000, d = 40_000, end = EndReason.SKIPPED_EARLY))
        assertEquals(4_000L, RewardClassifier.earlySkipThresholdMs(40_000))
        assertEquals(30_000L, RewardClassifier.earlySkipThresholdMs(60_000))
        assertEquals(30_000L, RewardClassifier.earlySkipThresholdMs(0))
    }

    @Test
    fun shortListenWithoutUserSkipIsNotNegative() {
        assertEquals(PlayOutcome.IGNORED, c(5_000, end = EndReason.USER_PAUSED_EXIT))
        assertEquals(PlayOutcome.IGNORED, c(5_000, end = EndReason.REPLACED))
        assertEquals(PlayOutcome.IGNORED, c(5_000, end = EndReason.COMPLETED))
    }

    @Test
    fun errorNeverProducesSignal() {
        assertEquals(PlayOutcome.IGNORED, c(190_000, end = EndReason.ERROR))
        assertEquals(PlayOutcome.IGNORED, c(1_000, end = EndReason.ERROR))
        assertFalse(RewardClassifier.isCompletion(190_000, dur, EndReason.ERROR))
    }

    @Test
    fun partialGoodAndCompleteBoundaries() {
        assertEquals(PlayOutcome.PARTIAL, c(99_999, end = EndReason.SKIPPED_LATE)) // < 50%
        assertEquals(PlayOutcome.GOOD, c(100_000, end = EndReason.SKIPPED_LATE)) // = 50%
        assertEquals(PlayOutcome.GOOD, c(169_999, end = EndReason.SKIPPED_LATE)) // < 85%, outside last 15 s
        assertEquals(PlayOutcome.COMPLETE, c(170_000, end = EndReason.COMPLETED)) // = 85%
        assertEquals(PlayOutcome.COMPLETE, c(200_000, end = EndReason.COMPLETED))
    }

    @Test
    fun withinLastFifteenSecondsCompletesOnlyAfterHalf() {
        // 80 s track: 85% = 68 s, but the last 15 s rule (>= 65 s) completes earlier.
        assertEquals(PlayOutcome.GOOD, c(64_999, d = 80_000, end = EndReason.SKIPPED_LATE))
        assertEquals(PlayOutcome.COMPLETE, c(65_000, d = 80_000, end = EndReason.SKIPPED_LATE))
        // 20 s track skipped at 5 s (25%): within last 15 s but under half, must not complete.
        assertFalse(RewardClassifier.isCompletion(5_000, 20_000, EndReason.SKIPPED_LATE))
    }

    @Test
    fun repeatUpgradesGoodAndCompleteOnly() {
        assertEquals(PlayOutcome.REPEAT, c(200_000, end = EndReason.COMPLETED, repeat = true))
        assertEquals(PlayOutcome.REPEAT, c(120_000, end = EndReason.SKIPPED_LATE, repeat = true))
        assertEquals(PlayOutcome.SKIP_EARLY, c(5_000, end = EndReason.SKIPPED_EARLY, repeat = true))
        assertEquals(PlayOutcome.PARTIAL, c(40_000, end = EndReason.SKIPPED_LATE, repeat = true))
    }

    @Test
    fun unknownDurationDoesNotInventRatio() {
        assertEquals(PlayOutcome.COMPLETE, c(180_000, d = 0, end = EndReason.COMPLETED))
        assertEquals(PlayOutcome.PARTIAL, c(180_000, d = 0, end = EndReason.SKIPPED_LATE))
        assertEquals(PlayOutcome.SKIP_EARLY, c(10_000, d = 0, end = EndReason.SKIPPED_EARLY))
        assertFalse(RewardClassifier.isCompletion(10_000, 0, EndReason.COMPLETED))
    }

    @Test
    fun negativeListenedTimeIsClamped() {
        assertEquals(PlayOutcome.SKIP_EARLY, c(-5, end = EndReason.SKIPPED_EARLY))
    }

    @Test
    fun rewardsMatchAuditTable() {
        assertEquals(-1.0f, PlayOutcome.SKIP_EARLY.reward, 0f)
        assertEquals(0.1f, PlayOutcome.PARTIAL.reward, 0f)
        assertEquals(0.6f, PlayOutcome.GOOD.reward, 0f)
        assertEquals(1.0f, PlayOutcome.COMPLETE.reward, 0f)
        assertEquals(1.5f, PlayOutcome.REPEAT.reward, 0f)
        assertTrue(PlayOutcome.IGNORED.reward == 0f)
    }
}

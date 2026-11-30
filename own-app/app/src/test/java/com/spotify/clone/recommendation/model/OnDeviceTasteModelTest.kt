package com.spotify.clone.recommendation.model

import com.spotify.clone.core.recommendation.model.DayPart
import com.spotify.clone.core.recommendation.model.OnDeviceTasteModel
import com.spotify.clone.core.recommendation.model.OutcomeKind
import com.spotify.clone.core.recommendation.model.RankContext
import com.spotify.clone.core.recommendation.model.RankRequest
import com.spotify.clone.core.recommendation.model.TrackOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnDeviceTasteModelTest {
    private val t0 = 1_750_000_000_000L
    private val genres = listOf("Melodies", "Hip-Hop", "Rock", "Lo-Fi", "Electronic", "Global Pop")

    private fun pool(n: Int) = (0 until n).map {
        testTrack("c$it", title = "Song $it", artist = "Artist ${it % 40}", genre = genres[it % genres.size], year = "${2015 + it % 10}")
    }

    @Test
    fun learnsFromOutcomesAndSkips() {
        val m = OnDeviceTasteModel(autoTrainAls = false)
        val liked = testTrack("l", artist = "Loved", genre = "Melodies")
        val skipped = testTrack("s", artist = "Hated", genre = "Rock")
        repeat(3) { m.recordOutcome(TrackOutcome(liked, OutcomeKind.LIKE, t0)) }
        repeat(3) { m.recordOutcome(TrackOutcome(skipped, OutcomeKind.SKIP_EARLY, t0)) }
        assertTrue(m.artistAffinity("Loved", t0) > 0.5f)
        assertEquals(0f, m.artistAffinity("Hated", t0), 0f)
        assertTrue(m.artistAffinity("Loved", t0 + 100L * 86_400_000L) < m.artistAffinity("Loved", t0))
        val cands = listOf(testTrack("x1", artist = "Loved", genre = "Melodies"), testTrack("x2", artist = "Hated", genre = "Rock"))
        val ranked = m.rankSync(RankRequest(cands, RankContext(nowMs = t0), limit = 2))
        assertEquals("x1", ranked[0].track.id)
    }

    @Test
    fun sessionPlaysBuildGraphEdge() {
        val m = OnDeviceTasteModel(autoTrainAls = false)
        val a = testTrack("a", artist = "A", genre = "Rock"); val b = testTrack("b", artist = "B", genre = "Melodies")
        val before = m.coOccurrenceBoost(b, listOf(a))
        m.recordOutcome(TrackOutcome(a, OutcomeKind.PLAY_START, t0))
        m.recordOutcome(TrackOutcome(b, OutcomeKind.COMPLETION, t0 + 30_000L))
        assertTrue(m.coOccurrenceBoost(b, listOf(a)) > before)
    }

    @Test
    fun impressionsTrainRankerAndShelfLogsThem() {
        val m = OnDeviceTasteModel(autoTrainAls = false)
        val cands = pool(30)
        m.rankSync(RankRequest(cands, RankContext(nowMs = t0), limit = 10, shelfId = "s"))
        m.recordOutcome(TrackOutcome(cands[0], OutcomeKind.COMPLETION, t0 + 1000L))
        assertTrue(m.ranker.state.steps >= 1)
        // ignored impressions become weak negatives after 6 h
        val steps = m.ranker.state.steps
        m.recordOutcome(TrackOutcome(cands[1], OutcomeKind.LIKE, t0 + 7 * 3_600_000L))
        assertTrue(m.ranker.state.steps > steps + 1)
    }

    @Test
    fun rank500IsFastAndDeterministicWithSeed() {
        val m = OnDeviceTasteModel(autoTrainAls = false)
        val cands = pool(500)
        for (i in 0 until 60) m.recordOutcome(TrackOutcome(cands[i], OutcomeKind.COMPLETION, t0 + i * 60_000L))
        val ctx = RankContext(cands.take(5), cands.drop(5).take(5), DayPart.EVENING, t0 + 7_200_000L, seed = 99L)
        val req = RankRequest(cands, ctx, limit = 500)
        val cold = System.nanoTime().let { m.rankSync(req); (System.nanoTime() - it) / 1e6 }
        var warm = Double.MAX_VALUE
        repeat(5) { val s = System.nanoTime(); m.rankSync(req); warm = minOf(warm, (System.nanoTime() - s) / 1e6) }
        println("rank 500: cold=$cold ms warm=$warm ms")
        assertTrue("warm $warm ms", warm < 250)
        assertEquals(m.rankSync(req).map { it.track.id }, m.rankSync(req).map { it.track.id })
        assertEquals(500, m.rankSync(req).size)
    }

    @Test
    fun alsTrainsFromSessionsAndMixesCluster() {
        val m = OnDeviceTasteModel(autoTrainAls = false)
        val cands = pool(60)
        for (s in 0 until 12) {
            for (j in 0 until 5) m.recordOutcome(TrackOutcome(cands[(s % 2) * 30 + (s * 3 + j) % 30], OutcomeKind.COMPLETION, t0 + s * 3_600_000L * 2 + j * 60_000L))
        }
        assertTrue(m.trainAlsNow())
        val mixes = m.clusterForMixes(cands, cands.take(10), cands.drop(30).take(10), 3, 6, t0)
        assertTrue(mixes.isNotEmpty() && mixes.all { it.tracks.size >= 3 })
    }
}

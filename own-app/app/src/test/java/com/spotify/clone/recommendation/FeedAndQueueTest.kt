package com.spotify.clone.recommendation

import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.SmartRadioQueue
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.EchoTasteMlModel
import com.spotify.clone.core.recommendation.feed.FeedBuilders
import com.spotify.clone.core.recommendation.feed.ShelfBandit
import com.spotify.clone.core.recommendation.queue.BalancedShuffle
import com.spotify.clone.core.recommendation.queue.SmartShuffle
import com.spotify.clone.core.recommendation.text.PromptParser
import com.spotify.clone.core.signals.ArmStats
import com.spotify.clone.recommendation.model.testTrack
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import kotlin.random.Random

class FeedAndQueueTest {

    @Before
    fun reset() {
        EchoTasteMlModel.resetForTests()
        EchoRecommendationEngine.clearTasteSignals()
        FeedBuilders.resetCaches()
    }

    private fun artistTracks(artists: Int, perArtist: Int): List<Track> =
        (0 until artists).flatMap { a -> (0 until perArtist).map { j -> testTrack("a${a}_$j", artist = "Band $a") } }

    @Test
    fun balancedShuffle_spreadsArtistsAndPlacesTracksUniformly() {
        val tracks = artistTracks(artists = 5, perArtist = 4)
        val probe = "a0_0"
        val bins = IntArray(4)
        val runs = 2000
        for (seed in 0 until runs) {
            val out = BalancedShuffle.shuffleTracks(tracks, Random(seed))
            assertEquals(tracks.size, out.size)
            assertEquals(tracks.map { it.id }.toSet(), out.map { it.id }.toSet())
            for (i in 1 until out.size) {
                assertNotEquals("same artist back to back, seed $seed", out[i - 1].artistName, out[i].artistName)
            }
            bins[out.indexOfFirst { it.id == probe } * 4 / out.size]++
        }
        // each quarter of the queue gets about 25% of the placements of one track
        bins.forEach { assertTrue("bins $bins", it in (runs * 0.17).toInt()..(runs * 0.33).toInt()) }
    }

    @Test
    fun balancedShuffle_queueKeepsCurrentFirstAndPlaysUnplayedBeforePlayed() {
        val tracks = artistTracks(artists = 6, perArtist = 3)
        val played = tracks.filter { it.id.endsWith("_2") }.map { it.id }.toSet()
        val playedKeys = tracks.filter { it.id in played }.map { SmartRadioQueue.normalizedSongKey(it.title, it.artistName) }.toSet()
        repeat(50) { seed ->
            val out = BalancedShuffle.shuffleQueue(tracks, 4, playedKeys, Random(seed))
            assertEquals(tracks[4].id, out.first().id)
            assertEquals(tracks.size, out.size)
            // played tracks sit behind the unplayed ones on average (the artist-spread repair may swap a few)
            val rest = out.drop(1)
            val playedAvg = rest.indices.filter { rest[it].id in played }.average()
            val unplayedAvg = rest.indices.filter { rest[it].id !in played }.average()
            assertTrue("played $playedAvg unplayed $unplayedAvg", playedAvg > unplayedAvg + 3)
        }
    }

    @Test
    fun smartShuffle_insertsOneRecPerThreeOrFourAndNeverNextToSameArtist() {
        val base = artistTracks(artists = 8, perArtist = 3)
        val recs = (0 until 8).map { testTrack("rec$it", artist = "Band ${it % 8}") }
        repeat(100) { seed ->
            val out = SmartShuffle.insert(base, recs, Random(seed))
            val recIdx = out.indices.filter { SmartShuffle.isRecommended(out[it]) }
            assertTrue("no recs, seed $seed", recIdx.size >= 4)
            assertTrue("first rec too late", recIdx.first() <= 3)
            assertEquals(base.map { it.id }, SmartShuffle.strip(out).map { it.id })
            recIdx.forEach { i ->
                assertNotEquals(out[i].artistName, out[i - 1].artistName)
                if (i + 1 < out.size) assertNotEquals(out[i].artistName, out[i + 1].artistName)
            }
            recIdx.zipWithNext().forEach { (a, b) -> assertTrue("gap ${b - a - 1}", b - a - 1 >= 3) }
        }
    }

    @Test
    fun shelfBandit_convergesToTheShelfWithMostPlays() {
        val stats = mapOf(
            "good" to ArmStats("good", impressions = 100.0, plays = 80.0),
            "meh" to ArmStats("meh", impressions = 100.0, plays = 40.0),
            "bad" to ArmStats("bad", impressions = 100.0, plays = 10.0)
        )
        val ids = listOf("bad", "meh", "good", "pinned")
        var goodFirst = 0
        for (seed in 0L until 300L) {
            val order = ShelfBandit.order(ids, stats, seed, pinned = listOf("pinned"))
            assertEquals("pinned", order.first())
            assertEquals(ids.toSet(), order.toSet())
            if (order[1] == "good") goodFirst++
            assertEquals(order, ShelfBandit.order(ids, stats, seed, pinned = listOf("pinned"))) // seeded
        }
        assertTrue("good first only $goodFirst/300", goodFirst >= 240)
        // no data: every order shows up, nothing is starved
        val cold = (0L until 300L).map { ShelfBandit.order(listOf("x", "y", "z"), emptyMap(), it).first() }.toSet()
        assertEquals(setOf("x", "y", "z"), cold)
    }

    @Test
    fun discoverWeekly_isStableWithinAnIsoWeekAndChangesNextWeek() = runBlocking {
        val pool = artistTracks(artists = 20, perArtist = 3).mapIndexed { i, t -> t.copy(releaseYear = "${2000 + i % 25}") }
        val liked = pool.take(3)
        val wed = Instant.parse("2026-03-04T12:00:00Z").toEpochMilli()
        val fri = Instant.parse("2026-03-06T12:00:00Z").toEpochMilli()
        val nextWed = Instant.parse("2026-03-11T12:00:00Z").toEpochMilli()

        val first = FeedBuilders.discoverWeekly(EchoTasteMlModel.model, liked, emptyList(), pool, wed)!!
        // taste changed during the week, the list must not re-roll
        val later = FeedBuilders.discoverWeekly(EchoTasteMlModel.model, pool.takeLast(8), pool.subList(10, 14), pool, fri)!!
        assertEquals(first.id, later.id)
        assertEquals(first.tracks.map { it.id }, later.tracks.map { it.id })
        assertTrue(first.tracks.size >= 5)
        assertFalse("liked tracks are not new", first.tracks.any { t -> liked.any { it.id == t.id } })

        val next = FeedBuilders.discoverWeekly(EchoTasteMlModel.model, liked, emptyList(), pool, nextWed)!!
        assertNotEquals(first.id, next.id)
    }

    @Test
    fun promptParser_matchesWholeTokensAndHandlesAndOrExclusions() {
        val p = PromptParser.parse("High energy workout and gym mix without brunch or heavy rock, 2026")
        assertEquals(setOf("brunch", "rock"), p.excluded)
        assertTrue(MusicGenre.MASS_BEATS in p.genres)
        assertTrue(MusicGenre.ROCK in p.excludedGenres)
        assertFalse(MusicGenre.ROCK in p.genres)
        assertEquals(2026..2026, p.eraYears)
        assertTrue("energetic" in p.moods)

        // whole tokens: "brunch" is not "run", "popular" is not "pop", "band" does not leak "b"
        val none = PromptParser.parse("popular brunch band")
        assertTrue(none.genres.isEmpty())
        assertTrue(none.moods.isEmpty())
        assertTrue(none.excluded.isEmpty())

        val langs = PromptParser.parse("Telugu or Hindi 90s hits")
        assertEquals(setOf("te", "hi"), langs.languages)
        assertEquals(1990..1999, langs.eraYears)
        assertTrue(MusicGenre.GLOBAL_POP in langs.genres)

        val lofi = PromptParser.parse("lo-fi hip hop beats without metal")
        assertTrue(MusicGenre.LO_FI in lofi.genres && MusicGenre.HIP_HOP in lofi.genres)
        assertEquals(setOf("metal"), lofi.excluded)
    }
}

package com.spotify.clone

import com.spotify.clone.core.database.PlayEventEntity
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Track
import com.spotify.clone.signals.FakePlayEventDao
import com.spotify.clone.ui.stats.StatsPeriod
import com.spotify.clone.ui.stats.computeListeningStats
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningStatsUnitTest {

    private fun event(
        trackId: String = "t1",
        artistKey: String = "the weeknd",
        genre: String = "pop",
        startedAt: Long = 10_000L,
        listenedMs: Long = 180_000L,
    ) = PlayEventEntity(
        trackKey = trackId,
        trackId = trackId,
        artistKey = artistKey,
        albumKey = "album",
        genre = genre,
        language = "en",
        startedAt = startedAt,
        listenedMs = listenedMs,
        durationMs = 200_000L,
        startReason = "USER_TAP",
        endReason = "COMPLETE",
        outcome = "COMPLETE",
        reward = 1f,
        contextType = "HOME",
        contextId = "home",
        hourBucket = 12,
        dow = 1,
        sessionId = "s1",
        queuePosition = 0,
        wasShuffled = false,
    )

    private fun track(id: String, artist: String, durationMs: Long = 180_000L) = Track(
        id = id,
        title = "Title $id",
        artistName = artist,
        albumName = "Album",
        coverArtUrl = "",
        durationMs = durationMs,
        mediaUri = "https://example.com/$id.mp3",
    )

    @Test
    fun computeListeningStats_aggregatesRealPlayEventsAccurately() {
        val recent = listOf(track("t1", "The Weeknd"), track("t2", "Anirudh"))
        val events = listOf(
            event("t1", "the weeknd", "global_pop", startedAt = 100L, listenedMs = 180_000L),
            event("t1", "the weeknd", "global_pop", startedAt = 200L, listenedMs = 120_000L),
            event("t2", "anirudh", "tollywood", startedAt = 300L, listenedMs = 240_000L),
        )

        val stats = computeListeningStats(
            period = StatsPeriod.WEEK,
            events = events,
            anyEventsExist = true,
            recent = recent,
            liked = recent.take(1),
            playlistsCount = 4,
        )

        assertEquals(StatsPeriod.WEEK, stats.period)
        assertEquals(3, stats.totalTracksPlayed)
        assertEquals(9, stats.estimatedMinutes) // (180 + 120 + 240)s = 540s = 9 min
        assertEquals(1, stats.likedSongsCount)
        assertEquals(4, stats.playlistsCount)
        assertEquals("The Weeknd", stats.topArtists.first().name)
        assertEquals(2, stats.topArtists.first().playCount)
        assertEquals(MusicGenre.GLOBAL_POP, stats.topGenres.first().genre)
    }

    @Test
    fun computeListeningStats_emptyPeriodWithPriorHistoryReportsZeroWithoutFakeInflation() {
        val recent = listOf(track("t1", "Arijit Singh"))
        val stats = computeListeningStats(
            period = StatsPeriod.WEEK,
            events = emptyList(),
            anyEventsExist = true,
            recent = recent,
            liked = recent,
            playlistsCount = 2,
        )

        assertEquals(0, stats.totalTracksPlayed)
        assertEquals(0, stats.estimatedMinutes)
        assertTrue(stats.topArtists.isEmpty())
        assertTrue(stats.topGenres.isEmpty())
    }

    @Test
    fun computeListeningStats_noRecordedEventsYetFallsBackCleanly() {
        val recent = listOf(track("t1", "Daft Punk", durationMs = 240_000L))
        val stats = computeListeningStats(
            period = StatsPeriod.ALL_TIME,
            events = emptyList(),
            anyEventsExist = false,
            recent = recent,
            liked = emptyList(),
            playlistsCount = 1,
        )

        assertEquals(1, stats.totalTracksPlayed)
        assertEquals(4, stats.estimatedMinutes)
        assertEquals("Daft Punk", stats.topArtists.single().name)
        assertEquals(1, stats.topArtists.single().playCount)
    }

    @Test
    fun fakePlayEventDao_sinceFiltersAndOrdersNewestFirst() = runBlocking {
        val dao = FakePlayEventDao()
        dao.insert(event("old", startedAt = 1_000L))
        dao.insert(event("mid", startedAt = 5_000L))
        dao.insert(event("new", startedAt = 9_000L))

        val filtered = dao.since(5_000L)
        assertEquals(listOf("new", "mid"), filtered.map { it.trackId })
    }
}

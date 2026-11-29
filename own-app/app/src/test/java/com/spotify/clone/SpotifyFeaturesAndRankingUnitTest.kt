package com.spotify.clone

import com.spotify.clone.core.data.SearchHighlightType
import com.spotify.clone.core.data.SearchRankingEngine
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.dsp.DspPreferences
import com.spotify.clone.core.recommendation.DjPersona
import com.spotify.clone.core.recommendation.EchoAiDjEngine
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.EchoTasteMlModel
import com.spotify.clone.core.recommendation.GenreAlbumCreator
import com.spotify.clone.core.recommendation.PromptPlaylistEngine
import com.spotify.clone.core.recommendation.TasteBlendEngine
import com.spotify.clone.core.recommendation.TimeOfDayBucket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SpotifyFeaturesAndRankingUnitTest {

    @Before
    fun setup() {
        EchoTasteMlModel.resetForTests()
        EchoRecommendationEngine.clearTasteSignals()
    }

    private fun track(
        id: String,
        title: String,
        artist: String,
        album: String = "Single",
        genre: String = "",
        year: String = "",
        playCount: Long = 0L,
        isFav: Boolean = false
    ) = Track(
        id = id,
        title = title,
        artistName = artist,
        albumName = album,
        coverArtUrl = "https://cdn.example.com/$id.jpg",
        durationMs = 205_000L,
        mediaUri = "https://cdn.example.com/$id.mp3",
        genre = genre,
        isFavorite = isFav,
        releaseYear = year,
        playCountHint = playCount
    )

    @Test
    fun searchRanking_shortQueryAnd2026MovieBoostsTopNewRelease() {
        val om2026 = track(
            id = "om_2026",
            title = "Om Namo Title Track",
            artist = "Anirudh Ravichander",
            album = "Om (Original Motion Picture Soundtrack)",
            year = "2026",
            playCount = 2_500_000L
        )
        val unrelatedOlder = track(
            id = "old_1",
            title = "Moment In Time",
            artist = "Classic Act",
            album = "Archive 2011",
            year = "2011",
            playCount = 1_200L
        )

        val hits = SearchRankingEngine.rankTracksDetailed(
            query = "om",
            tracks = listOf(unrelatedOlder, om2026),
            recentQueries = emptyList()
        )
        assertTrue(hits.isNotEmpty())
        assertEquals("om_2026", hits.first().track.id)
        assertEquals(SearchHighlightType.BEST_MATCH, hits.first().highlightType)

        val queries = SearchRankingEngine.buildRelatedQueries("om", hits.map { it.track }, emptyList())
        assertTrue(queries.isNotEmpty())
    }

    @Test
    fun searchRanking_relatedMixes_generatesArtistAndGenreRadio() {
        val seed = track(
            id = "t1",
            title = "Devara Anthem",
            artist = "Anirudh Ravichander",
            album = "Devara OST",
            genre = "Telugu",
            year = "2024"
        )
        val partner1 = track("t2", "Fear Song", "Anirudh Ravichander", "Devara OST", genre = "Telugu")
        val partner2 = track("t3", "Chuttamalle", "Anirudh Ravichander", "Devara OST", genre = "Telugu")
        val partner3 = track("t4", "Ayudha Pooja", "Anirudh Ravichander", "Devara OST", genre = "Telugu")
        val pool = listOf(seed, partner1, partner2, partner3)
        val hits = SearchRankingEngine.rankTracksDetailed("Devara", pool)

        val mixes = SearchRankingEngine.buildRelatedMixes("Devara", hits.map { it.track }, pool)
        assertTrue(mixes.isNotEmpty())
        assertTrue(mixes.any { it.playlist.tracks.size >= 3 })
    }

    @Test
    fun promptPlaylist_parsesExclusionsAndYearAndHarmonizes() {
        val rockTrack = track("r1", "Heavy Metal Storm", "Iron Band", genre = "Rock", year = "2022")
        val chill2026 = track("c1", "Midnight Neon Study", "Lofi Girl", genre = "Lo-Fi", year = "2026")
        val chill2 = track("c2", "Rainy Acoustic Breeze", "Prateek Kuhad", genre = "Acoustic", year = "2026")
        val chill3 = track("c3", "Moonlight Piano Drift", "Yiruma", genre = "Lo-Fi", year = "2025")

        val (plan, tracks) = PromptPlaylistEngine.buildPromptedPlaylist(
            prompt = "2026 chill lofi without metal",
            candidatePool = listOf(rockTrack, chill2026, chill2, chill3),
            favorites = listOf(chill2026),
            recentlyPlayed = listOf(chill2),
            limit = 10,
            harmonizeOrder = true
        )

        assertEquals("2026", plan.detectedYear)
        assertTrue("metal" in plan.excludedTerms)
        assertFalse(tracks.any { it.id == "r1" })
        assertTrue(tracks.any { it.id == "c1" })
    }

    @Test
    fun recommendationEngine_albumsFeaturingLikesAndDaylistAndSnooze() {
        val fav1 = track("f1", "Chuttamalle", "Shilpa Rao", album = "Devara Part 1", isFav = true)
        val a2 = track("f2", "Fear Song", "Anirudh Ravichander", album = "Devara Part 1")
        val unrelated = track("u1", "Random Track", "Nobody", album = "Unknown Album")
        val album1 = Playlist(
            id = "alb_devara",
            name = "Devara Part 1",
            description = "Devara OST",
            coverArtUrl = "https://cdn.example.com/devara.jpg",
            ownerName = "NTR",
            tracks = listOf(fav1, a2)
        )

        val albumsShelf = EchoRecommendationEngine.generateAlbumsFeaturingLikes(
            favorites = listOf(fav1),
            recentlyPlayed = emptyList(),
            catalogPool = listOf(fav1, a2, unrelated),
            existingAlbums = listOf(album1),
            limit = 5
        )
        assertTrue(albumsShelf.any { it.playlist.name.contains("Devara", ignoreCase = true) })

        val daylist = EchoRecommendationEngine.generateDaylistPlaylist(
            recentlyPlayed = listOf(fav1),
            favorites = listOf(fav1),
            catalogPool = listOf(fav1, a2, unrelated),
            timeBucket = TimeOfDayBucket.NIGHT,
            dailySeed = 20261129L
        )
        assertNotNull(daylist)
        assertTrue(daylist!!.tracks.isNotEmpty())

        EchoRecommendationEngine.dismissRecommendation(unrelated)
        assertTrue(EchoRecommendationEngine.isDismissed(unrelated))
    }

    @Test
    fun harmonizeAndSmartShuffleAndTasteBlendAndAiDj_workCohesively() {
        val pool = listOf(
            track("1", "Calm Whisper", "Artist A", genre = "Lo-Fi"),
            track("2", "Turbo Sprint Bass", "Artist B", genre = "EDM", year = "2026"),
            track("3", "Evening Guitar", "Artist C", genre = "Acoustic"),
            track("4", "Stadium Rave", "Artist D", genre = "EDM", year = "2026")
        )

        val (harmonized, flowScore) = EchoRecommendationEngine.harmonizeTracks(pool)
        assertEquals(4, harmonized.size)
        assertTrue(flowScore in 0f..1f)

        val smartQueue = EchoRecommendationEngine.buildSmartShuffleQueue(
            queue = pool.take(2),
            currentIndex = 0,
            catalogPool = pool,
            favorites = listOf(pool.first()),
            recentlyPlayed = listOf(pool[1])
        )
        assertTrue(smartQueue.size >= 2)
        assertEquals("1", smartQueue.first().id)

        val code = TasteBlendEngine.exportUserTasteCode(listOf(pool[1]), listOf(pool[3]))
        assertTrue(code.startsWith("echo://blend/"))
        val parsed = TasteBlendEngine.parseTasteCode(code)
        assertNotNull(parsed)

        val blend = TasteBlendEngine.computeBlend(
            partnerName = TasteBlendEngine.partnerPresets.first().name,
            partnerVector = TasteBlendEngine.partnerPresets.first().tasteVector,
            favorites = listOf(pool[0]),
            recentlyPlayed = listOf(pool[2]),
            catalogPool = pool
        )
        assertTrue(blend.matchPercent in 32..99)
        assertTrue(blend.blendedPlaylist.tracks.isNotEmpty())

        val segments = EchoAiDjEngine.buildDjSession(
            persona = DjPersona.ANANYA,
            userName = "Alex",
            favorites = listOf(pool[0]),
            recentlyPlayed = listOf(pool[1]),
            catalogPool = pool,
            customPrompt = "Play 2026 workout EDM"
        )
        assertTrue(segments.isNotEmpty())
        assertTrue(segments.any { it.tracks.isNotEmpty() })
    }

    @Test
    fun dspPreferences_karaokeVocalVolumeClampsSafely() {
        DspPreferences.setKaraokeVocalVolume(0.25f)
        assertEquals(0.25f, DspPreferences.karaokeVocalVolume.value, 0.001f)

        DspPreferences.setKaraokeVocalVolume(-1.0f)
        assertEquals(0f, DspPreferences.karaokeVocalVolume.value, 0.001f)

        DspPreferences.setKaraokeVocalVolume(1.5f)
        assertEquals(1f, DspPreferences.karaokeVocalVolume.value, 0.001f)
    }

    @Test
    fun genreAlbumCreator_detectsPlayedGenreAndPacksMaxSameGenreSongs() {
        val played1 = track("p1", "Fear Song", "Anirudh Ravichander", album = "Devara", genre = "Telugu")
        val played2 = track("p2", "Chuttamalle", "Shilpa Rao", album = "Devara", genre = "Telugu")
        val edmPool = (1..10).map { idx ->
            track("e$idx", "EDM Beat $idx", "DJ Nova $idx", album = "Club Mix", genre = "Electronic")
        }
        val teluguPool = (1..18).map { idx ->
            track("t$idx", "Telugu Song $idx", "Anirudh Ravichander", album = "Tollywood Hits", genre = "Telugu")
        }

        val detected = GenreAlbumCreator.detectPlayedSongsGenre(
            currentTrack = played1,
            recentlyPlayed = listOf(played1, played2)
        )
        assertEquals(MusicGenre.TOL_TELUGU, detected)

        val result = GenreAlbumCreator.buildMaxGenreAlbum(
            targetGenre = detected,
            albumName = "",
            candidatePool = edmPool + teluguPool + listOf(played1, played2),
            seedTracks = listOf(played1, played2),
            maxTracks = 50
        )

        assertEquals(MusicGenre.TOL_TELUGU, result.targetGenre)
        assertEquals(20, result.addedCount)
        assertTrue(result.album.id.startsWith("album_custom_genre_"))
        assertTrue(result.album.tracks.all { it.genre.equals(MusicGenre.TOL_TELUGU.shortLabel, ignoreCase = true) })
        assertEquals("suggested_by_genre_album", result.formatAttributes["format_type"])
    }
}

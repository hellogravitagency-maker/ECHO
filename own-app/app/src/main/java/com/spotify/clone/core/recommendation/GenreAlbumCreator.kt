package com.spotify.clone.core.recommendation

import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.SmartRadioQueue
import com.spotify.clone.core.recommendation.model.ArtistSpread
import com.spotify.clone.core.recommendation.model.TrackKey
import java.util.Calendar
import java.util.Locale

data class GenreAlbumBuildResult(
    val album: Playlist,
    val targetGenre: MusicGenre,
    val addedCount: Int,
    val formatAttributes: Map<String, String>
)

/**
 * Genre Songs Album Creator modeled after Spotify's reverse-engineered:
 * - AssistedCuration RecommendationsProto$CurationRecommendationsRequest (SUGGESTED_BY_GENRE)
 * - AssistedCuration PlaylistExtender (sessionId + skip_item_uris + previous_rec_uris)
 * - ExtendedMetadata FormatListAttributes
 *
 * Automatically detects the dominant genre of played/liked songs and packs the created album
 * with the maximum number of non-duplicate same-genre tracks, ordered by score with artists spread.
 */
object GenreAlbumCreator {

    const val DEFAULT_MAX_ALBUM_SONGS = 100

    /**
     * Infers the active listener genre from [currentTrack], [recentlyPlayed], and [favorites]
     * so newly created genre albums follow the played songs' exact musical genre.
     */
    fun detectPlayedSongsGenre(
        currentTrack: Track? = null,
        recentlyPlayed: List<Track> = emptyList(),
        favorites: List<Track> = emptyList(),
        fallbackGenre: MusicGenre = MusicGenre.GLOBAL_POP
    ): MusicGenre {
        if (currentTrack != null) {
            val currentInferred = MusicGenre.inferGenre(currentTrack)
            val explicitOrMatched = currentTrack.genre.isNotBlank() &&
                !currentTrack.genre.equals("All", ignoreCase = true)
            if (explicitOrMatched && currentInferred != MusicGenre.ALL) {
                return currentInferred
            }
            if (currentInferred != MusicGenre.ALL && currentInferred != MusicGenre.GLOBAL_POP) {
                return currentInferred
            }
        }

        val counts = mutableMapOf<MusicGenre, Double>()
        recentlyPlayed.forEachIndexed { idx, tr ->
            val g = MusicGenre.inferGenre(tr)
            if (g != MusicGenre.ALL) {
                val recencyWeight = (1.0 - idx * 0.04).coerceAtLeast(0.35)
                val popDiscount = if (g == MusicGenre.GLOBAL_POP && tr.genre.isBlank()) 0.55 else 1.0
                counts[g] = (counts[g] ?: 0.0) + recencyWeight * popDiscount
            }
        }
        favorites.forEach { tr ->
            val g = MusicGenre.inferGenre(tr)
            if (g != MusicGenre.ALL) {
                val popDiscount = if (g == MusicGenre.GLOBAL_POP && tr.genre.isBlank()) 0.55 else 1.0
                counts[g] = (counts[g] ?: 0.0) + 0.75 * popDiscount
            }
        }
        currentTrack?.let {
            val g = MusicGenre.inferGenre(it)
            if (g != MusicGenre.ALL) {
                counts[g] = (counts[g] ?: 0.0) + 1.5
            }
        }

        return counts.maxByOrNull { it.value }?.key
            ?: currentTrack?.let { MusicGenre.inferGenre(it).takeIf { g -> g != MusicGenre.ALL } }
            ?: fallbackGenre
    }

    /**
     * Builds up to [maxTracks] unique same-genre tracks following Spotify's PlaylistExtender
     * (`skip_item_uris` + `previous_rec_uris` + `SuggestedByGenre`) and taste similarity.
     */
    fun buildMaxGenreTracks(
        targetGenre: MusicGenre,
        candidatePool: List<Track>,
        seedTracks: List<Track> = emptyList(),
        favorites: List<Track> = emptyList(),
        recentlyPlayed: List<Track> = emptyList(),
        skipSongKeys: Set<String> = emptySet(),
        maxTracks: Int = DEFAULT_MAX_ALBUM_SONGS,
        @Suppress("UNUSED_PARAMETER") harmonizeOrder: Boolean = true
    ): List<Track> {
        val targetCap = maxTracks.coerceIn(12, 200)
        val effectiveGenre = if (targetGenre == MusicGenre.ALL) {
            detectPlayedSongsGenre(
                currentTrack = seedTracks.firstOrNull(),
                recentlyPlayed = recentlyPlayed,
                favorites = favorites
            )
        } else {
            targetGenre
        }

        val seedArtists = (seedTracks + recentlyPlayed.take(6))
            .map { EchoRecommendationEngine.primaryArtistOf(it.artistName).lowercase(Locale.ROOT) }
            .filter { it.isNotBlank() }
            .toSet()
        val favIds = favorites.mapTo(HashSet()) { it.id }
        val thisYear = Calendar.getInstance().get(Calendar.YEAR).toString()

        val neighbors = effectiveGenre.neighborGenres().toSet()
        val eligiblePool = candidatePool.filter {
            !EchoRecommendationEngine.isDismissed(it) && !EchoRecommendationEngine.isJunkTitle(it.title)
        }
        val genreMatchingPool = eligiblePool.filter { tr ->
            effectiveGenre == MusicGenre.ALL ||
                effectiveGenre.matchesTrack(tr) ||
                MusicGenre.inferGenre(tr) == effectiveGenre
        }
        val rankingInput = if (genreMatchingPool.size >= targetCap || effectiveGenre == MusicGenre.ALL) {
            genreMatchingPool.take(500)
        } else {
            val neighborMatches = eligiblePool.filter { MusicGenre.inferGenre(it) in neighbors }
            (genreMatchingPool + neighborMatches).distinctBy { it.id }.take(500)
        }

        // Rank filtered genre candidates so unranked overflow tracks cannot invert scores
        val mlRanks = EchoTasteMlModel.rankCandidatesWithMl(
            candidates = rankingInput,
            favorites = favorites,
            recentlyPlayed = recentlyPlayed,
            limit = rankingInput.size.coerceAtLeast(1)
        ).associateBy { SmartRadioQueue.normalizedSongKey(it.track.title, it.track.artistName) }

        fun scoreAndDedup(filterFn: (Track) -> Boolean): List<Track> {
            val seenKeys = HashSet<String>(skipSongKeys)
            val seenIds = HashSet<String>()
            val scored = mutableListOf<Pair<Track, Double>>()

            for (candidate in eligiblePool) {
                val key = SmartRadioQueue.normalizedSongKey(candidate.title, candidate.artistName)
                if (!seenIds.add(candidate.id) || !seenKeys.add(key)) continue
                if (!filterFn(candidate)) continue

                val candArtist = EchoRecommendationEngine.primaryArtistOf(candidate.artistName)
                    .lowercase(Locale.ROOT)
                val inferred = MusicGenre.inferGenre(candidate)
                val exactMatch = effectiveGenre.matchesTrack(candidate) || inferred == effectiveGenre
                var score = (mlRanks[key]?.totalScore ?: 0.0) * 35.0
                if (exactMatch) score += 45.0
                if (candArtist in seedArtists) score += 18.0
                if (candidate.id in favIds) score += 10.0
                if (candidate.releaseYear == thisYear) score += 8.0
                if (candidate.coverArtUrl.isNotBlank()) score += 4.0

                scored += candidate to score
            }

            return scored
                .sortedByDescending { it.second }
                .map { it.first }
        }

        // 1. Strict same-genre fill up to targetCap
        val strictTracks = scoreAndDedup { tr ->
            effectiveGenre == MusicGenre.ALL ||
                effectiveGenre.matchesTrack(tr) ||
                MusicGenre.inferGenre(tr) == effectiveGenre
        }

        val combined = if (strictTracks.size >= targetCap || effectiveGenre == MusicGenre.ALL) {
            strictTracks.take(targetCap)
        } else {
            // 2. Extend remaining capacity with neighbor genres (PlaylistExtender widening)
            val strictKeys = strictTracks.mapTo(HashSet()) {
                SmartRadioQueue.normalizedSongKey(it.title, it.artistName)
            }
            val neighborTracks = candidatePool
                .asSequence()
                .filter { tr ->
                    val key = SmartRadioQueue.normalizedSongKey(tr.title, tr.artistName)
                    key !in strictKeys && key !in skipSongKeys &&
                        !EchoRecommendationEngine.isDismissed(tr) &&
                        !EchoRecommendationEngine.isJunkTitle(tr.title) &&
                        MusicGenre.inferGenre(tr) in neighbors
                }
                .distinctBy { SmartRadioQueue.normalizedSongKey(it.title, it.artistName) }
                .take(targetCap - strictTracks.size)
                .toList()
            strictTracks + neighborTracks
        }

        val stamped = combined.map { tr ->
            if (tr.genre.equals(effectiveGenre.shortLabel, ignoreCase = true)) tr
            else tr.copy(genre = effectiveGenre.shortLabel)
        }

        // score order, with no artist twice in a row when avoidable (BPM/key "harmonize" is not audio based)
        val groups = HashMap<String, Int>()
        return ArtistSpread.spread(stamped) { groups.getOrPut(TrackKey.artist(it.artistName)) { groups.size } }
    }

    /**
     * Builds a persisted-ready custom Album [Playlist] packed with maximum same-genre tracks
     * and structured FormatList metadata matching Spotify's album/collection conventions.
     */
    fun buildMaxGenreAlbum(
        targetGenre: MusicGenre,
        albumName: String,
        candidatePool: List<Track>,
        seedTracks: List<Track> = emptyList(),
        favorites: List<Track> = emptyList(),
        recentlyPlayed: List<Track> = emptyList(),
        ownerName: String = "Echo Genre Studio",
        maxTracks: Int = DEFAULT_MAX_ALBUM_SONGS
    ): GenreAlbumBuildResult {
        val tracks = buildMaxGenreTracks(
            targetGenre = targetGenre,
            candidatePool = candidatePool,
            seedTracks = seedTracks,
            favorites = favorites,
            recentlyPlayed = recentlyPlayed,
            maxTracks = maxTracks,
            harmonizeOrder = true
        )

        val resolvedTitle = albumName.trim().ifBlank {
            "${targetGenre.displayName} Edition"
        }

        val rawAlbum = Playlist(
            id = "album_custom_genre_${targetGenre.id}_${System.currentTimeMillis()}",
            name = resolvedTitle,
            description = "Genre Album • ${targetGenre.shortLabel}",
            coverArtUrl = tracks.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty(),
            ownerName = ownerName,
            tracks = tracks
        )
        val alignedAlbum = EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(
            album = rawAlbum,
            reorderByFlow = false
        )

        val attributes = mapOf(
            "format_type" to "suggested_by_genre_album",
            "seed_genre" to targetGenre.id,
            "seed_genre_label" to targetGenre.displayName,
            "max_hydrated_count" to alignedAlbum.tracks.size.toString(),
            "played_seed_count" to seedTracks.size.toString()
        )

        return GenreAlbumBuildResult(
            album = alignedAlbum,
            targetGenre = targetGenre,
            addedCount = alignedAlbum.tracks.size,
            formatAttributes = attributes
        )
    }

    /**
     * Generates expanded search queries combining [targetGenre]'s catalog queries with top
     * played/liked artists in that genre to maximize song yield up to [DEFAULT_MAX_ALBUM_SONGS].
     */
    fun buildExpansionQueries(
        targetGenre: MusicGenre,
        playedTracks: List<Track> = emptyList(),
        favorites: List<Track> = emptyList()
    ): List<String> {
        val artistQueries = (playedTracks + favorites)
            .filter { tr ->
                targetGenre == MusicGenre.ALL ||
                    targetGenre.matchesTrack(tr) ||
                    MusicGenre.inferGenre(tr) == targetGenre
            }
            .mapNotNull { tr ->
                EchoRecommendationEngine.primaryArtistOf(tr.artistName)
                    .takeIf { it.length >= 2 }
                    ?.let { "$it ${targetGenre.shortLabel}" }
            }
            .distinct()
            .take(4)

        return (targetGenre.searchQueries + artistQueries + listOf("${targetGenre.shortLabel} ${Calendar.getInstance().get(Calendar.YEAR)} hits"))
            .distinct()
    }
}

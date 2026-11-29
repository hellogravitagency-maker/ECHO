package com.spotify.clone.core.data

import com.spotify.clone.core.lyrics.LyricsCatalog
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.SmartRadioQueue
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Spotify Search Entity Highlights (Entity.highlightType_ -> BEST_MATCH / NEW_RELEASE / RECENT_SEARCH)
 * plus Transcript/Lyrics match and Trending chart tags.
 */
enum class SearchHighlightType(val badgeLabel: String) {
    NONE(""),
    BEST_MATCH("BEST MATCH"),
    NEW_RELEASE("2026 RELEASE"),
    RECENT_SEARCH("RECENT"),
    LYRICS_MATCH("LYRICS MATCH"),
    TRENDING("MOST PLAYED")
}

data class RankedSearchHit(
    val track: Track,
    val score: Double,
    val highlightType: SearchHighlightType = SearchHighlightType.NONE,
    val lyricsSnippet: String? = null
)

enum class RelatedMixType(val titlePrefix: String) {
    PLAYLISTS_WITH_TRACK("Playlists featuring"),
    PLAYLISTS_WITH_ARTIST("This Is"),
    PLAYLISTS_WITH_GENRE("Genre Radio:"),
    INSTANT_MIX("Instant Mix")
}

data class RelatedSearchMix(
    val type: RelatedMixType,
    val playlist: Playlist
)

/**
 * Spotify-grade Fuzzy Search, Movie/Release-Year & Trending Ranking Engine.
 *
 * Combines:
 * 1. Exact & Prefix Title/Artist/Album/Movie Soundtrack Boosts
 * 2. Token-Overlap Coverage Scoring
 * 3. Normalized Levenshtein Edit Similarity (typo tolerance)
 * 4. Release Year (e.g. 2026) & Most Played / Trending Popularity Boost
 * 5. Personal Taste Affinity Boost
 * 6. Lyrics Transcript Search & Related Mix Recommendations (searchview/v3)
 */
object SearchRankingEngine {

    private val WHITESPACE_SPLIT_REGEX = Regex("\\s+")
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9\\s]")

    fun levenshteinDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)

        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(
                    min(curr[j - 1] + 1, prev[j] + 1),
                    prev[j - 1] + cost
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }

    fun normalizedSimilarity(a: String, b: String): Double {
        val s1 = a.trim().lowercase(Locale.ROOT)
        val s2 = b.trim().lowercase(Locale.ROOT)
        if (s1.isEmpty() || s2.isEmpty()) return 0.0
        val maxLen = max(s1.length, s2.length)
        val dist = levenshteinDistance(s1, s2)
        return (1.0 - dist.toDouble() / maxLen.toDouble()).coerceIn(0.0, 1.0)
    }

    fun scoreTrackMatch(query: String, track: Track): Double {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return 0.0

        val title = track.title.trim().lowercase(Locale.ROOT)
        val artist = track.artistName.trim().lowercase(Locale.ROOT)
        val album = track.albumName.trim().lowercase(Locale.ROOT)
        val qTokens = q.split(WHITESPACE_SPLIT_REGEX).filter { it.isNotBlank() }

        var score = 0.0

        // 1. Exact / Prefix / Substring match on title & artist
        when {
            title == q -> score += 120.0
            title.startsWith(q) -> score += 80.0
            title.contains(q) -> score += 45.0
        }
        when {
            artist == q -> score += 90.0
            artist.startsWith(q) -> score += 55.0
            artist.contains(q) -> score += 35.0
        }
        if (album.contains(q)) score += 18.0

        // 2. Token coverage across title + artist + album
        if (qTokens.isNotEmpty()) {
            val haystack = "$title $artist $album"
            val matchedTokens = qTokens.count { tok -> haystack.contains(tok) }
            score += (matchedTokens.toDouble() / qTokens.size.toDouble()) * 42.0
        }

        // 3. Fuzzy Levenshtein similarity (captures misspellings like "chutamale" -> "Chuttamalle")
        val titleSim = normalizedSimilarity(q, title)
        val artistSim = normalizedSimilarity(q, EchoRecommendationEngine.primaryArtistOf(artist))
        score += max(titleSim, artistSim) * 38.0

        // 4. Personal taste & liked boost
        score += EchoRecommendationEngine.getArtistAffinity(track.artistName) * 18.0
        if (track.isFavorite) score += 8.0
        // 5. Release freshness & Trending / Most Played popularity boost (2026 / recent drops)
        if (track.releaseYear == "2026") score += 16.0
        else if (track.releaseYear == "2025") score += 8.0
        if (track.playCountHint > 0L) {
            score += kotlin.math.ln((track.playCountHint + 1).toDouble()).coerceAtMost(14.0)
        }
        if (EchoRecommendationEngine.isJunkTitle(track.title)) score -= 25.0

        return score
    }

    fun rankTracks(query: String, tracks: List<Track>): List<Track> {
        if (query.isBlank() || tracks.size <= 1) return tracks
        return tracks
            .map { it to scoreTrackMatch(query, it) }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    fun rankTracksDetailed(
        query: String,
        tracks: List<Track>,
        recentQueries: List<String> = emptyList(),
        trendingIds: Set<String> = emptySet()
    ): List<RankedSearchHit> {
        if (query.isBlank()) return emptyList()
        val recentLower = recentQueries.map { it.trim().lowercase(Locale.ROOT) }.toSet()
        val scored = tracks
            .map { track ->
                val baseScore = scoreTrackMatch(query, track)
                val trendBoost = if (track.id in trendingIds) 12.0 else 0.0
                track to (baseScore + trendBoost)
            }
            .sortedByDescending { it.second }

        return scored.mapIndexed { idx, (track, score) ->
            val titleLower = track.title.trim().lowercase(Locale.ROOT)
            val highlight = when {
                idx == 0 && score >= 55.0 -> SearchHighlightType.BEST_MATCH
                track.releaseYear == "2026" -> SearchHighlightType.NEW_RELEASE
                track.id in trendingIds -> SearchHighlightType.TRENDING
                titleLower in recentLower -> SearchHighlightType.RECENT_SEARCH
                else -> SearchHighlightType.NONE
            }
            RankedSearchHit(track = track, score = score, highlightType = highlight)
        }
    }

    /**
     * Transcript / Lyrics Search (Spotify transcript-search-api/v1/search equivalent):
     * Matches query phrases inside LyricsCatalog & track lyrics lines and returns snippet highlights.
     */
    fun searchLyricsMatches(query: String, candidateTracks: List<Track>): List<RankedSearchHit> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.length < 2) return emptyList()
        val catalogByKey = mapOf(
            "chuttamalle" to LyricsCatalog.lyricsChuttamalle,
            "fear song" to LyricsCatalog.lyricsFearSong,
            "daavudi" to LyricsCatalog.lyricsDaavudi,
            "ayudha pooja" to LyricsCatalog.lyricsAyudhaPooja,
            "pushpa pushpa" to LyricsCatalog.lyricsPushpaPushpa
        )
        val results = mutableListOf<RankedSearchHit>()
        for (track in candidateTracks.distinctBy { it.id }) {
            val lines = track.lyrics.ifEmpty {
                val tLow = track.title.lowercase(Locale.ROOT)
                catalogByKey.entries.firstOrNull { tLow.contains(it.key) }?.value.orEmpty()
            }
            val matchedLine = lines.firstOrNull { line ->
                line.words.lowercase(Locale.ROOT).contains(q) ||
                    (line.romanized?.lowercase(Locale.ROOT)?.contains(q) == true)
            }
            if (matchedLine != null) {
                val snippet = matchedLine.romanized?.takeIf { it.isNotBlank() } ?: matchedLine.words
                results += RankedSearchHit(
                    track = track,
                    score = 72.0,
                    highlightType = SearchHighlightType.LYRICS_MATCH,
                    lyricsSnippet = "\"$snippet\""
                )
            }
        }
        return results
    }

    /**
     * Generates server-equivalent MainViewResponse.recommendations_ carousels
     * (PLAYLISTS_WITH_TRACK / PLAYLISTS_WITH_ARTIST / PLAYLISTS_WITH_GENRE / INSTANT_MIX)
     * plus RELATED_SEARCH_ITEM query chips.
     */
    fun buildRelatedMixes(
        query: String,
        tracks: List<Track>,
        catalogPool: List<Track>
    ): List<RelatedSearchMix> {
        if (tracks.isEmpty()) return emptyList()
        val topTrack = tracks.first()
        val topArtist = EchoRecommendationEngine.primaryArtistOf(topTrack.artistName)
        val topGenre = MusicGenre.inferGenre(topTrack)
        val combinedPool = (tracks + catalogPool)
            .distinctBy { SmartRadioQueue.normalizedSongKey(it.title, it.artistName) }

        val instantQueue = EchoRecommendationEngine.buildSameGenreOrderedQueue(
            seedTrack = topTrack,
            candidates = combinedPool,
            targetGenre = topGenre,
            limit = 16
        )
        val exactArtistTracks = combinedPool.filter {
            EchoRecommendationEngine.primaryArtistOf(it.artistName).equals(topArtist, ignoreCase = true) ||
                it.artistName.contains(topArtist, ignoreCase = true)
        }
        val artistGenreFill = if (exactArtistTracks.size < 15) {
            EchoRecommendationEngine.spotifyArtistInterleave(
                combinedPool.filter { MusicGenre.inferGenre(it) == topGenre }
            )
        } else emptyList()
        val artistTracks = (exactArtistTracks + artistGenreFill)
            .distinctBy { it.id }
            .take(15)
        val genreTracks = EchoRecommendationEngine.spotifyArtistInterleave(
            combinedPool.filter { MusicGenre.inferGenre(it) == topGenre }
        ).take(15)

        val usedCoverUrls = HashSet<String>()
        fun pickDistinctCover(tracks: List<Track>, preferredUrl: String? = null): String {
            val candidates = listOfNotNull(preferredUrl?.takeIf { it.isNotBlank() }) +
                tracks.mapNotNull { it.coverArtUrl.takeIf { url -> url.isNotBlank() } }
            val chosen = candidates.firstOrNull { it !in usedCoverUrls } ?: candidates.firstOrNull()
            if (chosen != null) usedCoverUrls.add(chosen)
            return chosen.orEmpty()
        }

        return buildList {
            if (instantQueue.size >= 3) {
                val instantCover = pickDistinctCover(instantQueue, topTrack.coverArtUrl)
                add(
                    RelatedSearchMix(
                        type = RelatedMixType.INSTANT_MIX,
                        playlist = Playlist(
                            id = "search_mix_instant_${topTrack.id}",
                            name = "${topTrack.title} Radio",
                            description = "Instant Mix inspired by \"$query\"",
                            coverArtUrl = instantCover,
                            ownerName = "echo Instant Mix",
                            tracks = instantQueue
                        )
                    )
                )
            }
            if (artistTracks.size >= 3 && exactArtistTracks.isNotEmpty()) {
                val slug = NON_ALNUM_REGEX.replace(topArtist.lowercase(Locale.ROOT), "_")
                val preferredArtistCover = exactArtistTracks
                    .firstOrNull { !it.coverArtUrl.isNullOrBlank() && it.coverArtUrl !in usedCoverUrls }
                    ?.coverArtUrl
                    ?: exactArtistTracks.firstOrNull { !it.coverArtUrl.isNullOrBlank() }?.coverArtUrl
                val artistCover = pickDistinctCover(artistTracks, preferredArtistCover)
                add(
                    RelatedSearchMix(
                        type = RelatedMixType.PLAYLISTS_WITH_ARTIST,
                        playlist = Playlist(
                            id = "search_mix_artist_$slug",
                            name = "This Is $topArtist",
                            description = "Essential tracks & soundtrack hits by $topArtist",
                            coverArtUrl = artistCover,
                            ownerName = "echo Artist Mix",
                            tracks = artistTracks
                        )
                    )
                )
            }
            if (genreTracks.size >= 3) {
                val genreCover = pickDistinctCover(genreTracks)
                add(
                    RelatedSearchMix(
                        type = RelatedMixType.PLAYLISTS_WITH_GENRE,
                        playlist = Playlist(
                            id = "search_mix_genre_${topGenre.id}",
                            name = "${topGenre.shortLabel} Mix",
                            description = "More ${topGenre.displayName} picks matching \"$query\"",
                            coverArtUrl = genreCover,
                            ownerName = "echo Genre Mix",
                            tracks = genreTracks
                        )
                    )
                )
            }
        }
    }

    fun buildRelatedQueries(
        query: String,
        tracks: List<Track>,
        albums: List<Playlist>
    ): List<String> {
        val q = query.trim()
        if (q.isBlank()) return emptyList()
        val topArtist = tracks.firstOrNull()?.let { EchoRecommendationEngine.primaryArtistOf(it.artistName) }
        val topAlbum = albums.firstOrNull()?.name ?: tracks.firstOrNull()?.albumName?.takeIf { !it.equals("Single", ignoreCase = true) }
        return buildList {
            add("$q 2026 movie songs")
            add("$q soundtrack ost")
            if (!topArtist.isNullOrBlank()) add("$topArtist top hits")
            if (!topAlbum.isNullOrBlank() && !topAlbum.equals(q, ignoreCase = true)) add("$topAlbum full album")
            add("$q trending remix")
        }.distinctBy { it.lowercase(Locale.ROOT) }.take(5)
    }
}

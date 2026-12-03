package com.spotify.clone.core.data

import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.SmartRadioQueue
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import java.util.Locale
import kotlin.math.ln
import kotlin.math.max

/**
 * Spotify Search Entity Highlights (Entity.highlightType_ -> BEST_MATCH / NEW_RELEASE / RECENT_SEARCH)
 * plus Transcript/Lyrics match and Trending chart tags.
 */
enum class SearchHighlightType(val badgeLabel: String) {
    NONE(""),
    BEST_MATCH("BEST MATCH"),
    NEW_RELEASE("NEW RELEASE"),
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
 * Search ranking: text match quality blended with popularity and user affinity.
 *
 *  1. Text quality (dominant): phrase exact/prefix/word-boundary boosts on title and artist, then
 *     token-level coverage across title/artist/album. Matching is case- and accent-insensitive,
 *     tolerant of romanisation drift (`Zindagi`/`Jindagi`, `Chuttamalle`/`Chutamalle`) and typos
 *     (optimal-string-alignment distance, so transpositions count as one edit).
 *  2. Popularity, favourite, freshness and personal affinity are added only in proportion to how
 *     relevant the text match is, so a popular but unrelated track can never outrank a real match.
 *  3. Lyrics transcript search and related-mix building are separate entry points below.
 *
 * Affinity comes from [affinityProvider]; the default asks [EchoRecommendationEngine] once per
 * artist per call. Pass `{ 0f }` for a pure text ranking or inject another provider.
 */
object SearchRankingEngine {

    private const val POPULARITY_CAP = 14.0
    private const val AFFINITY_WEIGHT = 18.0
    /** Text score at which popularity/affinity are applied in full. */
    private const val FULL_RELEVANCE_TEXT_SCORE = 40.0

    private val NON_ALNUM_REGEX = Regex("[^a-z0-9\\s]")

    val defaultAffinityProvider: (Track) -> Float = { track ->
        EchoRecommendationEngine.getArtistAffinity(track.artistName)
    }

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
                curr[j] = minOf(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }

    /** Case/accent-insensitive edit similarity in 0..1. */
    fun normalizedSimilarity(a: String, b: String): Double {
        val s1 = MatchText.fold(a)
        val s2 = MatchText.fold(b)
        if (s1.isEmpty() || s2.isEmpty()) return 0.0
        val maxLen = max(s1.length, s2.length)
        val dist = levenshteinDistance(s1, s2)
        return (1.0 - dist.toDouble() / maxLen.toDouble()).coerceIn(0.0, 1.0)
    }

    // --- Text quality ------------------------------------------------------------------------

    private class FoldedQuery(raw: String) {
        val text: String = MatchText.fold(raw)
        val tokens: List<String> = if (text.isEmpty()) emptyList() else text.split(' ')
    }

    private fun boundaryContains(haystack: String, needle: String): Boolean =
        " $haystack ".contains(" $needle ")

    /** 0 when the track does not match the query at all; roughly 0..220 otherwise. */
    private fun textScore(q: FoldedQuery, track: Track): Double {
        if (q.text.isEmpty()) return 0.0

        val titleFull = MatchText.fold(MatchText.decodeHtml(track.title))
        val titleCore = MatchText.fold(MatchText.coreTitle(track.title))
        val artistAll = MatchText.fold(MatchText.decodeHtml(track.artistName))
        val artistPrimary = MatchText.fold(EchoRecommendationEngine.primaryArtistOf(MatchText.decodeHtml(track.artistName)))
        val album = MatchText.fold(MatchText.decodeHtml(track.albumName))

        var score = 0.0

        // 1. Phrase boosts. Prefix without a word boundary is a typed-so-far match ("starb").
        score += when {
            titleFull == q.text || titleCore == q.text -> 120.0
            titleFull.startsWith("${q.text} ") || titleCore.startsWith("${q.text} ") -> 80.0
            titleFull.startsWith(q.text) -> 68.0
            boundaryContains(titleFull, q.text) -> 45.0
            titleFull.contains(q.text) && q.text.length >= 4 -> 20.0
            else -> 0.0
        }
        score += when {
            artistPrimary == q.text || artistAll == q.text -> 90.0
            artistPrimary.startsWith(q.text) -> 55.0
            boundaryContains(artistAll, q.text) -> 35.0
            else -> 0.0
        }
        if (boundaryContains(album, q.text)) score += 18.0

        // 2. Token coverage: each query token takes its best match across fields.
        val titleTokens = titleFull.split(' ').filter { it.isNotEmpty() }
        val artistTokens = artistAll.split(' ').filter { it.isNotEmpty() }
        val albumTokens = album.split(' ').filter { it.isNotEmpty() }
        var coverage = 0.0
        for (qt in q.tokens) {
            val best = max(
                max(tokenMatch(qt, titleTokens), tokenMatch(qt, artistTokens) * 0.85),
                tokenMatch(qt, albumTokens) * 0.4
            )
            coverage += best
        }
        score += coverage / q.tokens.size * 60.0

        // 3. Whole-string fuzzy similarity (typos across the full title or primary artist).
        val fuzzy = max(MatchText.similarity(q.text, titleCore), MatchText.similarity(q.text, artistPrimary))
        if (fuzzy >= 0.6) score += fuzzy * 30.0

        return score
    }

    /** Best 0..1 match of query token [qt] against a field's tokens. */
    private fun tokenMatch(qt: String, fieldTokens: List<String>): Double {
        var best = 0.0
        for (ft in fieldTokens) {
            val s = when {
                ft == qt -> 1.0
                qt.length >= 2 && ft.startsWith(qt) -> 0.85
                else -> MatchText.tokenSimilarity(qt, ft) * 0.9
            }
            if (s > best) best = s
            if (best >= 1.0) break
        }
        return best
    }

    private fun freshnessBoost(track: Track, currentYear: Int): Double {
        val year = track.releaseYear.toIntOrNull() ?: return 0.0
        return when (year) {
            currentYear -> 16.0
            currentYear - 1 -> 8.0
            else -> 0.0
        }
    }

    private class Scored(val track: Track, val text: Double, val score: Double)

    private fun scoreAll(
        query: String,
        tracks: List<Track>,
        affinityProvider: (Track) -> Float,
        currentYear: Int,
        trendingIds: Set<String> = emptySet()
    ): List<Scored> {
        val q = FoldedQuery(query)
        val affinityByArtist = HashMap<String, Float>()
        return tracks.map { track ->
            val text = textScore(q, track)
            val relevance = (text / FULL_RELEVANCE_TEXT_SCORE).coerceIn(0.0, 1.0)
            var extras = 0.0
            if (relevance > 0.0) {
                val artistKey = track.artistName.trim().lowercase(Locale.ROOT)
                val affinity = affinityByArtist.getOrPut(artistKey) { affinityProvider(track) }
                extras += affinity.coerceIn(0f, 1f) * AFFINITY_WEIGHT
                if (track.isFavorite) extras += 8.0
                extras += freshnessBoost(track, currentYear)
                if (track.playCountHint > 0L) extras += ln((track.playCountHint + 1).toDouble()).coerceAtMost(POPULARITY_CAP)
                if (track.id in trendingIds) extras += 12.0
            }
            var total = text + extras * relevance
            if (EchoRecommendationEngine.isJunkTitle(track.title)) total -= 25.0
            Scored(track, text, total)
        }
    }

    fun scoreTrackMatch(
        query: String,
        track: Track,
        affinityProvider: (Track) -> Float = defaultAffinityProvider,
        currentYear: Int = CatalogYear.current
    ): Double {
        if (query.isBlank()) return 0.0
        return scoreAll(query, listOf(track), affinityProvider, currentYear).first().score
    }

    fun rankTracks(
        query: String,
        tracks: List<Track>,
        affinityProvider: (Track) -> Float = defaultAffinityProvider,
        currentYear: Int = CatalogYear.current
    ): List<Track> {
        if (query.isBlank() || tracks.size <= 1) return tracks
        return scoreAll(query, tracks, affinityProvider, currentYear)
            .sortedByDescending { it.score } // stable: equal scores keep provider order
            .map { it.track }
    }

    fun rankTracksDetailed(
        query: String,
        tracks: List<Track>,
        recentQueries: List<String> = emptyList(),
        trendingIds: Set<String> = emptySet(),
        affinityProvider: (Track) -> Float = defaultAffinityProvider,
        currentYear: Int = CatalogYear.current
    ): List<RankedSearchHit> {
        if (query.isBlank()) return emptyList()
        val recentLower = recentQueries.map { MatchText.fold(it) }.toSet()
        val scored = scoreAll(query, tracks, affinityProvider, currentYear, trendingIds)
            .sortedByDescending { it.score }

        return scored.mapIndexed { idx, hit ->
            val track = hit.track
            val titleFolded = MatchText.fold(track.title)
            val relevant = hit.text > 0.0
            val highlight = when {
                idx == 0 && hit.score >= 55.0 -> SearchHighlightType.BEST_MATCH
                relevant && track.releaseYear == currentYear.toString() -> SearchHighlightType.NEW_RELEASE
                relevant && track.id in trendingIds -> SearchHighlightType.TRENDING
                titleFolded in recentLower -> SearchHighlightType.RECENT_SEARCH
                else -> SearchHighlightType.NONE
            }
            RankedSearchHit(track = track, score = hit.score, highlightType = highlight)
        }
    }

    /**
     * Transcript / Lyrics Search (Spotify transcript-search-api/v1/search equivalent):
     * matches the query phrase inside the tracks' own lyric lines (accent/case-insensitive, whole
     * words) and returns snippet highlights. No lyric text is bundled with the app.
     */
    fun searchLyricsMatches(query: String, candidateTracks: List<Track>): List<RankedSearchHit> {
        val q = MatchText.fold(query)
        if (q.length < 3) return emptyList()
        val results = mutableListOf<RankedSearchHit>()
        for (track in candidateTracks.distinctBy { it.id }) {
            val matchedLine = track.lyrics.firstOrNull { line ->
                boundaryContains(MatchText.fold(line.words), q) ||
                    (line.romanized?.let { boundaryContains(MatchText.fold(it), q) } == true)
            } ?: continue
            val snippet = matchedLine.romanized?.takeIf { it.isNotBlank() } ?: matchedLine.words
            results += RankedSearchHit(
                track = track,
                score = 72.0,
                highlightType = SearchHighlightType.LYRICS_MATCH,
                lyricsSnippet = "\"$snippet\""
            )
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
            add("$q ${CatalogYear.current} movie songs")
            add("$q soundtrack ost")
            if (!topArtist.isNullOrBlank()) add("$topArtist top hits")
            if (!topAlbum.isNullOrBlank() && !topAlbum.equals(q, ignoreCase = true)) add("$topAlbum full album")
            add("$q trending remix")
        }.distinctBy { it.lowercase(Locale.ROOT) }.take(5)
    }

    /**
     * Ranks matching artist display names across remote artist results, catalog artists,
     * sample artists, and matching tracks, prioritizing direct name matches first.
     */
    fun rankMatchingArtists(
        query: String,
        remoteArtists: List<com.spotify.clone.core.model.Artist> = emptyList(),
        tracks: List<Track> = emptyList(),
        catalogArtists: List<OnboardingArtist> = WorldOnboardingCatalog.ALL_ARTISTS,
        sampleArtists: List<com.spotify.clone.core.model.Artist> = SampleCatalog.sampleArtists,
        limit: Int = 18
    ): List<String> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return emptyList()
        val qLower = MatchText.fold(trimmed)
        val qCanon = ArtistImageResolver.canonicalKey(trimmed)
        val qCompact = qCanon.replace(" ", "")
        val qTokens = if (qLower.isEmpty()) emptyList() else qLower.split(' ').filter { it.isNotBlank() }

        data class ArtistCandidate(var displayName: String, var score: Double)
        val candidates = LinkedHashMap<String, ArtistCandidate>()

        fun consider(rawName: String, bonusScore: Double) {
            val clean = rawName.trim()
            if (clean.isBlank() || clean.equals("Unknown Artist", ignoreCase = true)) return
            val key = ArtistImageResolver.canonicalKey(clean).ifBlank { clean.lowercase(Locale.ROOT) }
            val nameLower = MatchText.fold(clean)
            val nameCanon = ArtistImageResolver.canonicalKey(clean)
            val nameCompact = nameCanon.replace(" ", "")

            var matchScore = 0.0
            if (
                nameLower == qLower ||
                (qCanon.isNotBlank() && nameCanon == qCanon) ||
                (qCompact.isNotBlank() && nameCompact == qCompact)
            ) {
                matchScore += 1200.0
            } else if (
                nameLower.startsWith(qLower) ||
                (qCanon.isNotBlank() && nameCanon.startsWith(qCanon)) ||
                (qCompact.length >= 3 && nameCompact.startsWith(qCompact))
            ) {
                matchScore += 900.0
            } else if (
                qLower.length >= 2 && (
                    nameLower.contains(qLower) ||
                        nameCanon.contains(qCanon) ||
                        (qCompact.length >= 3 && nameCompact.contains(qCompact))
                    )
            ) {
                val boundary = boundaryContains(nameLower, qLower)
                matchScore += if (boundary) 720.0 else 560.0
            } else if (qTokens.isNotEmpty()) {
                val candTokens = if (nameLower.isEmpty()) emptyList() else nameLower.split(' ').filter { it.isNotBlank() }
                val tokenHits = qTokens.count { qt ->
                    candTokens.any { ct -> ct == qt || ct.startsWith(qt) || normalizedSimilarity(qt, ct) >= 0.78 }
                }
                if (tokenHits == qTokens.size) {
                    matchScore += 620.0
                } else if (tokenHits > 0 && bonusScore > 0.0) {
                    matchScore += tokenHits * 180.0
                }
            }

            val total = matchScore + bonusScore
            if (total <= 0.0) return

            val existing = candidates[key]
            if (existing == null) {
                candidates[key] = ArtistCandidate(clean, total)
            } else {
                existing.score = max(existing.score, total)
                // Prefer full/properly cased canonical names over abbreviated tokens
                if (clean.length > existing.displayName.length && !clean.contains(",")) {
                    existing.displayName = clean
                }
            }
        }

        remoteArtists.forEachIndexed { index, art ->
            if (ArtistImageResolver.isValidPortraitUrl(art.avatarUrl)) {
                ArtistImageResolver.primeCache(art.name, art.avatarUrl)
            }
            consider(art.name, bonusScore = (280.0 - index * 14.0).coerceAtLeast(80.0))
        }

        sampleArtists.forEach { art ->
            if (ArtistImageResolver.isValidPortraitUrl(art.avatarUrl)) {
                ArtistImageResolver.primeCache(art.name, art.avatarUrl)
            }
            consider(art.name, bonusScore = 0.0)
        }

        catalogArtists.forEach { art ->
            consider(art.name, bonusScore = 0.0)
        }

        tracks.forEachIndexed { index, track ->
            val trackBonus = (220.0 - index * 8.0).coerceAtLeast(30.0)
            WorldOnboardingCatalog.extractArtistTokens(track.artistName).forEach { token ->
                consider(token, bonusScore = trackBonus)
            }
        }

        return candidates.values
            .sortedByDescending { it.score }
            .map { it.displayName }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(limit)
    }
}

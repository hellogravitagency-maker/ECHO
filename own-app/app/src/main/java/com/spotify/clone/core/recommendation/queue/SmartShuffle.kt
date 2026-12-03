package com.spotify.clone.core.recommendation.queue

import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.model.RankContext
import com.spotify.clone.core.recommendation.model.RankRequest
import com.spotify.clone.core.recommendation.model.TasteModel
import com.spotify.clone.core.recommendation.model.TrackKey
import kotlin.random.Random

/**
 * Smart Shuffle: the user's tracks, artist-spread shuffled, with recommended tracks woven in about one
 * per 3 to 4 base tracks. A recommendation never sits next to a track by the same artist. Recommended
 * tracks carry `badgeLabel == BADGE`, so the UI can show a badge and [strip] can remove them again.
 */
object SmartShuffle {
    const val BADGE = "Smart Shuffle"
    const val SHELF_ID = "smart_shuffle"

    fun isRecommended(track: Track) = track.badgeLabel == BADGE

    /** The queue without the woven-in recommendations (user switches Smart Shuffle off). */
    fun strip(queue: List<Track>): List<Track> = queue.filterNot(::isRecommended)

    /**
     * Pure weave. [base] is the already shuffled queue, `base[0]` is the playing track and stays first.
     * The first recommendation lands after at most 3 base tracks, then one per 3 or 4 (random).
     * A slot whose neighbours clash with every remaining recommendation is skipped, never forced.
     */
    fun insert(base: List<Track>, recs: List<Track>, random: Random = Random.Default): List<Track> {
        if (base.isEmpty() || recs.isEmpty()) return base
        val pending = recs.toMutableList()
        val out = ArrayList<Track>(base.size + recs.size)
        var gap = if (base.size < 3) base.size else 3
        var sinceRec = 0
        base.forEachIndexed { i, track ->
            out += track
            if (++sinceRec < gap || pending.isEmpty()) return@forEachIndexed
            val prev = TrackKey.artist(track.artistName)
            val next = base.getOrNull(i + 1)?.let { TrackKey.artist(it.artistName) }
            val pick = pending.indexOfFirst {
                val a = TrackKey.artist(it.artistName)
                a != prev && a != next
            }
            if (pick < 0) return@forEachIndexed
            out += pending.removeAt(pick).copy(badgeLabel = BADGE)
            sinceRec = 0
            gap = 3 + random.nextInt(2)
        }
        return out
    }

    /**
     * Shuffles [queue] (current track first), ranks [pool] for recommendations and weaves them in.
     * [pool] should be library and neighbour tracks; tracks already in the queue are dropped here.
     * Only the recommendations actually woven into the queue are logged as shown to [SHELF_ID].
     */
    suspend fun build(
        model: TasteModel,
        queue: List<Track>,
        currentIndex: Int,
        pool: List<Track>,
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        playedKeys: Set<String> = emptySet(),
        random: Random = Random.Default
    ): List<Track> {
        if (queue.isEmpty()) return emptyList()
        val base = BalancedShuffle.shuffleQueue(queue, currentIndex.coerceIn(0, queue.lastIndex), playedKeys, random)
        val inQueue = queue.mapTo(HashSet()) { TrackKey.of(it) }
        val candidates = pool.filter { TrackKey.of(it) !in inQueue }
        if (candidates.isEmpty()) return base
        val anchor = base.first()
        val anchorLang = WorldOnboardingCatalog.inferLanguageFromTrack(anchor)
        val langMatched = if (anchorLang.isNotBlank() && !anchorLang.equals("Global", ignoreCase = true)) {
            candidates.filter { WorldOnboardingCatalog.matchesLanguage(it, anchorLang) }.ifEmpty { candidates }
        } else {
            candidates
        }
        val anchorGenre = MusicGenre.inferGenre(anchor)
        val anchorArtists = WorldOnboardingCatalog.extractArtistTokens(anchor.artistName)
            .mapTo(HashSet()) { EchoRecommendationEngine.primaryArtistOf(it).lowercase() }
        val ctx = RankContext(
            favorites = favorites,
            recentlyPlayed = listOf(anchor) + recentlyPlayed,
            preferredLanguages = setOf(anchorLang),
            preferredGenres = if (anchorGenre != MusicGenre.ALL) setOf(anchorGenre) else emptySet(),
            preferredArtists = anchorArtists
        )
        val recs = model.rank(
            RankRequest(
                candidates = langMatched,
                context = ctx,
                limit = (base.size / 3).coerceIn(2, 12),
                shelfId = null
            )
        ).map { it.track }
        val woven = insert(base, recs, random)
        val actuallyInserted = woven.filter(::isRecommended)
        if (actuallyInserted.isNotEmpty()) {
            model.rank(
                RankRequest(
                    candidates = actuallyInserted,
                    context = ctx,
                    limit = actuallyInserted.size,
                    shelfId = SHELF_ID
                )
            )
        }
        return woven
    }
}

package com.spotify.clone.core.recommendation.queue

import com.spotify.clone.core.model.Track
import com.spotify.clone.core.recommendation.model.ExploreConfig
import com.spotify.clone.core.recommendation.model.RankContext
import com.spotify.clone.core.recommendation.model.RankRequest
import com.spotify.clone.core.recommendation.model.TasteModel
import com.spotify.clone.core.recommendation.model.TrackKey

/**
 * Session based next track for radio and autoplay (V-SKNN idea, Ludewig and Jannach 2018).
 *
 * The ranker already scores item-graph neighbours of the recent plays with position decay, similarity to
 * the last three and the user's taste, so continuation is one rank call whose anchors are the last plays.
 * Genre lock is not applied here.
 */
object SessionNextTrack {
    const val SHELF_ID = "autoplay"

    /** Autoplay appends nothing after this many tracks without user interaction (data and battery guard). */
    const val MAX_AUTOPLAY_RUN = 50

    /**
     * @param lastPlays most recent first (index 0 is the track that just played), only the first
     *        [window] are used.
     * @param pool library, search and neighbour tracks. Recent plays and [exclude] are dropped.
     * @return up to [count] tracks in play order, best first.
     */
    suspend fun next(
        model: TasteModel,
        lastPlays: List<Track>,
        pool: List<Track>,
        favorites: List<Track> = emptyList(),
        count: Int = 10,
        window: Int = 5,
        exclude: Set<String> = emptySet()
    ): List<Track> {
        val recent = lastPlays.take(window)
        val seen = recent.mapTo(HashSet(exclude)) { TrackKey.of(it) }
        val candidates = pool.filter { TrackKey.of(it) !in seen }
        if (candidates.isEmpty() || count <= 0) return emptyList()
        return model.rank(
            RankRequest(
                candidates = candidates,
                context = RankContext(favorites = favorites, recentlyPlayed = recent),
                limit = count,
                explore = ExploreConfig(strength = 0.12f, epsilon = 0.1f),
                shelfId = SHELF_ID
            )
        ).map { it.track }
    }
}

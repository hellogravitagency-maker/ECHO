package com.spotify.clone.core.recommendation.queue

import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.SmartRadioQueue
import com.spotify.clone.core.recommendation.model.ArtistSpread
import com.spotify.clone.core.recommendation.model.TrackKey
import kotlin.random.Random

/**
 * Artist-spread shuffle (Spotify Labs, "How to shuffle songs?", 2014).
 *
 * Tracks of one artist are shuffled (Fisher-Yates), then track j of k gets the position
 * `(j + offset) / k + jitter` with one random offset per artist. Sorting all positions merges the artists
 * with even spacing and uniformly random placement, in O(N log N). A last greedy pass removes any
 * remaining same-artist neighbours when that is avoidable. Seeded [Random] makes it reproducible.
 */
object BalancedShuffle {

    /**
     * @param demoted items that sort after everything else (already played songs), still spread.
     * @param jitter spread of the per-track noise, in units of the artist's own slot width.
     */
    fun <T> shuffle(
        items: List<T>,
        artistOf: (T) -> String,
        random: Random = Random.Default,
        jitter: Double = 0.25,
        demoted: (T) -> Boolean = { false }
    ): List<T> {
        if (items.size <= 1) return items
        val keyed = ArrayList<Pair<Double, T>>(items.size)
        for (group in items.groupBy(artistOf).values) {
            val list = group.shuffled(random)
            val offset = random.nextDouble()
            val k = list.size
            list.forEachIndexed { j, item ->
                val pos = (j + offset) / k + (random.nextDouble() - 0.5) * jitter / k + if (demoted(item)) 1.0 else 0.0
                keyed += pos to item
            }
        }
        val ids = HashMap<String, Int>()
        val sorted = keyed.sortedBy { it.first }.map { it.second }
        return ArtistSpread.spread(sorted) { ids.getOrPut(artistOf(it)) { ids.size } }
    }

    fun shuffleTracks(tracks: List<Track>, random: Random = Random.Default, jitter: Double = 0.25): List<Track> =
        shuffle(tracks, { TrackKey.artist(it.artistName) }, random, jitter)

    /**
     * Queue shuffle: the track at [currentIndex] stays first, unplayed tracks come before played ones
     * ([playedKeys] are `SmartRadioQueue.normalizedSongKey` values of heard tracks). Replaces the old unplayed-first pass.
     */
    fun shuffleQueue(
        queue: List<Track>,
        currentIndex: Int,
        playedKeys: Set<String> = emptySet(),
        random: Random = Random.Default
    ): List<Track> {
        if (queue.size <= 1) return queue
        val active = queue.getOrNull(currentIndex)
        val rest = queue.filterIndexed { i, _ -> i != currentIndex }
        val shuffled = shuffle(rest, { TrackKey.artist(it.artistName) }, random, demoted = { SmartRadioQueue.normalizedSongKey(it.title, it.artistName) in playedKeys })
        if (active == null) return shuffled
        // spread again with the current track in front so the next track is by another artist when possible
        val ids = HashMap<String, Int>()
        return ArtistSpread.spread(listOf(active) + shuffled) { ids.getOrPut(TrackKey.artist(it.artistName)) { ids.size } }
    }
}

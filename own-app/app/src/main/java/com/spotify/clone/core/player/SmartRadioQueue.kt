package com.spotify.clone.core.player

import android.util.Log
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.GenreAlbumCreator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Same-Genre Smart Radio & Spotify-Ordered Queue Continuation Engine.
 *
 * Enforces:
 * 1. PureRadioQueue Deduplication Invariant (by track id, normalized song key, and
 *    sliding 80-track session history).
 * 2. Strict Same-Genre Locking (uses locked [MusicGenre] or auto-infers the seed track's
 *    genre so continuation stays in the exact same genre, widening to neighbor genres only
 *    if the strict pool is exhausted).
 * 3. Spotify Balanced Artist-Spacing Order so consecutive queued tracks avoid artist repeats.
 */
object SmartRadioQueue {

    private const val TAG = "SmartRadioQueue"
    private const val MAX_RECENT_HISTORY = 80
    private const val MAX_EXTENDER_REC_HISTORY = 160
    private val recentlyPlayedKeys = LinkedHashSet<String>()
    private val previousRecommendedKeys = LinkedHashSet<String>()

    private val ARTIST_SPLIT_REGEX =
        Regex("""[,&/]|\b(?:feat\.?|ft\.?|featuring)\b""", RegexOption.IGNORE_CASE)
    private val TITLE_CLEAN_REGEX =
        Regex("(?i)\\((?:feat\\.|remaster|live|deluxe).*?\\)|\\[(?:feat\\.|remaster|live|deluxe).*?\\]|- remastered.*|- single.*")

    fun normalizedSongKey(title: String, artist: String): String {
        val cleanTitle = title.trim().lowercase(Locale.ROOT)
            .replace(TITLE_CLEAN_REGEX, "")
            .trim()
        val cleanArtist = artist.trim().lowercase(Locale.ROOT)
            .split(ARTIST_SPLIT_REGEX).firstOrNull()?.trim() ?: artist.trim().lowercase(Locale.ROOT)
        return "$cleanTitle|$cleanArtist"
    }

    fun recordTrackPlayed(track: Track) {
        val key = normalizedSongKey(track.title, track.artistName)
        synchronized(recentlyPlayedKeys) {
            recentlyPlayedKeys.add(key)
            if (recentlyPlayedKeys.size > MAX_RECENT_HISTORY) {
                val iterator = recentlyPlayedKeys.iterator()
                if (iterator.hasNext()) {
                    iterator.next()
                    iterator.remove()
                }
            }
        }
    }

    fun getRecentlyPlayedKeysSnapshot(): Set<String> = synchronized(recentlyPlayedKeys) {
        recentlyPlayedKeys.toHashSet()
    }

    fun filterDuplicates(
        candidates: List<Track>,
        currentQueue: List<Track>,
        seedTrackId: String? = null
    ): List<Track> {
        val existingKeys = currentQueue.mapTo(HashSet()) { normalizedSongKey(it.title, it.artistName) }
        val existingIds = currentQueue.mapTo(HashSet()) { it.id }
        if (seedTrackId != null) existingIds.add(seedTrackId)

        val result = mutableListOf<Track>()
        for (track in candidates) {
            if (EchoRecommendationEngine.isJunkTitle(track.title)) continue
            val key = normalizedSongKey(track.title, track.artistName)
            val isRecentOrSkipped = synchronized(recentlyPlayedKeys) {
                key in recentlyPlayedKeys || key in previousRecommendedKeys
            }
            if (track.id !in existingIds && key !in existingKeys && !isRecentOrSkipped) {
                existingIds.add(track.id)
                existingKeys.add(key)
                result.add(track)
            }
        }
        return result
    }

    /**
     * Generates a strict same-genre continuation batch modeled after Spotify's
     * PlaylistExtender (previousRecUris exclusion) & RadioFormatListService multi-query seeding.
     */
    suspend fun generateRadioContinuationAsync(
        seedTrack: Track,
        currentQueue: List<Track>,
        repository: AudioRepository? = null,
        lockedGenre: MusicGenre = MusicGenre.ALL,
        autoMatchGenre: Boolean = true
    ): List<Track> = withContext(Dispatchers.IO) {
        val effectiveGenre = when {
            lockedGenre != MusicGenre.ALL -> lockedGenre
            autoMatchGenre -> GenreAlbumCreator.detectPlayedSongsGenre(
                currentTrack = seedTrack,
                recentlyPlayed = currentQueue.take(6)
            )
            else -> MusicGenre.ALL
        }

        val primaryArtist = EchoRecommendationEngine.primaryArtistOf(seedTrack.artistName)
        val onlineMatches = mutableListOf<Track>()

        if (repository != null) {
            val queriesToFetch = buildList {
                val seedArtist = primaryArtist.ifBlank {
                    EchoRecommendationEngine.getOnboardedArtists().firstOrNull().orEmpty()
                }
                if (seedArtist.isNotBlank()) add(seedArtist)
                if (effectiveGenre != MusicGenre.ALL) {
                    addAll(effectiveGenre.searchQueries.take(3))
                } else {
                    add("top hits 2026")
                }
            }.distinct()

            val batches = coroutineScope {
                queriesToFetch.map { query ->
                    async {
                        runCatching { repository.search(query) }
                            .onFailure { Log.w(TAG, "Radio continuation miss ($query): ${it.message}") }
                            .getOrDefault(emptyList())
                    }
                }.awaitAll()
            }
            batches.forEach { onlineMatches.addAll(it) }
        }

        val persisted = repository?.let { runCatching { it.getAllPersistedTracks() }.getOrDefault(emptyList()) }.orEmpty()
        val combinedPool = (onlineMatches + persisted + SampleCatalog.sampleTracks)
        val deduped = filterDuplicates(combinedPool, currentQueue, seedTrack.id)
        if (deduped.isEmpty()) return@withContext emptyList()

        // Step 1: Strict same-genre candidates first
        val strictGenrePool = if (effectiveGenre == MusicGenre.ALL) {
            deduped
        } else {
            deduped.filter { effectiveGenre.matchesTrack(it) || MusicGenre.inferGenre(it) == effectiveGenre }
        }

        // Step 2: Neighbor-genre fallback only if strict pool has fewer than 6 tracks
        val poolToOrder = if (strictGenrePool.size >= 6 || effectiveGenre == MusicGenre.ALL) {
            strictGenrePool
        } else {
            val neighbors = effectiveGenre.neighborGenres().toSet()
            val neighborMatches = deduped.filter {
                it !in strictGenrePool && MusicGenre.inferGenre(it) in neighbors
            }
            (strictGenrePool + neighborMatches).ifEmpty { deduped }
        }

        // Score & order with Spotify balanced artist-spacing interleave (deep 12-track batch)
        val ordered = EchoRecommendationEngine.buildSameGenreOrderedQueue(
            seedTrack = seedTrack,
            candidates = poolToOrder,
            targetGenre = effectiveGenre,
            limit = 13
        ).drop(1).take(12)

        synchronized(recentlyPlayedKeys) {
            ordered.forEach { tr ->
                previousRecommendedKeys.add(normalizedSongKey(tr.title, tr.artistName))
                if (previousRecommendedKeys.size > MAX_EXTENDER_REC_HISTORY) {
                    val it = previousRecommendedKeys.iterator()
                    if (it.hasNext()) {
                        it.next()
                        it.remove()
                    }
                }
            }
        }

        ordered
    }
}

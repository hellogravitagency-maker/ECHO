package com.spotify.clone.core.player

import android.util.Log
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.data.runCatchingCancellable
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.MusicMood
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.EchoTasteMlModel
import com.spotify.clone.core.recommendation.GenreAlbumCreator
import com.spotify.clone.core.recommendation.model.TrackKey
import com.spotify.clone.core.recommendation.queue.SessionNextTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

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

    /** One normaliser for the whole app: delegates to [TrackKey]. */
    fun normalizedSongKey(title: String, artist: String): String = TrackKey.song(title, artist)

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

    fun clearSessionHistoryForTests() {
        synchronized(recentlyPlayedKeys) {
            recentlyPlayedKeys.clear()
            previousRecommendedKeys.clear()
        }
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
    @JvmOverloads
    suspend fun generateRadioContinuationAsync(
        seedTrack: Track,
        currentQueue: List<Track>,
        repository: AudioRepository? = null,
        lockedGenre: MusicGenre = MusicGenre.ALL,
        autoMatchGenre: Boolean = true,
        lastPlays: List<Track> = emptyList(),
        lockedMood: MusicMood? = null,
        favorites: List<Track> = emptyList()
    ): List<Track> = withContext(Dispatchers.IO) {
        val effectiveGenre = when {
            lockedGenre != MusicGenre.ALL -> lockedGenre
            lockedMood != null -> MusicGenre.ALL
            autoMatchGenre -> GenreAlbumCreator.detectPlayedSongsGenre(
                currentTrack = seedTrack,
                recentlyPlayed = currentQueue.take(6)
            )
            else -> MusicGenre.ALL
        }

        val primaryArtist = EchoRecommendationEngine.primaryArtistOf(seedTrack.artistName)
        val onboardedLangs = EchoRecommendationEngine.getOnboardedLanguages()
        val onboardedArtists = EchoRecommendationEngine.getOnboardedArtists()
        val onlineMatches = mutableListOf<Track>()

        if (repository != null) {
            val queriesToFetch = buildList {
                val seedArtist = primaryArtist.ifBlank {
                    onboardedArtists.firstOrNull().orEmpty()
                }
                if (seedArtist.isNotBlank()) add(seedArtist)
                if (lockedMood != null) {
                    addAll(lockedMood.searchTerms.take(2))
                    onboardedLangs.firstOrNull { !it.equals("Global", ignoreCase = true) }?.let { lang ->
                        add("$lang ${lockedMood.titleLower} songs")
                    }
                } else if (effectiveGenre != MusicGenre.ALL) {
                    addAll(effectiveGenre.searchQueries.take(3))
                } else {
                    onboardedLangs.firstOrNull { !it.equals("Global", ignoreCase = true) }?.let { lang ->
                        addAll(WorldOnboardingCatalog.searchQueriesForLanguage(lang).take(2))
                    } ?: add("top hits 2026")
                }
            }.distinct()

            val batches = coroutineScope {
                queriesToFetch.map { query ->
                    async {
                        runCatchingCancellable { repository.search(query) }
                            .onFailure { Log.w(TAG, "Radio continuation miss ($query): ${it.message}") }
                            .getOrDefault(emptyList())
                    }
                }.awaitAll()
            }
            batches.forEach { onlineMatches.addAll(it) }
        }

        val persisted = repository?.let { runCatchingCancellable { it.getAllPersistedTracks() }.getOrDefault(emptyList()) }.orEmpty()
        val combinedPool = (onlineMatches + persisted + WorldOnboardingCatalog.allOnboardingTracks() + SampleCatalog.sampleTracks)
        val deduped = filterDuplicates(combinedPool, currentQueue, seedTrack.id)
        if (deduped.isEmpty()) return@withContext emptyList()

        // Step 1: Strict same-mood or same-genre candidates first (respecting user's language prefs when available)
        val strictPool = when {
            lockedMood != null -> {
                val moodStrict = deduped.filter { lockedMood.matchesTrack(it) }
                if (moodStrict.size >= 4) moodStrict
                else (moodStrict + deduped.filter { MusicGenre.inferGenre(it) in lockedMood.relatedGenres }).distinctBy { it.id }
            }
            effectiveGenre != MusicGenre.ALL -> {
                deduped.filter { effectiveGenre.matchesTrack(it) || MusicGenre.inferGenre(it) == effectiveGenre }
            }
            else -> EchoRecommendationEngine.filterByUserPreferences(deduped, minResults = 8)
        }

        // Step 2: Neighbor-genre fallback only if strict pool has fewer than 4 tracks
        val neighborPool = if (strictPool.size < 4 && effectiveGenre != MusicGenre.ALL) {
            val neighbors = effectiveGenre.neighborGenres().toSet()
            deduped.filter { it !in strictPool && MusicGenre.inferGenre(it) in neighbors }
        } else {
            emptyList()
        }

        val targetGenres = buildSet {
            if (effectiveGenre != MusicGenre.ALL) add(effectiveGenre)
            if (lockedMood != null) addAll(lockedMood.relatedGenres)
        }
        val targetMoods = setOfNotNull(lockedMood)
        val anchorPlays = (listOf(seedTrack) + lastPlays).distinctBy { it.id }

        // Keep strict same-genre/same-mood tracks strictly ahead of neighbor fallback tracks
        val primaryPool = strictPool.ifEmpty { neighborPool }.ifEmpty { deduped }
        val rankedPrimary = SessionNextTrack.next(
            model = EchoTasteMlModel,
            lastPlays = anchorPlays,
            pool = primaryPool,
            favorites = favorites,
            count = 12,
            preferredLanguages = onboardedLangs,
            preferredGenres = targetGenres,
            preferredArtists = onboardedArtists,
            preferredMoods = targetMoods
        ).ifEmpty {
            EchoRecommendationEngine.buildSameGenreOrderedQueue(
                seedTrack = seedTrack,
                candidates = primaryPool,
                targetGenre = effectiveGenre,
                limit = 13
            ).drop(1).take(12)
        }

        val ordered = if (rankedPrimary.size < 12 && neighborPool.isNotEmpty() && strictPool.isNotEmpty()) {
            val remaining = 12 - rankedPrimary.size
            val neighborRanked = SessionNextTrack.next(
                model = EchoTasteMlModel,
                lastPlays = anchorPlays,
                pool = neighborPool,
                favorites = favorites,
                count = remaining,
                preferredLanguages = onboardedLangs,
                preferredGenres = targetGenres,
                preferredArtists = onboardedArtists,
                preferredMoods = targetMoods
            )
            (rankedPrimary + neighborRanked).distinctBy { it.id }
        } else {
            rankedPrimary
        }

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

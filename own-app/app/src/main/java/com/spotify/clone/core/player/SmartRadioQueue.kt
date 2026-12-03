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

    private fun extractSeedSingers(artistName: String): List<String> {
        val tokens = WorldOnboardingCatalog.extractArtistTokens(artistName)
            .map { EchoRecommendationEngine.primaryArtistOf(it).trim() }
            .filter { it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true) }
        if (tokens.isNotEmpty()) return tokens.distinctBy { it.lowercase(Locale.ROOT) }
        val primary = EchoRecommendationEngine.primaryArtistOf(artistName).trim()
        return if (primary.isNotBlank() && !primary.equals("Unknown Artist", ignoreCase = true)) listOf(primary) else emptyList()
    }

    internal fun sharesAnySinger(track: Track, seedSingerKeys: Set<String>): Boolean {
        if (seedSingerKeys.isEmpty()) return false
        val candPrimary = EchoRecommendationEngine.primaryArtistOf(track.artistName).trim().lowercase(Locale.ROOT)
        if (candPrimary in seedSingerKeys || TrackKey.artist(track.artistName) in seedSingerKeys) return true
        return WorldOnboardingCatalog.extractArtistTokens(track.artistName).any { tok ->
            val norm = EchoRecommendationEngine.primaryArtistOf(tok).trim().lowercase(Locale.ROOT)
            norm in seedSingerKeys || TrackKey.artist(tok) in seedSingerKeys
        }
    }

    private fun resolveEffectiveGenreForSeed(
        seedTrack: Track,
        seedLanguage: String,
        lockedGenre: MusicGenre,
        lockedMood: MusicMood?,
        autoMatchGenre: Boolean
    ): MusicGenre {
        if (lockedGenre != MusicGenre.ALL) return lockedGenre
        if (lockedMood != null) return MusicGenre.ALL
        if (!autoMatchGenre) return MusicGenre.ALL

        val inferred = MusicGenre.inferGenre(seedTrack)
        if (inferred != MusicGenre.ALL && inferred != MusicGenre.GLOBAL_POP) return inferred
        if (MusicGenre.resolveDeclaredGenre(seedTrack.genre) == MusicGenre.GLOBAL_POP) return MusicGenre.GLOBAL_POP
        return when (seedLanguage.lowercase(Locale.ROOT)) {
            "telugu", "tamil" -> MusicGenre.TOL_TELUGU
            "hindi" -> MusicGenre.BOLLYWOOD
            else -> inferred
        }
    }

    private fun isQueryCompatibleWithLanguage(query: String, seedLanguage: String): Boolean {
        if (seedLanguage.isBlank() || seedLanguage.equals("Global", ignoreCase = true)) return true
        val q = query.lowercase(Locale.ROOT)
        val langMarkers = mapOf(
            "telugu" to listOf("telugu", "tollywood", "anirudh", "thaman", "dsp"),
            "hindi" to listOf("hindi", "bollywood", "arijit", "pritam"),
            "tamil" to listOf("tamil", "kollywood"),
            "punjabi" to listOf("punjabi", "desi hip hop"),
            "english" to listOf("billboard", "weeknd", "taylor swift", "kendrick", "drake", "coldplay", "imagine dragons")
        )
        val targetLower = seedLanguage.lowercase(Locale.ROOT)
        val conflicting = langMarkers.entries.any { (lang, markers) ->
            lang != targetLower && markers.any { m -> MusicGenre.containsWholeTerm(q, m) }
        }
        return !conflicting
    }

    /**
     * Generates a strict same-language, same-singer & same-genre continuation batch so Up Next
     * naturally continues in the playing song's language, singers, and genre.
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
        val seedLanguage = WorldOnboardingCatalog.inferLanguageFromTrack(seedTrack)
        val seedSingers = extractSeedSingers(seedTrack.artistName)
        val seedSingerKeys = buildSet {
            seedSingers.forEach {
                add(it.lowercase(Locale.ROOT))
                add(TrackKey.artist(it))
            }
        }
        val effectiveGenre = resolveEffectiveGenreForSeed(
            seedTrack = seedTrack,
            seedLanguage = seedLanguage,
            lockedGenre = lockedGenre,
            lockedMood = lockedMood,
            autoMatchGenre = autoMatchGenre
        )

        val isConcreteLang = seedLanguage.isNotBlank() && !seedLanguage.equals("Global", ignoreCase = true)
        val onlineMatches = mutableListOf<Track>()

        if (repository != null) {
            val queriesToFetch = buildList {
                // 1. Seed singers (all singers on the playing track, paired with song language)
                seedSingers.take(2).forEachIndexed { idx, singer ->
                    if (isConcreteLang) add("$singer $seedLanguage songs")
                    if (idx == 0) add(singer)
                }

                // 2. Same-language related singers so Up Next flows smoothly from the seed singers
                val relatedSameLang = seedSingers.flatMap { s ->
                    WorldOnboardingCatalog.findOnboardingArtist(s)?.relatedArtists.orEmpty()
                }.filter { rel ->
                    val art = WorldOnboardingCatalog.findOnboardingArtist(rel)
                    art != null && (!isConcreteLang || art.languages.any { it.equals(seedLanguage, ignoreCase = true) })
                }.distinct().take(2)
                relatedSameLang.forEach { rel ->
                    add(if (isConcreteLang) "$rel $seedLanguage songs" else rel)
                }

                // 3. Language-consistent mood / genre discovery queries (never cross-language)
                if (lockedMood != null) {
                    if (isConcreteLang) add("$seedLanguage ${lockedMood.titleLower} songs")
                    lockedMood.searchTerms.filter { isQueryCompatibleWithLanguage(it, seedLanguage) }.take(2).forEach(::add)
                } else if (effectiveGenre != MusicGenre.ALL) {
                    if (seedLanguage.equals("Tamil", ignoreCase = true) && effectiveGenre == MusicGenre.TOL_TELUGU) {
                        add("Tamil Kollywood hits")
                    } else if (isConcreteLang && !effectiveGenre.shortLabel.equals(seedLanguage, ignoreCase = true) &&
                        !(seedLanguage.equals("Hindi", ignoreCase = true) && effectiveGenre == MusicGenre.BOLLYWOOD)
                    ) {
                        add("$seedLanguage ${effectiveGenre.shortLabel} songs")
                    } else if (isConcreteLang) {
                        add("$seedLanguage top hits")
                    }
                    effectiveGenre.searchQueries.filter { isQueryCompatibleWithLanguage(it, seedLanguage) }.take(2).forEach(::add)
                } else if (isConcreteLang) {
                    addAll(WorldOnboardingCatalog.searchQueriesForLanguage(seedLanguage).take(2))
                } else {
                    add("top hits 2026")
                }
            }.distinct().take(6)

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

        // Step 1: Lock continuation pool to the playing song's language whenever available
        val langPool = if (isConcreteLang) {
            deduped.filter { WorldOnboardingCatalog.matchesLanguage(it, seedLanguage) }
        } else {
            deduped
        }
        val activeLangPool = if (langPool.size >= 2) langPool else deduped

        fun matchesStyle(tr: Track): Boolean = when {
            lockedMood != null -> lockedMood.matchesTrack(tr) || MusicGenre.inferGenre(tr) in lockedMood.relatedGenres
            effectiveGenre != MusicGenre.ALL -> effectiveGenre.matchesTrack(tr) || MusicGenre.inferGenre(tr) == effectiveGenre
            else -> true
        }

        val strictPool = activeLangPool.filter(::matchesStyle)
        val strictSingerTracks = strictPool.filter { sharesAnySinger(it, seedSingerKeys) }
        val strictOtherTracks = strictPool.filterNot { sharesAnySinger(it, seedSingerKeys) }

        val neighborGenres = if (effectiveGenre != MusicGenre.ALL) effectiveGenre.neighborGenres().toSet() else emptySet()
        val sameLangSingerAnyGenre = activeLangPool.filter { it !in strictPool && sharesAnySinger(it, seedSingerKeys) }
        val neighborPool = if (effectiveGenre != MusicGenre.ALL) {
            activeLangPool.filter { it !in strictPool && it !in sameLangSingerAnyGenre && MusicGenre.inferGenre(it) in neighborGenres }
        } else {
            emptyList()
        }

        val targetGenres = buildSet {
            if (effectiveGenre != MusicGenre.ALL) add(effectiveGenre)
            if (lockedMood != null) addAll(lockedMood.relatedGenres)
        }
        val targetMoods = setOfNotNull(lockedMood)
        val targetLanguages = if (isConcreteLang) setOf(seedLanguage) else emptySet()
        val anchorPlays = (listOf(seedTrack) + lastPlays).distinctBy { it.id }

        val rankedPrimary = if (strictPool.isNotEmpty()) {
            SessionNextTrack.next(
                model = EchoTasteMlModel,
                lastPlays = anchorPlays,
                pool = strictPool,
                favorites = favorites,
                count = 12,
                preferredLanguages = targetLanguages,
                preferredGenres = targetGenres,
                preferredArtists = seedSingerKeys,
                preferredMoods = targetMoods
            ).ifEmpty {
                EchoRecommendationEngine.buildSameGenreOrderedQueue(
                    seedTrack = seedTrack,
                    candidates = strictPool,
                    targetGenre = effectiveGenre,
                    limit = 13
                ).drop(1).take(12)
            }
        } else {
            emptyList()
        }

        // Weave up to 4 same-singer same-language tracks prominently near the front of Up Next
        val singerCandidates = (strictSingerTracks + sameLangSingerAnyGenre.takeIf { lockedGenre == MusicGenre.ALL }.orEmpty())
            .distinctBy { normalizedSongKey(it.title, it.artistName) }
            .take(5)
        val promoted = mutableListOf<Track>()
        val usedKeys = HashSet<String>()
        val frontSingers = singerCandidates.take(4)
        val others = (rankedPrimary.filterNot { it in frontSingers } + strictOtherTracks).distinctBy { it.id }
        var sIdx = 0
        var oIdx = 0
        while (promoted.size < 12 && (sIdx < frontSingers.size || oIdx < others.size)) {
            if (sIdx < frontSingers.size) {
                val cand = frontSingers[sIdx++]
                if (usedKeys.add(normalizedSongKey(cand.title, cand.artistName))) promoted.add(cand)
            }
            // Place 1-2 related same-language/same-genre tracks between seed-singer songs when available
            var between = 0
            val maxBetween = if (sIdx < 2) 1 else 2
            while (promoted.size < 12 && between < maxBetween && oIdx < others.size) {
                val cand = others[oIdx++]
                if (usedKeys.add(normalizedSongKey(cand.title, cand.artistName))) {
                    promoted.add(cand)
                    between++
                }
            }
        }

        // Pad only if needed: if lockedGenre is explicitly set and strictPool already has tracks, stay strictly within lockedGenre
        val allowNeighborPad = (lockedGenre == MusicGenre.ALL || strictPool.isEmpty())
        val ordered = if (promoted.size < 12 && allowNeighborPad) {
            val padSource = (sameLangSingerAnyGenre + neighborPool + activeLangPool.takeIf { strictPool.isEmpty() }.orEmpty())
                .filter { usedKeys.add(normalizedSongKey(it.title, it.artistName)) }
            val padRanked = if (padSource.isNotEmpty()) {
                SessionNextTrack.next(
                    model = EchoTasteMlModel,
                    lastPlays = anchorPlays,
                    pool = padSource,
                    favorites = favorites,
                    count = 12 - promoted.size,
                    preferredLanguages = targetLanguages,
                    preferredGenres = targetGenres,
                    preferredArtists = seedSingerKeys,
                    preferredMoods = targetMoods
                )
            } else emptyList()
            (promoted + padRanked + padSource).distinctBy { it.id }.take(12)
        } else {
            promoted.distinctBy { it.id }.take(12)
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

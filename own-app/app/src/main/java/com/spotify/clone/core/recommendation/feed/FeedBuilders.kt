package com.spotify.clone.core.recommendation.feed

import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.recommendation.DailyFeedCoordinator
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.EchoTasteMlModel
import com.spotify.clone.core.recommendation.TimeOfDayBucket
import com.spotify.clone.core.recommendation.model.DayPart
import com.spotify.clone.core.recommendation.model.ExploreConfig
import com.spotify.clone.core.recommendation.model.RankContext
import com.spotify.clone.core.recommendation.model.RankRequest
import com.spotify.clone.core.recommendation.model.ScoredTrack
import com.spotify.clone.core.recommendation.model.TasteModel
import com.spotify.clone.core.recommendation.model.TrackKey
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Home feed builders. Every builder ranks through [TasteModel.rank] with a `shelfId`, so the shown items are
 * logged as impressions and the ranker learns from what the user plays and ignores. Shelf ids are the
 * [ShelfBandit] arms. Builders are suspend and CPU bound: [TasteModel.rank] already runs on
 * Dispatchers.Default, the rest is cheap list work. Callers pass the library and catalogue pool; no
 * built-in sample tracks are mixed in here.
 */
object FeedBuilders {
    const val HOME = "home:recs"
    const val DAILY_MIX = "daily_mix"
    const val DISCOVER_WEEKLY = "discover_weekly"
    const val RELEASE_RADAR = "release_radar"
    const val DAYLIST = "daylist"
    const val LIKED_INSPIRED = "liked_inspired"

    private fun usable(pool: List<Track>): List<Track> =
        pool.filter { !EchoRecommendationEngine.isJunkTitle(it.title) && !EchoRecommendationEngine.isDismissed(it) }

    private fun preferredUsable(pool: List<Track>, minResults: Int = 6): List<Track> {
        val clean = usable(pool)
        if (clean.isEmpty()) return emptyList()
        return EchoRecommendationEngine.filterByUserPreferences(clean, minResults = minResults)
    }

    private fun ctx(
        favorites: List<Track>,
        recents: List<Track>,
        seed: Long,
        part: DayPart = DayPart.now(),
        nowMs: Long = System.currentTimeMillis()
    ) = RankContext(
        favorites = favorites,
        recentlyPlayed = recents,
        daypart = part,
        nowMs = nowMs,
        seed = seed,
        preferredLanguages = EchoRecommendationEngine.getOnboardedLanguages(),
        preferredGenres = EchoRecommendationEngine.getOnboardedGenres(),
        preferredArtists = EchoRecommendationEngine.getOnboardedArtists(),
        preferredMoods = EchoRecommendationEngine.getOnboardedMoods()
    )

    /** "Recommended for you": one ranked, diversified list with real reason tags. */
    suspend fun home(
        model: TasteModel,
        favorites: List<Track>,
        recents: List<Track>,
        pool: List<Track>,
        limit: Int,
        seed: Long,
        bucket: TimeOfDayBucket
    ): List<ScoredTrack> {
        val candidates = preferredUsable(pool, minResults = minOf(4, limit).coerceAtLeast(1))
        if (candidates.isEmpty()) return emptyList()
        return model.rank(
            RankRequest(candidates, ctx(favorites, recents, seed, DayPart.valueOf(bucket.name)), limit, shelfId = HOME)
        )
    }

    /**
     * Daily Mixes: spherical k-means on the listening history (warm-started, so Mix 1 stays Mix 1), with
     * k = clamp(round(sqrt(artists / 2)), 3, 6), ranked by the model. Thin history falls back to genre mixes,
     * plus one "Discover Daily" novelty mix. Never empty for a non-empty pool.
     */
    suspend fun dailyMixes(
        model: TasteModel,
        favorites: List<Track>,
        recents: List<Track>,
        pool: List<Track>,
        seed: Long
    ): List<Playlist> {
        val candidates = preferredUsable(pool, minResults = 6)
        if (candidates.isEmpty()) return emptyList()
        val artists = (candidates + favorites + recents).mapTo(HashSet()) { TrackKey.artist(it.artistName) }.size
        val k = sqrt(artists / 2.0).roundToInt().coerceIn(3, 6)
        val hasHistory = (favorites + recents).distinctBy { TrackKey.of(it) }.size >= 3
        val clusters = if (!hasHistory) emptyList() else EchoTasteMlModel.clusterTracksForDailyMixes(candidates, favorites, recents, k)
            .map { Triple(it.dominantGenre, it.tracks, 0) }
        // thin history: build mixes strictly from user's selected genres & moods first
        val groups = clusters.ifEmpty {
            val explicit = EchoRecommendationEngine.getOnboardedGenres().toList()
            val moodGenres = EchoRecommendationEngine.getOnboardedMoods().flatMap { it.relatedGenres }.distinct()
            val ranked = EchoTasteMlModel.getRankedPreferredGenres(favorites, recents)
            val genres = (explicit + moodGenres + ranked).distinct()
            val maxMixes = if (explicit.isNotEmpty()) maxOf(explicit.size, 2).coerceAtMost(4) else 3
            genres.map { g -> g to candidates.filter { g.matchesTrack(it) || MusicGenre.inferGenre(it) == g } }
                .filter { it.second.size >= 3 }.take(maxMixes).map { Triple(it.first, it.second, 0) }
                .ifEmpty { listOf(Triple(MusicGenre.inferGenre(candidates.first()), candidates, 0)) }
        }
        val mixes = groups.mapIndexedNotNull { i, (genre, tracks, _) ->
            val ranked = model.rank(
                RankRequest(
                    tracks,
                    ctx(favorites, recents, seed + i),
                    limit = tracks.size.coerceAtMost(20),
                    explore = ExploreConfig(enabled = false),
                    shelfId = "$DAILY_MIX:${i + 1}"
                )
            ).map { it.track }
            if (ranked.isEmpty()) return@mapIndexedNotNull null
            Playlist(
                id = "daily_mix_${i + 1}_${genre.id}",
                name = "Daily Mix ${i + 1}",
                description = "${genre.displayName} • ${topArtists(ranked)}",
                coverArtUrl = ranked.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty(),
                ownerName = genre.shortLabel,
                tracks = ranked
            )
        }
        // one novelty mix: tracks the user has not played
        val heard = (favorites + recents).mapTo(HashSet()) { TrackKey.of(it) }
        val unheard = candidates.filter { TrackKey.of(it) !in heard }.ifEmpty { candidates }
        val discover = model.rank(
            RankRequest(
                unheard,
                ctx(favorites, recents, seed),
                limit = 14,
                explore = ExploreConfig(strength = 0.42f),
                shelfId = "$DAILY_MIX:discover"
            )
        ).map { it.track }
        val novelty = if (discover.size >= 3) {
            listOf(
                Playlist(
                    id = "daily_mix_discover_${DailyFeedCoordinator.formatDateKey()}",
                    name = "Discover Daily",
                    description = "Not played yet • ${topArtists(discover)}",
                    coverArtUrl = discover.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty(),
                    ownerName = "ECHO",
                    tracks = discover
                )
            )
        } else emptyList()
        return (mixes + novelty).ifEmpty {
            listOf(
                Playlist(
                    id = "daily_mix_1_all",
                    name = "Daily Mix 1",
                    description = topArtists(candidates),
                    coverArtUrl = candidates.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty(),
                    ownerName = "ECHO",
                    tracks = candidates.take(20)
                )
            )
        }
    }

    @Volatile private var weekly: Pair<String, Playlist>? = null

    /** Test hook: forget the in-memory weekly list. */
    fun resetCaches() {
        weekly = null
    }

    /**
     * Discover Weekly: new to the user (no history, artists not already familiar), ranked with novelty
     * and seeded exploration. Built once per ISO week and then kept (memory and prefs), so it does not
     * re-roll while the user listens.
     */
    suspend fun discoverWeekly(
        model: TasteModel,
        favorites: List<Track>,
        recents: List<Track>,
        pool: List<Track>,
        nowMs: Long = System.currentTimeMillis()
    ): Playlist? {
        val week = DailyFeedCoordinator.weekKey(nowMs)
        weekly?.let { cached ->
            if (cached.first == week) {
                val filtered = cached.second.tracks.filter {
                    !EchoRecommendationEngine.isDismissed(it) && !EchoRecommendationEngine.isJunkTitle(it.title)
                }
                if (filtered.size >= 5) {
                    return if (filtered.size == cached.second.tracks.size) cached.second else weeklyPlaylist(week, filtered)
                }
            }
        }
        val candidates = preferredUsable(pool, minResults = 10)
        DailyFeedCoordinator.storedWeekly("dw", week)?.let { ids ->
            val byId = candidates.associateBy { it.id }
            val kept = ids.mapNotNull { byId[it] }
            if (kept.size >= 5 && kept.size * 10 >= ids.size * 7) return weeklyPlaylist(week, kept)
        }
        val seen = (favorites + recents).mapTo(HashSet()) { TrackKey.of(it) }
        val fresh = candidates.filter { TrackKey.of(it) !in seen }
        val unfamiliar = fresh.filter {
            maxOf(
                EchoTasteMlModel.getDecayedArtistAffinity(it.artistName, nowMs),
                0.5f * EchoTasteMlModel.getDecayedGenreAffinity(MusicGenre.inferGenre(it), nowMs)
            ) < 0.6f
        }
        val source = if (unfamiliar.size >= 10) unfamiliar else fresh
        if (source.size < 5) return null
        val ranked = model.rank(
            RankRequest(
                source,
                ctx(favorites, recents, DailyFeedCoordinator.weeklySeed(week), nowMs = nowMs),
                limit = 30,
                explore = ExploreConfig(strength = 0.42f, epsilon = 0.2f),
                shelfId = DISCOVER_WEEKLY
            )
        ).map { it.track }
        if (ranked.size < 5) return null
        DailyFeedCoordinator.storeWeekly("dw", week, ranked.map { it.id })
        return weeklyPlaylist(week, ranked)
    }

    private fun weeklyPlaylist(week: String, tracks: List<Track>): Playlist {
        val p = Playlist(
            id = "discover_weekly_$week",
            name = "Discover Weekly",
            description = "New to you this week • ${topArtists(tracks)}",
            coverArtUrl = tracks.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty(),
            ownerName = "ECHO",
            tracks = tracks
        )
        weekly = week to p
        return p
    }

    /**
     * Release Radar: this year's and last year's tracks by followed or most played artists. Null when the
     * pool holds fewer than three such tracks (no padding with unrelated music).
     */
    suspend fun releaseRadar(
        model: TasteModel,
        favorites: List<Track>,
        recents: List<Track>,
        pool: List<Track>,
        nowMs: Long = System.currentTimeMillis()
    ): Playlist? {
        val artists = (EchoRecommendationEngine.getOnboardedArtists() +
            EchoRecommendationEngine.getTopLearnedArtists(recents, favorites, 20))
            .mapTo(HashSet()) { TrackKey.artist(it) }
        val year = Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.YEAR)
        val fresh = usable(pool).filter { t ->
            val tokens = com.spotify.clone.core.data.WorldOnboardingCatalog.extractArtistTokens(t.artistName)
            val artistHit = TrackKey.artist(t.artistName) in artists ||
                tokens.any { TrackKey.artist(it) in artists }
            val y = t.releaseYear.toIntOrNull() ?: 0
            artistHit && (y == 0 || y >= year - 2)
        }
        if (fresh.size < 3) return null
        val week = DailyFeedCoordinator.weekKey(nowMs)
        val ranked = model.rank(
            RankRequest(
                fresh,
                ctx(favorites, recents, DailyFeedCoordinator.weeklySeed(week), nowMs = nowMs),
                limit = 30,
                explore = ExploreConfig(enabled = false),
                shelfId = RELEASE_RADAR
            )
        ).map { it.track }
        return Playlist(
            id = "release_radar_$week",
            name = "Release Radar",
            description = "New from artists you follow and play • ${topArtists(ranked)}",
            coverArtUrl = ranked.firstOrNull { it.coverArtUrl.isNotBlank() }?.coverArtUrl.orEmpty(),
            ownerName = "ECHO",
            tracks = ranked
        )
    }

    /** Daypart mix, stable within the day and daypart. Named after the daypart and the genres actually in it. */
    suspend fun daylist(
        model: TasteModel,
        favorites: List<Track>,
        recents: List<Track>,
        pool: List<Track>,
        bucket: TimeOfDayBucket,
        seed: Long
    ): Playlist? {
        val candidates = preferredUsable(pool, minResults = 6)
        if (candidates.isEmpty()) return null
        val ranked = model.rank(
            RankRequest(
                candidates,
                ctx(favorites, recents, seed + bucket.ordinal * 131L, DayPart.valueOf(bucket.name)),
                limit = 20,
                explore = ExploreConfig(strength = 0.25f),
                shelfId = "$DAYLIST:${bucket.name.lowercase(Locale.ROOT)}"
            )
        ).map { it.track }
        if (ranked.isEmpty()) return null
        val genres = ranked.take(8).map { MusicGenre.inferGenre(it).shortLabel }.distinct().take(2).joinToString(" & ")
        return Playlist(
            id = "daylist_${DailyFeedCoordinator.formatDateKey()}_${bucket.name.lowercase(Locale.ROOT)}",
            name = "Daylist • ${bucket.label}",
            description = "${genres.ifBlank { "Your mix" }} • ${topArtists(ranked)}",
            coverArtUrl = ranked.first().coverArtUrl,
            ownerName = "Updated ${bucket.label}",
            tracks = ranked
        )
    }

    /** "Inspired by" mix anchored on the latest likes: the ranker's graph and similarity features do the work. */
    suspend fun likedInspired(
        model: TasteModel,
        favorites: List<Track>,
        pool: List<Track>,
        limit: Int
    ): Pair<String, List<Track>> {
        if (favorites.isEmpty()) return "" to emptyList()
        val liked = favorites.mapTo(HashSet()) { TrackKey.of(it) }
        val candidates = usable(pool).filter { TrackKey.of(it) !in liked }
        if (candidates.isEmpty()) return "" to emptyList()
        val anchor = favorites.first()
        val ranked = model.rank(
            RankRequest(candidates, ctx(favorites, favorites.take(3), 0L), limit, shelfId = LIKED_INSPIRED)
        ).map { it.track }
        val label = if (favorites.size == 1) {
            "Inspired by ${anchor.title}"
        } else {
            "Inspired by ${anchor.title} & ${favorites.size - 1} more likes"
        }
        return label to ranked
    }

    private fun topArtists(tracks: List<Track>): String =
        tracks.map { EchoRecommendationEngine.primaryArtistOf(it.artistName) }.distinct().take(3).joinToString(", ")
}

package com.spotify.clone.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.model.Artist
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.mvi.UiEvent
import com.spotify.clone.core.mvi.UiState
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.profile.UserProfileManager
import com.spotify.clone.core.recommendation.AiDjState
import com.spotify.clone.core.notifications.EchoNotificationManager
import com.spotify.clone.core.recommendation.DailyFeedCoordinator
import com.spotify.clone.core.recommendation.DjPersona
import com.spotify.clone.core.recommendation.EchoAiDjEngine
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.EchoTasteMlModel
import com.spotify.clone.core.recommendation.MlTrackPrediction
import com.spotify.clone.core.recommendation.SongUpgradeEngine
import com.spotify.clone.core.recommendation.feed.FeedBuilders
import com.spotify.clone.core.recommendation.model.TrackKey
import com.spotify.clone.core.signals.ShelfImpression
import com.spotify.clone.core.signals.ShelfOutcome
import com.spotify.clone.core.signals.SignalStoreProvider
import com.spotify.clone.ui.podcast.PodcastProgressStore
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class HomeState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val dailyDateLabel: String = DailyFeedCoordinator.friendlyDateLabel(),
    val lastUpdatedDateKey: String = DailyFeedCoordinator.formatDateKey(),
    val recentlyPlayed: List<Track> = emptyList(),
    val favoriteTracks: List<Track> = emptyList(),
    /** "Made for you" tracks; [MlTrackPrediction.reasonTag] is the real reason the ranker gave. */
    val recommendedItems: List<MlTrackPrediction> = emptyList(),
    val recommendedTracks: List<Track> = emptyList(),
    val newSongsToday: List<Track> = emptyList(),
    val likedAnchorSubtitle: String = "",
    val likedInspiredTracks: List<Track> = emptyList(),
    val quickPicks: List<Playlist> = emptyList(),
    val featuredPlaylists: List<Playlist> = emptyList(),
    /** Discover Weekly, Release Radar, Daylist and Daily Mixes, already in [shelfOrder] order. */
    val madeForYouPlaylists: List<Playlist> = emptyList(),
    /** Bandit order of the made-for-you arms: `home:recs`, `daily_mix:N`, `discover_weekly`, ... */
    val shelfOrder: List<String> = emptyList(),
    val newAlbums: List<Playlist> = emptyList(),
    val aiDjState: AiDjState = AiDjState(),
    val trendingTracks: List<Track> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val selectedArtistTracks: List<Track> = emptyList()
) : UiState

sealed interface HomeEvent : UiEvent {
    data object Refresh : HomeEvent
    data object CheckDailyRollover : HomeEvent
    data object RunSongUpgrade : HomeEvent
    data class PlayTrack(val track: Track, val queue: List<Track>) : HomeEvent
    data class PlaySameGenreRadio(val track: Track) : HomeEvent
    data class PlayGenreRadio(val genre: MusicGenre) : HomeEvent
    data class PlayPlaylist(val playlist: Playlist) : HomeEvent
    data class StartArtistRadio(val artist: Artist) : HomeEvent
    data class DismissRecommendation(val track: Track) : HomeEvent
    data object LaunchAiDj : HomeEvent
    data class PromptAiDj(val prompt: String) : HomeEvent
    data class SelectDjPersona(val persona: DjPersona) : HomeEvent
    data object ToggleDjVoice : HomeEvent
    data object NextDjSegment : HomeEvent
    data object PlayDjSegment : HomeEvent
}

/** Bandit arm id of a generated playlist, or null for playlists that are not a ranked shelf. */
internal fun homeShelfId(playlist: Playlist): String? {
    val id = playlist.id
    return when {
        id.startsWith("daily_mix_discover_") -> "${FeedBuilders.DAILY_MIX}:discover"
        id.startsWith("daily_mix_") -> "${FeedBuilders.DAILY_MIX}:${id.removePrefix("daily_mix_").substringBefore('_')}"
        id.startsWith("discover_weekly_") -> FeedBuilders.DISCOVER_WEEKLY
        id.startsWith("release_radar_") -> FeedBuilders.RELEASE_RADAR
        id.startsWith("daylist_") -> "${FeedBuilders.DAYLIST}:${id.substringAfterLast('_')}"
        else -> null
    }
}

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = AudioRepository(application)
    private val musicController = MusicController.getInstance(application)
    private val signalStore by lazy { SignalStoreProvider.get(application) }

    private val _uiState = MutableStateFlow(HomeState())
    val uiState: StateFlow<HomeState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var upgradeJob: Job? = null
    private var midnightJob: Job? = null
    private var djJob: Job? = null
    private var lastCatalogPool: List<Track> = emptyList()
    private var lastRawPlaylists: List<Playlist> = emptyList()

    // Inputs of the last feed build. The feed is rebuilt only when these change meaningfully (audit 1.3).
    private var feedFavoriteIds: Set<String> = emptySet()
    private var feedRecentIds: Set<String> = emptySet()

    // Shelves whose impressions were already logged this session.
    private val shownShelves = HashSet<String>()

    private val engineReady = viewModelScope.async(Dispatchers.Default) {
        EchoRecommendationEngine.init(application)
    }

    private data class NetworkCatalogBundle(
        val playlists: List<Playlist>,
        val artists: List<Artist>,
        val rawNewSongs: List<Track>,
        val selectedArtistSongs: List<Track>,
        val topTracks: List<Track>,
        val newAlbums: List<Playlist>
    )

    companion object {
        @Volatile
        private var cachedHomeState: HomeState? = null
        @Volatile
        private var cachedDateKey: String? = null
        private val prewarmStarted = AtomicBoolean(false)
        private val prewarmScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        @Volatile
        private var prewarmCatalogDeferred: Deferred<NetworkCatalogBundle>? = null

        fun clearSessionCache() {
            cachedHomeState = null
            cachedDateKey = null
            prewarmCatalogDeferred = null
        }

        fun prewarm(application: Application) {
            if (!prewarmStarted.compareAndSet(false, true)) return
            UserProfileManager.init(application)
            if (!UserProfileManager.hasCompletedOnboarding.value) {
                EchoRecommendationEngine.init(application)
                return
            }
            prewarmCatalogDeferred = prewarmScope.async {
                val todayKey = DailyFeedCoordinator.formatDateKey()
                HomeSectionsManager.init(application)
                PodcastProgressStore.init(application)
                EchoRecommendationEngine.init(application)

                if (cachedHomeState == null) {
                    HomeFeedDiskCache.load(application)?.let { (dateKey, state) ->
                        cachedHomeState = state
                        cachedDateKey = dateKey
                        AudioRepository.registerGeneratedPlaylists(
                            state.featuredPlaylists + state.madeForYouPlaylists + state.newAlbums
                        )
                    }
                }

                val repo = AudioRepository(application)
                val recent = runCatching { repo.getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
                val favorites = runCatching { repo.getFavoriteTracks().first() }.getOrDefault(emptyList())
                val rankedGenres = EchoTasteMlModel.getRankedPreferredGenres(favorites, recent)
                val preferredLangs = EchoRecommendationEngine.getOnboardedLanguages()
                AudioRepository.invalidateDailyCacheIfNewDay(todayKey)
                fetchNetworkCatalog(repo, preferredLangs, rankedGenres)
            }
        }

        private suspend fun fetchNetworkCatalog(
            repository: AudioRepository,
            preferredLangs: Set<String>,
            rankedGenres: List<MusicGenre>
        ): NetworkCatalogBundle = kotlinx.coroutines.coroutineScope {
            val preferredArtists = EchoRecommendationEngine.getOnboardedArtists()
            val preferredMoods = EchoRecommendationEngine.getOnboardedMoods()
            val explicitGenres = EchoRecommendationEngine.getOnboardedGenres().toList()
            val activeGenres = (explicitGenres + rankedGenres).distinct()
            val playlistsDeferred = async {
                withTimeoutOrNull(4_200L) {
                    repository.getHomePlaylists(
                        preferredLanguages = preferredLangs,
                        preferredGenres = activeGenres,
                        preferredArtists = preferredArtists,
                        preferredMoods = preferredMoods
                    )
                } ?: SampleCatalog.samplePlaylists.filter { it.id != "pl_liked_songs" }
            }
            val artistsDeferred = async {
                withTimeoutOrNull(2_600L) { repository.getHomeArtists() }
                    ?: SampleCatalog.sampleArtists
            }
            val selectedArtistSongsDeferred = async {
                withTimeoutOrNull(3_600L) {
                    repository.getTracksForArtists(preferredArtists.take(8), perArtistLimit = 8)
                } ?: emptyList()
            }
            val newSongsDeferred = async {
                withTimeoutOrNull(4_800L) {
                    repository.getDailyNewSongsFeed(
                        preferredLanguages = preferredLangs,
                        preferredGenres = activeGenres,
                        preferredArtists = preferredArtists,
                        preferredMoods = preferredMoods
                    )
                } ?: emptyList()
            }
            val topTracksDeferred = async {
                withTimeoutOrNull(2_800L) { repository.getDailyTop100() } ?: emptyList()
            }
            val newAlbumsDeferred = async {
                withTimeoutOrNull(2_800L) { repository.getNewAlbums() } ?: emptyList()
            }
            NetworkCatalogBundle(
                playlists = playlistsDeferred.await(),
                artists = artistsDeferred.await(),
                rawNewSongs = newSongsDeferred.await(),
                selectedArtistSongs = selectedArtistSongsDeferred.await(),
                topTracks = topTracksDeferred.await().ifEmpty { SampleCatalog.sampleTracks },
                newAlbums = newAlbumsDeferred.await()
            )
        }

        /** Fresh plays since the last build that justify re-ranking the feed. */
        private const val RECENT_PLAYS_TO_RECOMPUTE = 8
        private const val TASTE_DEBOUNCE_MS = 2_000L
        private const val IMPRESSION_TRACKS = 6

        private val TITLE_BRACKET_REGEX = Regex("(?i)\\(.*?\\)|\\[.*?\\]")
        private val TITLE_SUFFIX_REGEX = Regex("(?i)\\s*-\\s*(?:from|remastered|single|live|acoustic).*$")
        private val NON_ALNUM_SPACE_REGEX = Regex("[^a-z0-9\\s]")
        private val MULTI_SPACE_REGEX = Regex("\\s+")
    }

    init {
        observeTasteStreams()
        scheduleMidnightRollover()

        val todayKey = DailyFeedCoordinator.formatDateKey()
        val cached = cachedHomeState
        if (cached != null) {
            _uiState.value = cached.copy(isLoading = false, isRefreshing = false)
            AudioRepository.registerGeneratedPlaylists(
                cached.featuredPlaylists + cached.madeForYouPlaylists + cached.newAlbums
            )
            if (cachedDateKey != todayKey || DailyFeedCoordinator.needsDailyRefresh() || prewarmCatalogDeferred != null) {
                loadHomeData(backgroundRefresh = true, forceRefresh = cachedDateKey != todayKey)
            }
        } else {
            loadHomeData(backgroundRefresh = false, forceRefresh = DailyFeedCoordinator.needsDailyRefresh())
        }
    }

    /** Logs the shelf as shown, once per session. [tracks] are what the shelf offers, best first. */
    fun onShelfShown(shelfId: String, tracks: List<Track>) {
        if (tracks.isEmpty() || !shownShelves.add(shelfId)) return
        viewModelScope.launch(Dispatchers.Default) {
            val now = System.currentTimeMillis()
            try {
                signalStore.recordImpressions(
                    tracks.take(IMPRESSION_TRACKS).mapIndexed { i, t -> ShelfImpression(shelfId, TrackKey.of(t), now, i) }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Signals are best effort; never break Home for them.
            }
        }
    }

    /** Playlist cards are shelves too: log each ranked playlist through its own arm. */
    fun onPlaylistsShown(playlists: List<Playlist>) {
        playlists.forEach { p -> homeShelfId(p)?.let { onShelfShown(it, p.tracks) } }
    }

    /** A tap or play on [track] from [shelfId]. */
    fun onShelfOutcome(shelfId: String?, track: Track?) {
        if (shelfId == null || track == null) return
        viewModelScope.launch(Dispatchers.Default) {
            try {
                signalStore.recordShelfOutcome(shelfId, TrackKey.of(track), ShelfOutcome.PLAYED)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    @OptIn(FlowPreview::class)
    private fun observeTasteStreams() {
        viewModelScope.launch {
            combine(
                repository.getRecentlyPlayedTracks(),
                repository.getFavoriteTracks()
            ) { recent, favorites -> recent to favorites }
                .debounce(TASTE_DEBOUNCE_MS)
                .collect { (recent, favorites) ->
                    // The first full build belongs to loadHomeData.
                    if (lastCatalogPool.isEmpty()) {
                        _uiState.update { it.copy(recentlyPlayed = recent, favoriteTracks = favorites) }
                        return@collect
                    }
                    val favoriteIds = favorites.mapTo(HashSet()) { it.id }
                    val freshPlays = recent.count { it.id !in feedRecentIds }
                    if (favoriteIds == feedFavoriteIds && freshPlays < RECENT_PLAYS_TO_RECOMPUTE) return@collect
                    rebuildFeedFromTaste(recent, favorites)
                }
        }
        viewModelScope.launch {
            combine(
                UserProfileManager.favoriteArtists,
                UserProfileManager.preferredGenres,
                UserProfileManager.preferredMoods,
                UserProfileManager.preferredLanguages
            ) { artists, genres, moods, langs -> listOf(artists, genres, moods, langs) }
                .debounce(400L)
                .collect {
                    if (!UserProfileManager.hasCompletedOnboarding.value) return@collect
                    val profileArtists = UserProfileManager.favoriteArtists.value
                    EchoRecommendationEngine.syncSelectedArtists(profileArtists)
                    AudioRepository.forceInvalidateHomeCache()

                    if (lastCatalogPool.isEmpty() && _uiState.value.featuredPlaylists.isEmpty()) return@collect

                    val missingArtists = profileArtists.filter { art ->
                        val targetSet = setOf(art)
                        val countInPool = (lastCatalogPool + _uiState.value.selectedArtistTracks)
                            .count { tr -> EchoRecommendationEngine.matchesSelectedArtist(tr, targetSet) }
                        countInPool < 3
                    }
                    if (missingArtists.isNotEmpty()) {
                        val fetched = withContext(Dispatchers.IO) {
                            runCatching {
                                withTimeoutOrNull(3_400L) {
                                    repository.getTracksForArtists(missingArtists, perArtistLimit = 8)
                                }
                            }.getOrNull().orEmpty()
                        }
                        if (fetched.isNotEmpty()) {
                            lastCatalogPool = (fetched + lastCatalogPool).distinctBy { homeSongKey(it) }
                        }
                    }

                    val recent = runCatching { repository.getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
                    val favorites = runCatching { repository.getFavoriteTracks().first() }.getOrDefault(emptyList())
                    rebuildFeedFromTaste(recent, favorites)
                }
        }
    }

    /** Clears stale pre-onboarding UI state and reloads Home from the user's current selections. */
    fun resetAndRefresh() {
        loadJob?.cancel()
        clearSessionCache()
        AudioRepository.forceInvalidateHomeCache()
        FeedBuilders.resetCaches()
        lastCatalogPool = emptyList()
        lastRawPlaylists = emptyList()
        feedFavoriteIds = emptySet()
        feedRecentIds = emptySet()
        _uiState.value = HomeState(isLoading = true)
        loadHomeData(backgroundRefresh = false, forceRefresh = true)
    }

    private suspend fun rebuildFeedFromTaste(recent: List<Track>, favorites: List<Track>) {
        engineReady.await()
        val snapshot = _uiState.value
        val result = withContext(Dispatchers.Default) {
            val upgradedRecent = SongUpgradeEngine.upgradeCatalogFast(recent)
            val upgradedFavs = SongUpgradeEngine.upgradeCatalogFast(favorites)
            val favIds = upgradedFavs.mapTo(HashSet()) { it.id }
            val syncFav: (Track) -> Track = { t ->
                val isFav = t.id in favIds
                if (t.isFavorite == isFav) t else t.copy(isFavorite = isFav)
            }
            val pool = (EchoRecommendationEngine.getOnboardedSongTracks() +
                lastCatalogPool +
                snapshot.selectedArtistTracks +
                snapshot.newSongsToday +
                snapshot.trendingTracks +
                snapshot.featuredPlaylists.flatMap { it.tracks }).distinctBy { homeSongKey(it) }.map(syncFav)
            val selectedArtistTracks = EchoRecommendationEngine.extractSelectedArtistTracks(
                pool = pool,
                limit = 20
            ).map(syncFav)
            val artistSeededPool = (selectedArtistTracks + EchoRecommendationEngine.filterByUserPreferences(pool, minResults = 8))
                .distinctBy { homeSongKey(it) }
            val feed = computeFeed(
                recent = upgradedRecent,
                favorites = upgradedFavs,
                pool = artistSeededPool.ifEmpty { pool },
                newSongs = (selectedArtistTracks + snapshot.newSongsToday.map(syncFav)).distinctBy { homeSongKey(it) },
                trending = snapshot.trendingTracks.map(syncFav),
            )
            val optimizedRaw = EchoRecommendationEngine.getOptimizedHomeArtists(
                recentlyPlayed = upgradedRecent,
                favorites = upgradedFavs,
                limit = 16
            )
            val optimizedArtists = if (optimizedRaw.size >= 8 || EchoRecommendationEngine.getOnboardedArtists().isNotEmpty()) {
                optimizedRaw.take(18)
            } else {
                (optimizedRaw + snapshot.artists).distinctBy { it.name.lowercase(Locale.ROOT).trim() }.take(18)
            }
            listOf(feed, upgradedFavs, optimizedArtists, selectedArtistTracks)
        }
        @Suppress("UNCHECKED_CAST")
        val feed = result[0] as Feed
        @Suppress("UNCHECKED_CAST")
        val upgradedFavs = result[1] as List<Track>
        @Suppress("UNCHECKED_CAST")
        val optimizedArtists = result[2] as List<Artist>
        @Suppress("UNCHECKED_CAST")
        val selectedArtistTracks = result[3] as List<Track>
        markFeedInputs(recent, upgradedFavs)
        _uiState.update { current ->
            current.copy(
                recentlyPlayed = feed.deduped.recent,
                favoriteTracks = upgradedFavs,
                newSongsToday = feed.deduped.newSongs.ifEmpty { current.newSongsToday },
                trendingTracks = feed.deduped.trending.ifEmpty { current.trendingTracks },
                recommendedItems = feed.deduped.recs,
                recommendedTracks = feed.deduped.recs.map { it.track },
                likedAnchorSubtitle = feed.likedLabel,
                likedInspiredTracks = feed.deduped.liked,
                quickPicks = feed.quickPicks,
                featuredPlaylists = (feed.madeForYou + lastRawPlaylists).distinctBy { it.id },
                madeForYouPlaylists = feed.madeForYou,
                shelfOrder = feed.shelfOrder,
                artists = optimizedArtists.ifEmpty { current.artists },
                selectedArtistTracks = selectedArtistTracks
            )
        }
    }

    private fun markFeedInputs(recent: List<Track>, favorites: List<Track>) {
        feedRecentIds = recent.mapTo(HashSet()) { it.id }
        feedFavoriteIds = favorites.mapTo(HashSet()) { it.id }
    }

    private class Feed(
        val deduped: DedupedHomeShelves,
        val likedLabel: String,
        val madeForYou: List<Playlist>,
        val quickPicks: List<Playlist>,
        val shelfOrder: List<String>,
    )

    /**
     * One ranking pass for every Home shelf, off the main thread. Discover Weekly and Release Radar come
     * from the engine (weekly, honest); the shelf order comes from the bandit over past outcomes.
     */
    private suspend fun computeFeed(
        recent: List<Track>,
        favorites: List<Track>,
        pool: List<Track>,
        newSongs: List<Track>,
        trending: List<Track>,
    ): Feed = withContext(Dispatchers.Default) {
        val seed = DailyFeedCoordinator.dailySeed()
        val recsRaw = EchoRecommendationEngine.homeRecommendationsAsync(recent, favorites, pool, limit = 36, dailySeed = seed)
        val (likedLabel, likedRaw) = EchoRecommendationEngine.likedInspiredMixAsync(favorites, pool, limit = 30)
        val dailyMixes = EchoRecommendationEngine.dailyMixesAsync(recent, favorites, pool, seed)
        val daylist = EchoRecommendationEngine.generateDaylistPlaylist(
            recentlyPlayed = recent,
            favorites = favorites,
            catalogPool = pool,
            dailySeed = seed
        )
        val discoverWeekly = EchoRecommendationEngine.discoverWeekly(recent, favorites, pool)
        val releaseRadar = EchoRecommendationEngine.releaseRadar(recent, favorites, pool)

        val playlists = (listOfNotNull(discoverWeekly, releaseRadar, daylist) + dailyMixes).distinctBy { it.id }
        val arms = playlists.mapNotNull { homeShelfId(it) } +
            listOfNotNull(
                FeedBuilders.HOME.takeIf { recsRaw.isNotEmpty() },
                FeedBuilders.LIKED_INSPIRED.takeIf { likedRaw.isNotEmpty() },
            )
        val order = EchoRecommendationEngine.orderShelves(arms, signalStore, seed = seed)
        val madeForYou = playlists.sortedBy { order.indexOf(homeShelfId(it)) }
        AudioRepository.registerGeneratedPlaylists(madeForYou)

        Feed(
            deduped = deduplicateHomeShelves(recent, recsRaw, newSongs, likedRaw, trending),
            likedLabel = likedLabel,
            madeForYou = madeForYou,
            quickPicks = buildQuickPicks(favorites, dailyMixes, lastRawPlaylists),
            shelfOrder = order,
        )
    }

    private fun scheduleMidnightRollover() {
        midnightJob?.cancel()
        midnightJob = viewModelScope.launch {
            while (isActive) {
                val waitMs = DailyFeedCoordinator.msUntilNextMidnight()
                delay(waitMs)
                if (DailyFeedCoordinator.checkDayRollover()) {
                    loadHomeData(backgroundRefresh = true, forceRefresh = true)
                    EchoNotificationManager.showDiscoverRecommendation(
                        getApplication(),
                        title = "Your Daily Mixes Are Ready",
                        body = "Fresh mixes, Daylist, and Release Radar curated for ${DailyFeedCoordinator.friendlyDateLabel()}.",
                        deepLink = "discover"
                    )
                }
            }
        }
    }

    private data class DedupedHomeShelves(
        val recent: List<Track>,
        val recs: List<MlTrackPrediction>,
        val newSongs: List<Track>,
        val liked: List<Track>,
        val trending: List<Track>
    )

    private fun deduplicateHomeShelves(
        recent: List<Track>,
        recs: List<MlTrackPrediction>,
        newSongs: List<Track>,
        liked: List<Track>,
        trending: List<Track>
    ): DedupedHomeShelves {
        val totalDistinct = (recent + recs.map { it.track } + newSongs + liked + trending)
            .distinctBy { homeSongKey(it) }
            .size
        val perShelfCap = when {
            totalDistinct >= 70 -> 12
            totalDistinct >= 45 -> 8
            else -> 6
        }

        val seenKeys = HashSet<String>()
        val seenIds = HashSet<String>()

        fun accept(track: Track): Boolean {
            val key = homeSongKey(track)
            if (track.id in seenIds || key in seenKeys) return false
            seenIds.add(track.id)
            seenKeys.add(key)
            return true
        }

        return DedupedHomeShelves(
            recent = recent.filter { accept(it) }.take(perShelfCap),
            recs = recs.filter { accept(it.track) }.take(perShelfCap),
            newSongs = newSongs.filter { accept(it) }.take(perShelfCap),
            liked = liked.filter { accept(it) }.take(perShelfCap),
            trending = trending.filter { accept(it) }.take(perShelfCap),
        )
    }

    private fun homeSongKey(track: Track): String {
        val cleanTitle = track.title.trim().lowercase(Locale.ROOT)
            .replace(TITLE_BRACKET_REGEX, "")
            .replace(TITLE_SUFFIX_REGEX, "")
            .replace(NON_ALNUM_SPACE_REGEX, "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        val cleanArtist = EchoRecommendationEngine.primaryArtistOf(track.artistName)
            .lowercase(Locale.ROOT)
            .replace(NON_ALNUM_SPACE_REGEX, "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        return "$cleanTitle|$cleanArtist"
    }

    private fun buildQuickPicks(
        favorites: List<Track>,
        dailyMixes: List<Playlist>,
        rawPlaylists: List<Playlist>
    ): List<Playlist> {
        val likedTile = if (favorites.isNotEmpty()) {
            Playlist(
                id = "pl_liked_songs",
                name = "Liked Songs (${favorites.size})",
                description = "Your favorite tracks",
                coverArtUrl = favorites.first().coverArtUrl,
                ownerName = "You",
                tracks = favorites
            )
        } else null
        val discoverTile = dailyMixes.firstOrNull { it.id.startsWith("daily_mix_discover_") }
        val otherMixes = dailyMixes.filter { it.id != discoverTile?.id }
        return (listOfNotNull(likedTile, discoverTile) + otherMixes + rawPlaylists)
            .distinctBy { it.id }
            .take(6)
    }

    private fun loadHomeData(backgroundRefresh: Boolean, forceRefresh: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val todayKey = DailyFeedCoordinator.formatDateKey()
            AudioRepository.invalidateDailyCacheIfNewDay(todayKey)
            if (forceRefresh) {
                AudioRepository.forceInvalidateHomeCache()
                prewarmCatalogDeferred = null
            }

            // Stage 0: Fast disk cache hydrate (<20 ms) so cold start never stalls on a skeleton.
            if (!forceRefresh && !backgroundRefresh && _uiState.value.featuredPlaylists.isEmpty()) {
                val disk = withContext(Dispatchers.IO) { HomeFeedDiskCache.load(getApplication()) }
                if (disk != null) {
                    val (_, diskState) = disk
                    AudioRepository.registerGeneratedPlaylists(
                        diskState.featuredPlaylists + diskState.madeForYouPlaylists + diskState.newAlbums
                    )
                    _uiState.value = diskState.copy(isLoading = false, isRefreshing = false)
                    cachedHomeState = _uiState.value
                } else {
                    _uiState.update { it.copy(isLoading = true, errorMessage = null) }
                }
            } else if (!backgroundRefresh && _uiState.value.featuredPlaylists.isEmpty()) {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            } else if (!backgroundRefresh) {
                _uiState.update { it.copy(isRefreshing = true, errorMessage = null) }
            }

            try {
                engineReady.await()
                val recent = runCatching { repository.getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
                val favorites = runCatching { repository.getFavoriteTracks().first() }.getOrDefault(emptyList())
                val customAlbums = runCatching { repository.getCustomAlbumsFlow().first() }.getOrDefault(emptyList())

                // Stage 1: First-launch / post-onboarding local seed paint (<80 ms).
                if (forceRefresh || _uiState.value.featuredPlaylists.isEmpty()) {
                    val persisted = runCatching { repository.getAllPersistedTracks() }.getOrDefault(emptyList())
                    val localPlaylists = SampleCatalog.samplePlaylists.filter { it.id != "pl_liked_songs" }
                    val stage1Data = withContext(Dispatchers.Default) {
                        val rawAll = SongUpgradeEngine.upgradeCatalogFast(
                            (EchoRecommendationEngine.getOnboardedSongTracks() +
                                persisted +
                                WorldOnboardingCatalog.allOnboardingTracks() +
                                SampleCatalog.sampleTracks)
                        ).distinctBy { homeSongKey(it) }
                        val localSelectedArtistTracks = EchoRecommendationEngine.extractSelectedArtistTracks(rawAll, limit = 18)
                        val filteredLocal = (localSelectedArtistTracks + EchoRecommendationEngine.filterByUserPreferences(rawAll, minResults = 12))
                            .distinctBy { homeSongKey(it) }
                        localSelectedArtistTracks to filteredLocal
                    }
                    val localSelectedArtistTracks = stage1Data.first
                    val localSeedTracks = stage1Data.second
                    lastRawPlaylists = localPlaylists
                    val localFeed = computeFeed(
                        recent = recent,
                        favorites = favorites,
                        pool = localSeedTracks,
                        newSongs = (localSelectedArtistTracks + localSeedTracks).distinctBy { homeSongKey(it) }.take(24),
                        trending = localSeedTracks.take(15),
                    )
                    val localArtists = withContext(Dispatchers.Default) {
                        val optimized = EchoRecommendationEngine.getOptimizedHomeArtists(recent, favorites, 18)
                        if (optimized.size >= 8 || EchoRecommendationEngine.getOnboardedLanguages().isNotEmpty() ||
                            EchoRecommendationEngine.getOnboardedArtists().isNotEmpty()
                        ) {
                            optimized.take(18)
                        } else {
                            (optimized + SampleCatalog.sampleArtists)
                                .distinctBy { it.name.lowercase(Locale.ROOT).trim() }
                                .take(18)
                        }
                    }
                    lastCatalogPool = localSeedTracks
                    _uiState.update { current ->
                        current.copy(
                            isLoading = false,
                            isRefreshing = forceRefresh,
                            errorMessage = null,
                            dailyDateLabel = DailyFeedCoordinator.friendlyDateLabel(),
                            lastUpdatedDateKey = todayKey,
                            recentlyPlayed = localFeed.deduped.recent,
                            favoriteTracks = favorites,
                            recommendedItems = localFeed.deduped.recs,
                            recommendedTracks = localFeed.deduped.recs.map { it.track },
                            newSongsToday = localFeed.deduped.newSongs,
                            likedAnchorSubtitle = localFeed.likedLabel,
                            likedInspiredTracks = localFeed.deduped.liked,
                            quickPicks = localFeed.quickPicks,
                            featuredPlaylists = (localFeed.madeForYou + localPlaylists).distinctBy { it.id },
                            madeForYouPlaylists = localFeed.madeForYou,
                            shelfOrder = localFeed.shelfOrder,
                            trendingTracks = localFeed.deduped.trending,
                            newAlbums = customAlbums.ifEmpty { localPlaylists.drop(1) },
                            artists = localArtists,
                            selectedArtistTracks = localSelectedArtistTracks
                        )
                    }
                }

                // Stage 2: Parallel network hydration (or reuse prewarmed in-flight requests from Splash).
                val rankedGenres = withContext(Dispatchers.Default) {
                    EchoTasteMlModel.getRankedPreferredGenres(favorites, recent)
                }
                val preferredLangs = EchoRecommendationEngine.getOnboardedLanguages()

                val networkBundle = prewarmCatalogDeferred?.let { deferred ->
                    prewarmCatalogDeferred = null
                    deferred.await()
                } ?: withContext(Dispatchers.IO) {
                    fetchNetworkCatalog(repository, preferredLangs, rankedGenres)
                }

                val playlists = networkBundle.playlists
                val artists = networkBundle.artists
                val rawNewSongs = networkBundle.rawNewSongs
                val selectedArtistSongs = networkBundle.selectedArtistSongs
                val topTracks = networkBundle.topTracks
                val newAlbums = networkBundle.newAlbums

                lastRawPlaylists = playlists
                val todaySeed = DailyFeedCoordinator.dailySeed(todayKey)
                val favIds = favorites.mapTo(HashSet()) { it.id }
                val syncFav: (Track) -> Track = { t ->
                    val fav = t.id in favIds
                    if (t.isFavorite == fav) t else t.copy(isFavorite = fav)
                }
                val prepared = withContext(Dispatchers.Default) {
                    val onboardTracks = EchoRecommendationEngine.filterByUserPreferences(
                        WorldOnboardingCatalog.allOnboardingTracks(),
                        minResults = 8
                    )
                    val combinedPool = SongUpgradeEngine.upgradeCatalogFast(
                        selectedArtistSongs +
                            EchoRecommendationEngine.getOnboardedSongTracks() +
                            rawNewSongs +
                            playlists.flatMap { it.tracks } +
                            onboardTracks +
                            newAlbums.flatMap { it.tracks } +
                            topTracks +
                            SampleCatalog.sampleTracks
                    ).distinctBy { homeSongKey(it) }.map(syncFav)
                    val selectedArtistTracks = EchoRecommendationEngine.extractSelectedArtistTracks(
                        pool = (selectedArtistSongs + combinedPool).distinctBy { homeSongKey(it) },
                        limit = 20
                    ).map(syncFav)
                    val preferredNewCandidates = (selectedArtistTracks + EchoRecommendationEngine.filterByUserPreferences(
                        (selectedArtistSongs + rawNewSongs + onboardTracks).ifEmpty { topTracks },
                        minResults = 10
                    )).distinctBy { homeSongKey(it) }
                    val mlNewSongs = (selectedArtistTracks.take(10) + EchoTasteMlModel.rankCandidatesWithMl(
                        candidates = preferredNewCandidates,
                        favorites = favorites,
                        recentlyPlayed = recent,
                        limit = 34,
                        dailySeed = todaySeed
                    ).map { syncFav(it.track) }).distinctBy { homeSongKey(it) }
                    val syncedTrending = EchoRecommendationEngine.filterByUserPreferences(
                        SongUpgradeEngine.upgradeCatalogFast(topTracks + onboardTracks),
                        minResults = 10
                    ).map(syncFav)
                    val alignedNewAlbums = (customAlbums + newAlbums)
                        .map { EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(it) }
                        .distinctBy { it.name.lowercase().trim() }
                    listOf(combinedPool, mlNewSongs, syncedTrending, alignedNewAlbums, selectedArtistTracks)
                }
                @Suppress("UNCHECKED_CAST")
                val combinedPool = prepared[0] as List<Track>
                @Suppress("UNCHECKED_CAST")
                val mlNewSongs = prepared[1] as List<Track>
                @Suppress("UNCHECKED_CAST")
                val syncedTrending = prepared[2] as List<Track>
                @Suppress("UNCHECKED_CAST")
                val alignedNewAlbums = prepared[3] as List<Playlist>
                @Suppress("UNCHECKED_CAST")
                val selectedArtistTracks = prepared[4] as List<Track>

                val feed = computeFeed(
                    recent = recent,
                    favorites = favorites,
                    pool = combinedPool,
                    newSongs = mlNewSongs,
                    trending = syncedTrending,
                )
                markFeedInputs(recent, favorites)
                lastCatalogPool = combinedPool
                AudioRepository.registerGeneratedPlaylists(feed.madeForYou + playlists + alignedNewAlbums)

                _uiState.update { current ->
                    current.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = null,
                        dailyDateLabel = DailyFeedCoordinator.friendlyDateLabel(),
                        lastUpdatedDateKey = todayKey,
                        recentlyPlayed = feed.deduped.recent,
                        favoriteTracks = favorites,
                        recommendedItems = feed.deduped.recs,
                        recommendedTracks = feed.deduped.recs.map { it.track },
                        newSongsToday = feed.deduped.newSongs,
                        likedAnchorSubtitle = feed.likedLabel,
                        likedInspiredTracks = feed.deduped.liked,
                        quickPicks = feed.quickPicks,
                        featuredPlaylists = (feed.madeForYou + playlists).distinctBy { it.id },
                        madeForYouPlaylists = feed.madeForYou,
                        shelfOrder = feed.shelfOrder,
                        trendingTracks = feed.deduped.trending,
                        newAlbums = alignedNewAlbums.ifEmpty { playlists.drop(2) },
                        artists = artists,
                        selectedArtistTracks = selectedArtistTracks
                    )
                }

                DailyFeedCoordinator.markDailyRefreshed()
                val snapshot = _uiState.value
                cachedHomeState = snapshot
                cachedDateKey = todayKey
                withContext(Dispatchers.IO) {
                    HomeFeedDiskCache.save(getApplication(), todayKey, snapshot)
                }

                // Stage 3: background song upgrade pass (stream + metadata, persisted to Room).
                triggerBackgroundSongUpgrade(
                    candidates = feed.deduped.newSongs + favorites + feed.deduped.recent + feed.deduped.recs.map { it.track }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = if (it.featuredPlaylists.isEmpty()) "Could not load catalog. Tap to retry." else null
                    )
                }
            }
        }
    }

    private fun triggerBackgroundSongUpgrade(candidates: List<Track>) {
        if (upgradeJob?.isActive == true) return
        upgradeJob = viewModelScope.launch {
            val persisted = runCatching { repository.getAllPersistedTracks() }.getOrDefault(emptyList())
            val toUpgrade = (candidates + persisted).distinctBy { it.id }
            val newlyUpgraded = SongUpgradeEngine.upgradeTracksDeep(
                tracks = toUpgrade,
                maxConcurrentBatch = 10,
                onTrackUpgraded = { upgraded ->
                    runCatching { repository.persistUpgradedTrack(upgraded) }
                }
            )
            if (newlyUpgraded.isNotEmpty()) {
                val upgradedMap = newlyUpgraded.associateBy { it.id }
                _uiState.update { current ->
                    val replaceIfUpgraded: (Track) -> Track = { t -> upgradedMap[t.id] ?: t }
                    current.copy(
                        newSongsToday = current.newSongsToday.map(replaceIfUpgraded),
                        recommendedItems = current.recommendedItems.map { pred ->
                            pred.copy(track = replaceIfUpgraded(pred.track))
                        },
                        recommendedTracks = current.recommendedTracks.map(replaceIfUpgraded),
                        likedInspiredTracks = current.likedInspiredTracks.map(replaceIfUpgraded),
                        trendingTracks = current.trendingTracks.map(replaceIfUpgraded),
                    )
                }
                cachedHomeState = _uiState.value
            }
        }
    }

    fun dispatch(event: HomeEvent) {
        when (event) {
            is HomeEvent.Refresh -> loadHomeData(backgroundRefresh = false, forceRefresh = true)
            is HomeEvent.CheckDailyRollover -> {
                if (loadJob?.isActive != true && DailyFeedCoordinator.checkDayRollover()) {
                    loadHomeData(backgroundRefresh = true, forceRefresh = true)
                    EchoNotificationManager.showDiscoverRecommendation(
                        getApplication(),
                        title = "Your Daily Mixes Are Ready",
                        body = "Fresh mixes, Daylist, and Release Radar curated for ${DailyFeedCoordinator.friendlyDateLabel()}.",
                        deepLink = "discover"
                    )
                }
            }
            is HomeEvent.RunSongUpgrade -> {
                val current = _uiState.value
                val pool = current.newSongsToday + current.favoriteTracks + current.recentlyPlayed + current.trendingTracks
                upgradeJob?.cancel()
                triggerBackgroundSongUpgrade(pool)
            }
            is HomeEvent.PlayTrack -> {
                val alignedQueue = musicController.filterQueueForSeedSong(event.track, event.queue)
                musicController.playTrack(event.track, alignedQueue)
            }
            is HomeEvent.PlaySameGenreRadio -> musicController.playSameGenreRadio(event.track)
            is HomeEvent.PlayGenreRadio -> musicController.playGenreRadio(event.genre)
            is HomeEvent.PlayPlaylist -> {
                if (event.playlist.tracks.isNotEmpty()) {
                    musicController.playTrack(event.playlist.tracks.first(), event.playlist.tracks)
                } else {
                    viewModelScope.launch {
                        val resolved = runCatching { repository.getPlaylistById(event.playlist.id) }.getOrNull()
                        val tracks = resolved?.tracks?.takeIf { it.isNotEmpty() }
                            ?: runCatching { repository.search(event.playlist.name) }.getOrDefault(emptyList())
                        if (tracks.isNotEmpty()) {
                            musicController.playTrack(tracks.first(), tracks)
                        }
                    }
                }
            }
            is HomeEvent.StartArtistRadio -> {
                viewModelScope.launch {
                    val tracks = runCatching { repository.getArtistTracks(event.artist.name, limit = 15) }
                        .getOrDefault(emptyList())
                    if (tracks.isNotEmpty()) {
                        musicController.playSameGenreRadio(tracks.first())
                    }
                }
            }
            // The options sheet already told the engine; this only drops the track from the shelves.
            is HomeEvent.DismissRecommendation -> {
                _uiState.update { cur ->
                    val notDismissed: (Track) -> Boolean = { it.id != event.track.id }
                    cur.copy(
                        recommendedItems = cur.recommendedItems.filter { notDismissed(it.track) },
                        recommendedTracks = cur.recommendedTracks.filter(notDismissed),
                        newSongsToday = cur.newSongsToday.filter(notDismissed),
                        likedInspiredTracks = cur.likedInspiredTracks.filter(notDismissed),
                    )
                }
            }
            is HomeEvent.LaunchAiDj -> rebuildAndActivateDj(customPrompt = _uiState.value.aiDjState.lastPrompt, playImmediately = false)
            is HomeEvent.PromptAiDj -> rebuildAndActivateDj(customPrompt = event.prompt, playImmediately = true)
            is HomeEvent.SelectDjPersona -> {
                _uiState.update { it.copy(aiDjState = it.aiDjState.copy(selectedPersona = event.persona)) }
                rebuildAndActivateDj(customPrompt = _uiState.value.aiDjState.lastPrompt, playImmediately = false)
            }
            is HomeEvent.ToggleDjVoice -> {
                val nowVoice = !_uiState.value.aiDjState.voiceEnabled
                if (!nowVoice) EchoAiDjEngine.stopSpeaking()
                _uiState.update { it.copy(aiDjState = it.aiDjState.copy(voiceEnabled = nowVoice)) }
            }
            is HomeEvent.NextDjSegment -> {
                val dj = _uiState.value.aiDjState
                if (dj.segments.isNotEmpty()) {
                    val nextIdx = (dj.activeSegmentIndex + 1) % dj.segments.size
                    _uiState.update { it.copy(aiDjState = it.aiDjState.copy(activeSegmentIndex = nextIdx)) }
                    playActiveDjBlock(playAudio = true)
                }
            }
            is HomeEvent.PlayDjSegment -> playActiveDjBlock(playAudio = true)
        }
    }

    private fun rebuildAndActivateDj(customPrompt: String, playImmediately: Boolean) {
        EchoAiDjEngine.initTts(getApplication())
        djJob?.cancel()
        djJob = viewModelScope.launch {
            val current = _uiState.value
            val pool = (lastCatalogPool + current.recommendedTracks + current.newSongsToday + current.trendingTracks + SampleCatalog.sampleTracks)
                .distinctBy { it.id }
            val segments = EchoAiDjEngine.buildDjSessionAsync(
                persona = current.aiDjState.selectedPersona,
                userName = UserProfileManager.userName.value,
                favorites = current.favoriteTracks,
                recentlyPlayed = current.recentlyPlayed,
                catalogPool = pool,
                customPrompt = customPrompt
            )
            _uiState.update {
                it.copy(
                    aiDjState = it.aiDjState.copy(
                        isActive = true,
                        activeSegmentIndex = 0,
                        segments = segments,
                        lastPrompt = customPrompt
                    )
                )
            }
            if (playImmediately) {
                playActiveDjBlock(playAudio = true)
                val firstSeg = segments.firstOrNull()
                if (firstSeg != null) {
                    EchoNotificationManager.showDiscoverRecommendation(
                        getApplication(),
                        title = "ECHO DJ · ${firstSeg.persona.displayName}",
                        body = "${firstSeg.blockTitle} (${firstSeg.tracks.size} tracks)",
                        deepLink = "now_playing"
                    )
                }
            }
        }
    }

    private fun playActiveDjBlock(playAudio: Boolean) {
        EchoAiDjEngine.initTts(getApplication())
        val dj = _uiState.value.aiDjState
        val seg = dj.segments.getOrNull(dj.activeSegmentIndex) ?: return
        if (dj.voiceEnabled) {
            EchoAiDjEngine.speakCommentary(seg.commentary, dj.selectedPersona)
        }
        if (playAudio && seg.tracks.isNotEmpty()) {
            musicController.playTrack(seg.tracks.first(), seg.tracks)
        }
    }
}

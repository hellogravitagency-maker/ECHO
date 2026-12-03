package com.spotify.clone.ui.search

import android.app.Application
import com.spotify.clone.core.designsystem.EchoTints
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.RankedSearchHit
import com.spotify.clone.core.data.RelatedSearchMix
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.data.SearchHighlightType
import com.spotify.clone.core.data.SearchHistoryRepository
import com.spotify.clone.core.data.SearchRankingEngine
import com.spotify.clone.core.data.SearchSuggestionService
import com.spotify.clone.core.data.TrendingRegion
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.mvi.UiEvent
import com.spotify.clone.core.mvi.UiState
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.ui.components.CategoryItem
import com.spotify.clone.ui.podcast.PodcastCatalog
import com.spotify.clone.ui.podcast.PodcastShow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SearchTab(val title: String) {
    ALL("All"),
    TRACKS("Songs"),
    ARTISTS("Artists"),
    ALBUMS("Albums"),
    PLAYLISTS("Playlists"),
    PODCASTS("Podcasts"),
    LOCAL("Local")
}

enum class SearchResultFilter(val label: String) {
    ALL("All"),
    NEW_2026("2026 Releases"),
    SOUNDTRACKS("Albums & OST"),
    LYRICS("Lyrics Match"),
    MOST_PLAYED("Most Played")
}

data class SearchResultsBundle(
    val tracks: List<Track> = emptyList(),
    val rankedHits: List<RankedSearchHit> = emptyList(),
    val albums: List<Playlist> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val artists: List<String> = emptyList(),
    val podcasts: List<PodcastShow> = emptyList(),
    val localTracks: List<Track> = emptyList(),
    val relatedMixes: List<RelatedSearchMix> = emptyList(),
    val relatedQueries: List<String> = emptyList(),
    val lyricsMatches: List<RankedSearchHit> = emptyList()
)

data class SearchState(
    val query: String = "",
    val isSearching: Boolean = false,
    val selectedTab: SearchTab = SearchTab.ALL,
    val resultFilter: SearchResultFilter = SearchResultFilter.ALL,
    val searchResults: List<Track> = emptyList(),
    val rankedHits: List<RankedSearchHit> = emptyList(),
    val searchAlbums: List<Playlist> = emptyList(),
    val searchPlaylists: List<Playlist> = emptyList(),
    val searchArtists: List<String> = emptyList(),
    val searchPodcasts: List<PodcastShow> = emptyList(),
    val localAudioTracks: List<Track> = emptyList(),
    val relatedMixes: List<RelatedSearchMix> = emptyList(),
    val relatedQueries: List<String> = emptyList(),
    val lyricsMatches: List<RankedSearchHit> = emptyList(),
    val liveSuggestions: List<String> = emptyList(),
    val instantArtists: List<String> = emptyList(),
    val songRecommendations: List<Track> = emptyList(),
    val recentSearches: List<String> = emptyList(),
    val selectedRegion: TrendingRegion = TrendingRegion.INDIA,
    val mostPlayedChart: List<Track> = emptyList(),
    val trendingRegionTracks: List<Track> = emptyList(),
    val recommendedSearchChips: List<String> = listOf("Om 2026", "Trending", "Devara", "Pushpa 2", "The Weeknd", "Sid Sriram"),
    val isShowingSuggestions: Boolean = false,
    val categories: List<CategoryItem> = listOf(
        CategoryItem("pop", "Global Pop", EchoTints.Violet, "https://images.unsplash.com/photo-1511671782779-c97d3d27a1d4?w=400&q=80", "Pop Hits"),
        CategoryItem("hiphop", "Hip-Hop", EchoTints.Rose, "https://images.unsplash.com/photo-1493225457124-a3eb161ffa5f?w=400&q=80", "Hip-Hop"),
        CategoryItem("bollywood", "Bollywood", EchoTints.Coral, "https://c.saavncdn.com/871/Brahmastra-Original-Motion-Picture-Soundtrack-Hindi-2022-20221006155213-500x500.jpg", "Hindi Top Hits"),
        CategoryItem("telugu", "Telugu", EchoTints.Amber, "https://c.saavncdn.com/313/Devara-Part-1-Telugu-Telugu-2024-20240926171010-500x500.jpg", "Telugu Hits"),
        CategoryItem("tamil", "Tamil", EchoTints.Plum, "https://c.saavncdn.com/artists/Anirudh_Ravichander_003_20260121134149_500x500.jpg", "Tamil Top Hits"),
        CategoryItem("punjabi", "Punjabi", EchoTints.Moss, "https://c.saavncdn.com/888/Kalki-2898-Ad-Telugu-Telugu-2024-20240712063717-500x500.jpg", "Punjabi Hits"),
        CategoryItem("kpop", "K-Pop", EchoTints.Indigo, "https://images.unsplash.com/photo-1511671782779-c97d3d27a1d4?w=400&q=80", "K-Pop Hits"),
        CategoryItem("latin", "Latin", EchoTints.Rose, "https://images.unsplash.com/photo-1514525253161-7a46d19cd819?w=400&q=80", "Latin Top Hits"),
        CategoryItem("rock", "Rock", EchoTints.Slate, "https://images.unsplash.com/photo-1498038432885-c6f3f1b912ee?w=400&q=80", "Rock"),
        CategoryItem("indie", "Indie", EchoTints.Teal, "https://images.unsplash.com/photo-1514525253161-7a46d19cd819?w=400&q=80", "Indie"),
        CategoryItem("dance", "Dance / EDM", EchoTints.Azure, "https://images.unsplash.com/photo-1470225620780-dba8ba36b745?w=400&q=80", "Dance"),
        CategoryItem("chill", "Chill & Lo-Fi", EchoTints.Plum, "https://c.saavncdn.com/307/Samayama-From-Hi-Nanna-Telugu-2023-20230918164922-500x500.jpg", "Chill Lo-Fi"),
        CategoryItem("romance", "Romance", EchoTints.Coral, "https://c.saavncdn.com/041/Sita-Ramam-Telugu-Original-Motion-Picture-Soundtrack-Telugu-2022-20220802140738-500x500.jpg", "Romance"),
        CategoryItem("classical", "Classical", EchoTints.Teal, "https://images.unsplash.com/photo-1507838153414-b4b713384a76?w=400&q=80", "Classical")
    )
) : UiState

sealed interface SearchEvent : UiEvent {
    data class QueryChanged(val query: String) : SearchEvent
    data class ExecuteSearch(val query: String) : SearchEvent
    data class SelectSuggestion(val suggestion: String) : SearchEvent
    data class TabSelected(val tab: SearchTab) : SearchEvent
    data class FilterSelected(val filter: SearchResultFilter) : SearchEvent
    data class RegionSelected(val region: TrendingRegion) : SearchEvent
    data class PlayTrack(val track: Track, val queue: List<Track>) : SearchEvent
    data class PlayRadio(val track: Track) : SearchEvent
    data class RemoveRecentSearch(val query: String) : SearchEvent
    data object ClearRecentSearches : SearchEvent
    data object ClearQuery : SearchEvent
}

class SearchViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = AudioRepository(application)
    private val historyRepository = SearchHistoryRepository.getInstance(application)
    private val musicController = MusicController.getInstance(application)

    private val _uiState = MutableStateFlow(SearchState())
    val uiState: StateFlow<SearchState> = _uiState.asStateFlow()

    private var suggestionsJob: Job? = null
    private var searchJob: Job? = null
    private var regionJob: Job? = null
    @Volatile private var favoriteTrackIds: Set<String> = emptySet()
    @Volatile private var cachedLocalTracks: List<Track>? = null
    @Volatile private var lastLocalScanMs: Long = 0L

    private val searchCacheLock = Any()
    private val searchCache = object : LinkedHashMap<String, SearchResultsBundle>(40, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SearchResultsBundle>?): Boolean = size > 40
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            delay(300L)
            loadIdleChartsAndTrending(TrendingRegion.INDIA)
        }
        viewModelScope.launch {
            historyRepository.history.collect { history ->
                _uiState.update { it.copy(recentSearches = history) }
            }
        }
        viewModelScope.launch {
            repository.getFavoriteTracks().collect { favorites ->
                val favIds = favorites.mapTo(HashSet()) { it.id }
                favoriteTrackIds = favIds
                val syncFav: (Track) -> Track = { t ->
                    val fav = t.id in favIds
                    if (t.isFavorite == fav) t else t.copy(isFavorite = fav)
                }
                _uiState.update { current ->
                    current.copy(
                        searchResults = current.searchResults.map(syncFav),
                        rankedHits = current.rankedHits.map { it.copy(track = syncFav(it.track)) },
                        songRecommendations = current.songRecommendations.map(syncFav),
                        localAudioTracks = current.localAudioTracks.map(syncFav),
                        mostPlayedChart = current.mostPlayedChart.map(syncFav),
                        trendingRegionTracks = current.trendingRegionTracks.map(syncFav)
                    )
                }
            }
        }
    }

    private suspend fun getLocalAudioFilesCached(): List<Track> {
        val now = System.currentTimeMillis()
        val cached = cachedLocalTracks
        if (cached != null && now - lastLocalScanMs < 60_000L) return cached
        val scanned = runCatching { repository.scanLocalAudioFiles() }.getOrDefault(emptyList())
        cachedLocalTracks = scanned
        lastLocalScanMs = now
        return scanned
    }

    private fun loadIdleChartsAndTrending(region: TrendingRegion) {
        _uiState.update {
            it.copy(
                selectedRegion = region,
                recommendedSearchChips = repository.getRecommendedSearches(region)
            )
        }
        regionJob?.cancel()
        regionJob = viewModelScope.launch(Dispatchers.IO) {
            val mostPlayedDef = async {
                runCatching { repository.getMostPlayedChart(10) }.getOrDefault(emptyList())
            }
            val trendingDef = async {
                runCatching { repository.getTrendingByRegion(region, 12) }.getOrDefault(emptyList())
            }
            val rawChart = mostPlayedDef.await().ifEmpty { SampleCatalog.sampleTracks.take(8) }
            val rawReg = trendingDef.await().ifEmpty { SampleCatalog.sampleTracks.take(8) }
            val favIds = favoriteTrackIds
            val syncFav: (Track) -> Track = { t ->
                val fav = t.id in favIds
                if (t.isFavorite == fav) t else t.copy(isFavorite = fav)
            }
            _uiState.update {
                it.copy(
                    mostPlayedChart = rawChart.map(syncFav),
                    trendingRegionTracks = rawReg.map(syncFav)
                )
            }
        }
    }

    fun dispatch(event: SearchEvent) {
        when (event) {
            is SearchEvent.QueryChanged -> handleQueryChanged(event.query)
            is SearchEvent.ExecuteSearch -> executeDirectSearch(event.query)
            is SearchEvent.SelectSuggestion -> executeDirectSearch(event.suggestion)
            is SearchEvent.TabSelected -> _uiState.update { it.copy(selectedTab = event.tab) }
            is SearchEvent.FilterSelected -> _uiState.update { it.copy(resultFilter = event.filter) }
            is SearchEvent.RegionSelected -> loadIdleChartsAndTrending(event.region)
            is SearchEvent.PlayTrack -> {
                val alignedQueue = musicController.filterQueueForSeedSong(event.track, event.queue)
                musicController.playTrack(event.track, alignedQueue)
            }
            is SearchEvent.PlayRadio -> musicController.playSameGenreRadio(event.track)
            is SearchEvent.RemoveRecentSearch -> historyRepository.remove(event.query)
            is SearchEvent.ClearRecentSearches -> historyRepository.clear()
            is SearchEvent.ClearQuery -> {
                suggestionsJob?.cancel()
                searchJob?.cancel()
                _uiState.update {
                    it.copy(
                        query = "",
                        isSearching = false,
                        isShowingSuggestions = false,
                        resultFilter = SearchResultFilter.ALL,
                        liveSuggestions = emptyList(),
                        instantArtists = emptyList(),
                        songRecommendations = emptyList(),
                        searchResults = emptyList(),
                        rankedHits = emptyList(),
                        searchAlbums = emptyList(),
                        searchPlaylists = emptyList(),
                        searchArtists = emptyList(),
                        searchPodcasts = emptyList(),
                        localAudioTracks = emptyList(),
                        relatedMixes = emptyList(),
                        relatedQueries = emptyList(),
                        lyricsMatches = emptyList()
                    )
                }
            }
        }
    }

    private fun handleQueryChanged(newQuery: String) {
        _uiState.update {
            it.copy(query = newQuery, isShowingSuggestions = newQuery.isNotBlank())
        }
        suggestionsJob?.cancel()
        searchJob?.cancel()

        if (newQuery.isBlank()) {
            dispatch(SearchEvent.ClearQuery)
            return
        }

        suggestionsJob = viewModelScope.launch {
            delay(120)
            val (suggestions, instantSongs, instantArtists) = withContext(Dispatchers.IO) {
                val suggs = SearchSuggestionService.getSuggestions(newQuery)
                val q = newQuery.trim().lowercase()
                val favIds = favoriteTrackIds
                val songs = SearchRankingEngine.rankTracks(
                    newQuery,
                    (WorldOnboardingCatalog.allOnboardingTracks() + SampleCatalog.sampleTracks + getLocalAudioFilesCached())
                        .filter {
                            it.title.lowercase().contains(q) ||
                                it.artistName.lowercase().contains(q) ||
                                SearchRankingEngine.normalizedSimilarity(q, it.title) >= 0.45
                        }
                        .distinctBy { "${it.title.lowercase()}_${it.artistName.lowercase()}" }
                ).take(5).map { t ->
                    val fav = t.id in favIds
                    if (t.isFavorite == fav) t else t.copy(isFavorite = fav)
                }
                val artists = SearchRankingEngine.rankMatchingArtists(
                    query = newQuery,
                    tracks = songs,
                    limit = 10
                )
                Triple(suggs, songs, artists)
            }

            if (_uiState.value.query == newQuery) {
                _uiState.update {
                    it.copy(
                        liveSuggestions = suggestions,
                        instantArtists = instantArtists,
                        songRecommendations = instantSongs,
                        isShowingSuggestions = true
                    )
                }
            }
        }

        searchJob = viewModelScope.launch {
            delay(350)
            performSearch(newQuery, saveToHistory = false)
        }
    }

    private fun executeDirectSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return
        suggestionsJob?.cancel()
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                query = trimmed,
                isShowingSuggestions = false,
                selectedTab = SearchTab.ALL,
                resultFilter = SearchResultFilter.ALL
            )
        }
        searchJob = viewModelScope.launch {
            performSearch(trimmed, saveToHistory = true)
        }
    }

    private suspend fun performSearch(query: String, saveToHistory: Boolean) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return
        if (saveToHistory) historyRepository.add(trimmed)

        val cacheKey = trimmed.lowercase()
        synchronized(searchCacheLock) { searchCache[cacheKey] }?.let { cached ->
            val favIds = favoriteTrackIds
            val syncFav: (Track) -> Track = { t ->
                val fav = t.id in favIds
                if (t.isFavorite == fav) t else t.copy(isFavorite = fav)
            }
            _uiState.update {
                it.copy(
                    isSearching = false,
                    isShowingSuggestions = false,
                    searchResults = cached.tracks.map(syncFav),
                    rankedHits = cached.rankedHits.map { h -> h.copy(track = syncFav(h.track)) },
                    searchAlbums = cached.albums,
                    searchPlaylists = cached.playlists,
                    searchArtists = cached.artists,
                    searchPodcasts = cached.podcasts,
                    localAudioTracks = cached.localTracks.map(syncFav),
                    relatedMixes = cached.relatedMixes,
                    relatedQueries = cached.relatedQueries,
                    lyricsMatches = cached.lyricsMatches.map { h -> h.copy(track = syncFav(h.track)) }
                )
            }
            return
        }

        _uiState.update { it.copy(isSearching = true) }

        val bundle = coroutineScope {
            val tracksDeferred = async(Dispatchers.IO) {
                runCatching { repository.search(trimmed) }.getOrDefault(emptyList())
            }
            val artistsDeferred = async(Dispatchers.IO) {
                runCatching { repository.searchArtists(trimmed) }.getOrDefault(emptyList())
            }
            val albumsDeferred = async(Dispatchers.IO) {
                runCatching { repository.searchAlbums(trimmed) }.getOrDefault(emptyList())
            }
            val playlistsDeferred = async(Dispatchers.IO) {
                runCatching { repository.searchPlaylists(trimmed) }.getOrDefault(emptyList())
            }
            val localDeferred = async(Dispatchers.IO) {
                runCatching {
                    val q = trimmed.lowercase()
                    getLocalAudioFilesCached().filter {
                        it.title.lowercase().contains(q) ||
                            it.artistName.lowercase().contains(q) ||
                            it.albumName.lowercase().contains(q)
                    }
                }.getOrDefault(emptyList())
            }

            val rawTracks = tracksDeferred.await()
            val remoteArtists = artistsDeferred.await()
            val fetchedAlbums = albumsDeferred.await()
            val fetchedPlaylists = playlistsDeferred.await()
            val rawLocal = localDeferred.await()
            withContext(Dispatchers.Default) {
                val trendingIds = (_uiState.value.mostPlayedChart + _uiState.value.trendingRegionTracks)
                    .mapTo(HashSet()) { it.id }
                val detailedHits = SearchRankingEngine.rankTracksDetailed(
                    query = trimmed,
                    tracks = rawTracks,
                    recentQueries = _uiState.value.recentSearches,
                    trendingIds = trendingIds
                )
                val rankedTracks = detailedHits.map { it.track }
                val rankedLocal = SearchRankingEngine.rankTracks(trimmed, rawLocal)
                val fetchedArtists = SearchRankingEngine.rankMatchingArtists(
                    query = trimmed,
                    remoteArtists = remoteArtists,
                    tracks = rankedTracks + rankedLocal,
                    limit = 18
                )
                val matchedPodcasts = PodcastCatalog.search(trimmed)
                val lyricPool = (rawTracks + _uiState.value.mostPlayedChart + SampleCatalog.sampleTracks).distinctBy { it.id }
                val lyricsHits = SearchRankingEngine.searchLyricsMatches(trimmed, lyricPool)
                val relatedMixes = SearchRankingEngine.buildRelatedMixes(
                    query = trimmed,
                    tracks = rankedTracks,
                    catalogPool = _uiState.value.trendingRegionTracks + SampleCatalog.sampleTracks
                )
                AudioRepository.registerGeneratedPlaylists(relatedMixes.map { it.playlist })
                val relatedQueries = SearchRankingEngine.buildRelatedQueries(trimmed, rankedTracks, fetchedAlbums)

                SearchResultsBundle(
                    tracks = rankedTracks,
                    rankedHits = detailedHits,
                    albums = fetchedAlbums,
                    playlists = fetchedPlaylists,
                    artists = fetchedArtists,
                    podcasts = matchedPodcasts,
                    localTracks = rankedLocal,
                    relatedMixes = relatedMixes,
                    relatedQueries = relatedQueries,
                    lyricsMatches = lyricsHits
                )
            }
        }

        if (_uiState.value.query.trim() != trimmed) return

        val favIds = favoriteTrackIds
        val syncFav: (Track) -> Track = { t ->
            val fav = t.id in favIds
            if (t.isFavorite == fav) t else t.copy(isFavorite = fav)
        }
        val syncedTracks = bundle.tracks.map(syncFav)
        val syncedHits = bundle.rankedHits.map { it.copy(track = syncFav(it.track)) }
        val syncedLocal = bundle.localTracks.map(syncFav)
        val syncedLyrics = bundle.lyricsMatches.map { it.copy(track = syncFav(it.track)) }
        val syncedBundle = bundle.copy(
            tracks = syncedTracks,
            rankedHits = syncedHits,
            localTracks = syncedLocal,
            lyricsMatches = syncedLyrics
        )

        synchronized(searchCacheLock) {
            searchCache[cacheKey] = syncedBundle
        }

        _uiState.update {
            it.copy(
                isSearching = false,
                isShowingSuggestions = false,
                searchResults = syncedTracks,
                rankedHits = syncedHits,
                searchAlbums = bundle.albums,
                searchPlaylists = bundle.playlists,
                searchArtists = bundle.artists,
                searchPodcasts = bundle.podcasts,
                localAudioTracks = syncedLocal,
                relatedMixes = bundle.relatedMixes,
                relatedQueries = bundle.relatedQueries,
                lyricsMatches = syncedLyrics
            )
        }
    }
}

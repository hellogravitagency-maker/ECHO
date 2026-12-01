package com.spotify.clone.ui.library

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.PinnedLibraryStore
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.mvi.UiEvent
import com.spotify.clone.core.mvi.UiState
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.GenreAlbumCreator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibrarySort(val label: String) {
    RECENT("Recent"),
    ALPHABETICAL("A–Z"),
    CREATOR("Creator"),
    TRACK_COUNT("Most Songs")
}

data class LibraryState(
    val selectedFilter: String = "All",
    val sortBy: LibrarySort = LibrarySort.RECENT,
    val searchQuery: String = "",
    val isSearchVisible: Boolean = false,
    val isGridView: Boolean = false,
    val likedTracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val albums: List<Playlist> = emptyList(),
    val customAlbums: List<Playlist> = emptyList(),
    val catalogAlbums: List<Playlist> = emptyList(),
    val isLoadingAlbums: Boolean = false,
    val albumSearchResults: List<Playlist> = emptyList(),
    val isSearchingAlbums: Boolean = false,
    val localTracks: List<Track> = emptyList(),
    val isScanningLocal: Boolean = false
) : UiState

sealed interface LibraryEvent : UiEvent {
    data class SelectFilter(val filter: String) : LibraryEvent
    data class SelectSort(val sort: LibrarySort) : LibraryEvent
    data class SearchQueryChanged(val query: String) : LibraryEvent
    data class SetSearchVisible(val visible: Boolean) : LibraryEvent
    data class CreatePlaylist(val name: String, val description: String = "") : LibraryEvent
    data class CreatePlaylistWithTracks(val name: String, val description: String, val tracks: List<Track>) : LibraryEvent
    data class CreateAlbum(
        val name: String,
        val preferredGenre: MusicGenre = MusicGenre.ALL,
        val tracks: List<Track> = emptyList()
    ) : LibraryEvent
    data class CreateGenreAlbum(
        val targetGenre: MusicGenre? = null,
        val customName: String = "",
        val seedTrack: Track? = null,
        val maxSongs: Int = GenreAlbumCreator.DEFAULT_MAX_ALBUM_SONGS
    ) : LibraryEvent
    data class AddExistingAlbum(val album: Playlist) : LibraryEvent
    data class SearchCatalogAlbums(val query: String) : LibraryEvent
    data class DeleteAlbum(val albumId: String) : LibraryEvent
    data class RenamePlaylist(val playlistId: String, val name: String, val description: String = "") : LibraryEvent
    data class DeletePlaylist(val playlistId: String) : LibraryEvent
    data object ToggleViewMode : LibraryEvent
    data object ScanLocalAudio : LibraryEvent
    data object RefreshAlbums : LibraryEvent
}

class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = AudioRepository(application)

    private val _uiState = MutableStateFlow(LibraryState())
    val uiState: StateFlow<LibraryState> = _uiState.asStateFlow()

    init {
        PinnedLibraryStore.init(application)
        loadLibrary()
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            kotlinx.coroutines.delay(350L)
            loadAlbums()
            scanLocalFiles()
        }
        viewModelScope.launch {
            AudioRepository.localScanRevision.collect { rev ->
                if (rev > 0L) {
                    scanLocalFiles(forceRefresh = true)
                }
            }
        }
    }

    fun scanLocalFiles(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningLocal = true) }
            val locals = runCatching { repository.scanLocalAudioFiles(forceRefresh) }.getOrDefault(emptyList())
            _uiState.update { it.copy(localTracks = locals, isScanningLocal = false) }
        }
    }

    fun loadAlbums() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingAlbums = true) }
            val loaded = runCatching { repository.getLibraryAlbums() }.getOrDefault(emptyList())
            _uiState.update { current ->
                val merged = mergeAlbums(current.customAlbums, loaded)
                current.copy(
                    catalogAlbums = loaded,
                    albums = merged,
                    isLoadingAlbums = false
                )
            }
        }
    }

    private fun mergeAlbums(custom: List<Playlist>, catalog: List<Playlist>): List<Playlist> {
        return (custom + catalog)
            .map { EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(it) }
            .distinctBy { it.name.lowercase().trim() }
    }

    private fun loadLibrary() {
        viewModelScope.launch {
            repository.getUserPlaylists().collect { userPlaylists ->
                _uiState.update { it.copy(playlists = userPlaylists) }
            }
        }
        viewModelScope.launch {
            repository.getCustomAlbumsFlow().collect { custom ->
                _uiState.update { current ->
                    current.copy(
                        customAlbums = custom,
                        albums = mergeAlbums(custom, current.catalogAlbums)
                    )
                }
            }
        }
        viewModelScope.launch {
            repository.getFavoriteTracks().collect { favorites ->
                _uiState.update { it.copy(likedTracks = favorites) }
            }
        }
    }

    fun dispatch(event: LibraryEvent) {
        when (event) {
            is LibraryEvent.SelectFilter -> _uiState.update { it.copy(selectedFilter = event.filter) }
            is LibraryEvent.SelectSort -> _uiState.update { it.copy(sortBy = event.sort) }
            is LibraryEvent.SearchQueryChanged -> _uiState.update { it.copy(searchQuery = event.query) }
            is LibraryEvent.SetSearchVisible -> _uiState.update {
                it.copy(
                    isSearchVisible = event.visible,
                    searchQuery = if (event.visible) it.searchQuery else ""
                )
            }
            is LibraryEvent.ToggleViewMode -> _uiState.update { it.copy(isGridView = !it.isGridView) }
            is LibraryEvent.ScanLocalAudio -> scanLocalFiles(forceRefresh = true)
            is LibraryEvent.RefreshAlbums -> loadAlbums()
            is LibraryEvent.CreatePlaylist -> {
                val name = event.name.trim()
                if (name.isBlank()) return
                viewModelScope.launch {
                    val created = repository.createPlaylist(name, event.description)
                    _uiState.update { current ->
                        current.copy(playlists = (listOf(created) + current.playlists).distinctBy { it.id })
                    }
                }
            }
            is LibraryEvent.CreatePlaylistWithTracks -> {
                val name = event.name.trim()
                if (name.isBlank()) return
                viewModelScope.launch {
                    val created = repository.createPlaylist(name, event.description)
                    event.tracks.forEach { track ->
                        repository.addTrackToPlaylist(track, created.id)
                    }
                    val populated = created.copy(tracks = event.tracks)
                    _uiState.update { current ->
                        current.copy(playlists = (listOf(populated) + current.playlists).distinctBy { it.id })
                    }
                }
            }
            is LibraryEvent.CreateAlbum -> {
                val name = event.name.trim()
                if (name.isBlank()) return
                viewModelScope.launch {
                    val created = repository.createAlbum(
                        name = name,
                        tracks = event.tracks,
                        preferredGenre = event.preferredGenre,
                        autoPopulateByGenre = true,
                        maxTracks = GenreAlbumCreator.DEFAULT_MAX_ALBUM_SONGS
                    )
                    _uiState.update { current ->
                        val updatedCustom = (listOf(created) + current.customAlbums).distinctBy { it.id }
                        current.copy(
                            customAlbums = updatedCustom,
                            albums = mergeAlbums(updatedCustom, current.catalogAlbums)
                        )
                    }
                }
            }
            is LibraryEvent.CreateGenreAlbum -> {
                viewModelScope.launch {
                    val result = repository.createGenreAlbum(
                        targetGenre = event.targetGenre,
                        customName = event.customName,
                        seedTrack = event.seedTrack,
                        maxSongs = event.maxSongs
                    )
                    _uiState.update { current ->
                        val updatedCustom = (listOf(result.album) + current.customAlbums).distinctBy { it.id }
                        current.copy(
                            customAlbums = updatedCustom,
                            albums = mergeAlbums(updatedCustom, current.catalogAlbums)
                        )
                    }
                }
            }
            is LibraryEvent.AddExistingAlbum -> {
                viewModelScope.launch {
                    val saved = repository.saveAlbumToLibrary(event.album)
                    _uiState.update { current ->
                        val updatedCustom = (listOf(saved) + current.customAlbums).distinctBy { it.id }
                        current.copy(
                            customAlbums = updatedCustom,
                            albums = mergeAlbums(updatedCustom, current.catalogAlbums)
                        )
                    }
                }
            }
            is LibraryEvent.SearchCatalogAlbums -> {
                val q = event.query.trim()
                if (q.isBlank()) {
                    _uiState.update { it.copy(albumSearchResults = emptyList(), isSearchingAlbums = false) }
                    return
                }
                viewModelScope.launch {
                    _uiState.update { it.copy(isSearchingAlbums = true) }
                    val results = runCatching { repository.searchAlbums(q) }.getOrDefault(emptyList())
                    _uiState.update { it.copy(albumSearchResults = results, isSearchingAlbums = false) }
                }
            }
            is LibraryEvent.DeleteAlbum -> {
                viewModelScope.launch {
                    PinnedLibraryStore.setPinned(PinnedLibraryStore.albumPinKey(event.albumId), false)
                    repository.deletePlaylist(event.albumId)
                }
            }
            is LibraryEvent.RenamePlaylist -> {
                val cleanName = event.name.trim()
                if (cleanName.isBlank()) return
                viewModelScope.launch {
                    repository.updatePlaylistDetails(event.playlistId, cleanName, event.description)
                }
            }
            is LibraryEvent.DeletePlaylist -> {
                viewModelScope.launch {
                    PinnedLibraryStore.setPinned(event.playlistId, false)
                    repository.deletePlaylist(event.playlistId)
                }
            }
        }
    }
}

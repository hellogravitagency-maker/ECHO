package com.spotify.clone.ui.generate

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Playlist
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.mvi.UiEffect
import com.spotify.clone.core.mvi.UiEvent
import com.spotify.clone.core.mvi.UiState
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.EchoTasteMlModel
import com.spotify.clone.core.recommendation.PromptPlaylistEngine
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class AutoVibePreset(val label: String, val queryHint: String) {
    FOR_YOU("For You", ""),
    HIGH_ENERGY("High Energy", "High energy workout & upbeat dance mix"),
    CHILL("Chill & Acoustic", "Late night lo-fi & soulful acoustic calm"),
    MELODIES("Melodies", "Romantic melodies & emotional vocals"),
    NIGHT_DRIVE("Late Night", "After hours midnight drive flow"),
    FOCUS("Deep Focus", "Smooth ambient & instrumental focus")
}

data class GenerateState(
    val selectedPreset: AutoVibePreset = AutoVibePreset.FOR_YOU,
    val quickVibeInput: String = "",
    val isGenerating: Boolean = true,
    val generatedTitle: String = "Auto Mix for You",
    val generatedSubtitle: String = "Synced to your taste & smooth tempo flow",
    val dominantGenre: MusicGenre = MusicGenre.ALL,
    val generatedTracks: List<Track> = emptyList(),
    val autoAlbums: List<Playlist> = emptyList(),
    val addedAlbumIds: Set<String> = emptySet()
) : UiState

sealed interface GenerateEvent : UiEvent {
    data class SelectPreset(val preset: AutoVibePreset) : GenerateEvent
    data class QuickVibeChanged(val text: String) : GenerateEvent
    data object RefreshAutoMix : GenerateEvent
    data object PlayAutoMix : GenerateEvent
    data class PlayTrack(val track: Track) : GenerateEvent
    data class PlayAutoAlbum(val album: Playlist) : GenerateEvent
    data class AddAutoAlbumToLibrary(val album: Playlist) : GenerateEvent
    data object SaveAsPlaylist : GenerateEvent
    data object SaveAsAlbum : GenerateEvent
}

sealed interface GenerateEffect : UiEffect {
    data class ShowMessage(val message: String) : GenerateEffect
}

class GenerateViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = AudioRepository(application)
    private val musicController = MusicController.getInstance(application)

    private val _uiState = MutableStateFlow(GenerateState())
    val uiState: StateFlow<GenerateState> = _uiState.asStateFlow()

    private val _effectChannel = Channel<GenerateEffect>(Channel.BUFFERED)
    val effect = _effectChannel.receiveAsFlow()

    init {
        autoGenerate(AutoVibePreset.FOR_YOU, customPrompt = "")
    }

    fun dispatch(event: GenerateEvent) {
        when (event) {
            is GenerateEvent.SelectPreset -> {
                _uiState.update { it.copy(selectedPreset = event.preset, quickVibeInput = "") }
                autoGenerate(event.preset, customPrompt = "")
            }
            is GenerateEvent.QuickVibeChanged -> {
                _uiState.update { it.copy(quickVibeInput = event.text) }
            }
            is GenerateEvent.RefreshAutoMix -> {
                val state = _uiState.value
                autoGenerate(state.selectedPreset, customPrompt = state.quickVibeInput)
            }
            is GenerateEvent.PlayAutoMix -> {
                val state = _uiState.value
                if (state.generatedTracks.isNotEmpty()) {
                    if (state.dominantGenre != MusicGenre.ALL) {
                        musicController.setGenreLock(state.dominantGenre)
                    }
                    musicController.playTrack(state.generatedTracks.first(), state.generatedTracks)
                }
            }
            is GenerateEvent.PlayTrack -> {
                val state = _uiState.value
                val trackGenre = MusicGenre.inferGenre(event.track)
                if (trackGenre != MusicGenre.ALL) {
                    musicController.setGenreLock(trackGenre)
                }
                musicController.playTrack(
                    event.track,
                    state.generatedTracks.ifEmpty { listOf(event.track) }
                )
            }
            is GenerateEvent.PlayAutoAlbum -> {
                val synced = EchoRecommendationEngine.alignAlbumWithSongsGenreAndSync(event.album, reorderByFlow = true)
                val albumGenre = EchoRecommendationEngine.dominantGenreOf(synced.tracks, synced.name)
                if (albumGenre != MusicGenre.ALL) {
                    musicController.setGenreLock(albumGenre)
                }
                if (synced.tracks.isNotEmpty()) {
                    musicController.playTrack(synced.tracks.first(), synced.tracks)
                }
            }
            is GenerateEvent.AddAutoAlbumToLibrary -> saveAutoAlbumToLibrary(event.album)
            is GenerateEvent.SaveAsPlaylist -> saveCurrentMixAsPlaylist()
            is GenerateEvent.SaveAsAlbum -> saveCurrentMixAsAlbum()
        }
    }

    private fun autoGenerate(preset: AutoVibePreset, customPrompt: String) {
        _uiState.update { it.copy(isGenerating = true) }
        viewModelScope.launch {
            val activeVibe = customPrompt.trim().ifBlank { preset.queryHint }
            val recent = runCatching { repository.getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
            val favorites = runCatching { repository.getFavoriteTracks().first() }.getOrDefault(emptyList())
            val persisted = runCatching { repository.getAllPersistedTracks() }.getOrDefault(emptyList())

            val (dailyTop, bestNew, querySearchTracks) = coroutineScope {
                val topDef = async { runCatching { withTimeoutOrNull(2000) { repository.getDailyTop100() } }.getOrNull().orEmpty() }
                val newDef = async { runCatching { withTimeoutOrNull(2000) { repository.getBestNewSongs() } }.getOrNull().orEmpty() }
                val searchDef = async {
                    if (activeVibe.isNotBlank()) {
                        runCatching { withTimeoutOrNull(2200) { repository.search(activeVibe.take(44)) } }.getOrNull().orEmpty()
                    } else {
                        emptyList()
                    }
                }
                Triple(topDef.await(), newDef.await(), searchDef.await())
            }

            val seedTrack = musicController.playbackState.value.currentTrack
                ?: recent.firstOrNull()
                ?: favorites.firstOrNull()

            val pool = (favorites + recent + querySearchTracks + persisted + dailyTop + bestNew + SampleCatalog.sampleTracks)
                .distinctBy { it.id }

            val (title, subtitle, rawTracks) = if (activeVibe.isNotBlank()) {
                val (plan, tracks) = PromptPlaylistEngine.buildPromptedPlaylist(
                    prompt = activeVibe,
                    candidatePool = pool,
                    favorites = favorites,
                    recentlyPlayed = recent,
                    limit = 24,
                    harmonizeOrder = true
                )
                Triple(
                    if (customPrompt.isNotBlank()) plan.cleanTitle else "${preset.label} Auto Mix",
                    plan.summary,
                    tracks
                )
            } else {
                val bucket = EchoRecommendationEngine.getTimeOfDayBucket()
                val ranked = EchoTasteMlModel.rankCandidatesWithMl(
                    candidates = pool,
                    favorites = favorites,
                    recentlyPlayed = recent,
                    timeBucket = bucket,
                    limit = 24,
                    lambdaMmr = 0.68f
                ).map { it.track }.ifEmpty { pool.take(24) }
                val harmonized = EchoRecommendationEngine.harmonizeTracks(
                    EchoRecommendationEngine.spotifyArtistInterleave(ranked)
                ).first
                val seedHint = seedTrack?.let { "Based on ${it.artistName} & recent plays" }
                    ?: "Automatically tailored to your listening taste"
                Triple("${bucket.label} Auto Mix", seedHint, harmonized)
            }

            val dominantGenre = EchoRecommendationEngine.dominantGenreOf(rawTracks, title)
            val genreSyncedTracks = rawTracks.map { tr ->
                val g = MusicGenre.inferGenre(tr)
                val label = when {
                    !tr.genre.isNullOrBlank() && !tr.genre.equals("All", ignoreCase = true) -> tr.genre
                    g != MusicGenre.ALL -> g.shortLabel
                    dominantGenre != MusicGenre.ALL -> dominantGenre.shortLabel
                    else -> "Music"
                }
                if (tr.genre == label) tr else tr.copy(genre = label)
            }

            val autoAlbums = EchoRecommendationEngine.generateAutoSyncedAlbums(
                recentlyPlayed = recent,
                favorites = favorites,
                catalogPool = pool,
                limit = 6
            )
            AudioRepository.registerGeneratedPlaylists(autoAlbums)

            _uiState.update { current ->
                current.copy(
                    isGenerating = false,
                    generatedTitle = title,
                    generatedSubtitle = buildString {
                        if (dominantGenre != MusicGenre.ALL) append("${dominantGenre.shortLabel} • ")
                        append(subtitle)
                    },
                    dominantGenre = dominantGenre,
                    generatedTracks = genreSyncedTracks,
                    autoAlbums = autoAlbums
                )
            }
        }
    }

    private fun saveAutoAlbumToLibrary(album: Playlist) {
        viewModelScope.launch {
            runCatching {
                val saved = repository.saveAlbumToLibrary(album)
                _uiState.update { it.copy(addedAlbumIds = it.addedAlbumIds + album.id) }
                val genre = EchoRecommendationEngine.dominantGenreOf(saved.tracks, saved.name)
                val genreSuffix = if (genre != MusicGenre.ALL) " (${genre.shortLabel})" else ""
                _effectChannel.send(GenerateEffect.ShowMessage("Added \"${saved.name}\"$genreSuffix to Albums"))
            }.onFailure {
                _effectChannel.send(GenerateEffect.ShowMessage("Could not add album"))
            }
        }
    }

    private fun saveCurrentMixAsPlaylist() {
        val state = _uiState.value
        if (state.generatedTracks.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                val playlist = repository.createPlaylist(
                    name = state.generatedTitle,
                    description = "Auto-generated (${state.generatedTracks.size} synced songs)"
                )
                state.generatedTracks.forEach { track ->
                    repository.addTrackToPlaylist(track, playlist.id)
                }
                _effectChannel.send(GenerateEffect.ShowMessage("Saved \"${playlist.name}\" to Playlists"))
            }.onFailure {
                _effectChannel.send(GenerateEffect.ShowMessage("Could not save playlist"))
            }
        }
    }

    private fun saveCurrentMixAsAlbum() {
        val state = _uiState.value
        if (state.generatedTracks.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                val created = repository.createAlbum(
                    name = state.generatedTitle.removeSuffix(" Auto Mix") + " Edition",
                    tracks = state.generatedTracks,
                    preferredGenre = state.dominantGenre,
                    ownerName = "You"
                )
                _effectChannel.send(GenerateEffect.ShowMessage("Added album \"${created.name}\" to Library"))
            }.onFailure {
                _effectChannel.send(GenerateEffect.ShowMessage("Could not add album"))
            }
        }
    }
}

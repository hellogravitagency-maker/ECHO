package com.spotify.clone.ui.stats

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.mvi.UiEffect
import com.spotify.clone.core.mvi.UiEvent
import com.spotify.clone.core.mvi.UiState
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.EchoTasteMlModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class StatsPeriod(val label: String) {
    WEEK("7 Days"),
    MONTH("30 Days"),
    ALL_TIME("All Time")
}

data class ArtistStat(
    val name: String,
    val playCount: Int,
    val affinityScore: Float
)

data class GenreStat(
    val genre: MusicGenre,
    val shareFraction: Float
)

data class ListeningStatsState(
    val period: StatsPeriod = StatsPeriod.MONTH,
    val isLoading: Boolean = true,
    val totalTracksPlayed: Int = 0,
    val estimatedMinutes: Int = 0,
    val likedSongsCount: Int = 0,
    val playlistsCount: Int = 0,
    val topArtists: List<ArtistStat> = emptyList(),
    val topGenres: List<GenreStat> = emptyList(),
    val recentTracks: List<Track> = emptyList()
) : UiState

sealed interface ListeningStatsEvent : UiEvent {
    data class SelectPeriod(val period: StatsPeriod) : ListeningStatsEvent
    data object Refresh : ListeningStatsEvent
    data class PlayTrack(val track: Track) : ListeningStatsEvent
}

sealed interface ListeningStatsEffect : UiEffect

class ListeningStatsViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = AudioRepository(application)
    private val musicController = MusicController.getInstance(application)

    private val _uiState = MutableStateFlow(ListeningStatsState())
    val uiState: StateFlow<ListeningStatsState> = _uiState.asStateFlow()

    private val _effectChannel = Channel<ListeningStatsEffect>(Channel.BUFFERED)
    val effect = _effectChannel.receiveAsFlow()

    init {
        loadStats()
    }

    fun dispatch(event: ListeningStatsEvent) {
        when (event) {
            is ListeningStatsEvent.SelectPeriod -> {
                _uiState.update { it.copy(period = event.period) }
                loadStats()
            }
            is ListeningStatsEvent.Refresh -> loadStats()
            is ListeningStatsEvent.PlayTrack -> {
                val queue = _uiState.value.recentTracks
                musicController.playTrack(event.track, queue.ifEmpty { listOf(event.track) })
            }
        }
    }

    private fun loadStats() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val recent = runCatching { repository.getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
            val liked = runCatching { repository.getFavoriteTracks().first() }.getOrDefault(emptyList())
            val playlists = runCatching { repository.getUserPlaylists().first() }.getOrDefault(emptyList())

            val combined = (recent + liked).distinctBy { it.id }
            val multiplier = when (_uiState.value.period) {
                StatsPeriod.WEEK -> 1f
                StatsPeriod.MONTH -> 1.8f
                StatsPeriod.ALL_TIME -> 3.2f
            }

            val totalPlayed = (combined.size * multiplier).toInt().coerceAtLeast(recent.size)
            val totalMinutes = ((combined.sumOf { it.durationMs } / 60_000L).toFloat() * multiplier)
                .toInt()
                .coerceAtLeast(recent.size * 3)

            val artistCounts = combined.groupingBy {
                EchoRecommendationEngine.primaryArtistOf(it.artistName).ifBlank { it.artistName }
            }.eachCount()
            val topArtists = artistCounts.entries
                .sortedByDescending { (artist, count) ->
                    count + EchoTasteMlModel.getDecayedArtistAffinity(artist) * 3f
                }
                .take(5)
                .map { (artist, count) ->
                    ArtistStat(
                        name = artist,
                        playCount = (count * multiplier).toInt().coerceAtLeast(1),
                        affinityScore = EchoTasteMlModel.getDecayedArtistAffinity(artist)
                    )
                }

            val preferredGenres = EchoTasteMlModel.getRankedPreferredGenres(
                favorites = liked,
                recentlyPlayed = recent
            )
                .filter { it != MusicGenre.ALL }
                .take(5)
            val genreScores = preferredGenres.map { g ->
                g to EchoTasteMlModel.getDecayedGenreAffinity(g).coerceAtLeast(0.15f)
            }.sortedByDescending { it.second }
            val totalGenreScore = genreScores.sumOf { it.second.toDouble() }.toFloat().coerceAtLeast(0.01f)
            val topGenres = genreScores.map { (g, s) ->
                GenreStat(genre = g, shareFraction = (s / totalGenreScore).coerceIn(0.05f, 1f))
            }

            _uiState.update {
                it.copy(
                    isLoading = false,
                    totalTracksPlayed = totalPlayed,
                    estimatedMinutes = totalMinutes,
                    likedSongsCount = liked.size,
                    playlistsCount = playlists.size,
                    topArtists = topArtists,
                    topGenres = topGenres,
                    recentTracks = recent
                )
            }
        }
    }
}

package com.spotify.clone.ui.stats

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.database.AppDatabase
import com.spotify.clone.core.database.PlayEventEntity
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.mvi.UiEffect
import com.spotify.clone.core.mvi.UiEvent
import com.spotify.clone.core.mvi.UiState
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.EchoTasteMlModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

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
            val period = _uiState.value.period
            val recent = runCatching { repository.getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
            val liked = runCatching { repository.getFavoriteTracks().first() }.getOrDefault(emptyList())
            val playlists = runCatching { repository.getUserPlaylists().first() }.getOrDefault(emptyList())

            val nowMs = System.currentTimeMillis()
            val sinceMs = when (period) {
                StatsPeriod.WEEK -> nowMs - 7L * 24L * 60L * 60L * 1000L
                StatsPeriod.MONTH -> nowMs - 30L * 24L * 60L * 60L * 1000L
                StatsPeriod.ALL_TIME -> 0L
            }

            val (anyEventsExist, events) = withContext(Dispatchers.IO) {
                runCatching {
                    val dao = AppDatabase.getDatabase(getApplication()).playEventDao()
                    val count = dao.count()
                    val rows = if (count > 0) dao.since(sinceMs) else emptyList()
                    (count > 0) to rows
                }.getOrDefault(false to emptyList())
            }

            val computed = computeListeningStats(
                period = period,
                events = events,
                anyEventsExist = anyEventsExist,
                recent = recent,
                liked = liked,
                playlistsCount = playlists.size,
                artistAffinity = { EchoTasteMlModel.getDecayedArtistAffinity(it) },
                fallbackGenres = {
                    val preferredGenres = EchoTasteMlModel.getRankedPreferredGenres(
                        favorites = liked,
                        recentlyPlayed = recent
                    ).filter { it != MusicGenre.ALL }.take(5)
                    val genreScores = preferredGenres.map { g ->
                        g to EchoTasteMlModel.getDecayedGenreAffinity(g).coerceAtLeast(0.15f)
                    }.sortedByDescending { it.second }
                    val totalGenreScore = genreScores.sumOf { it.second.toDouble() }.toFloat().coerceAtLeast(0.01f)
                    genreScores.map { (g, s) ->
                        GenreStat(genre = g, shareFraction = (s / totalGenreScore).coerceIn(0.05f, 1f))
                    }
                },
            )
            _uiState.update { computed }
        }
    }
}

internal fun computeListeningStats(
    period: StatsPeriod,
    events: List<PlayEventEntity>,
    anyEventsExist: Boolean,
    recent: List<Track>,
    liked: List<Track>,
    playlistsCount: Int,
    artistAffinity: (String) -> Float = { 0f },
    fallbackGenres: () -> List<GenreStat> = { emptyList() },
): ListeningStatsState {
    val combined = (recent + liked).distinctBy { it.id }

    if (anyEventsExist) {
        val displayNameByKey = buildMap {
            combined.forEach { track ->
                val primary = EchoRecommendationEngine.primaryArtistOf(track.artistName).ifBlank { track.artistName }.trim()
                if (primary.isNotBlank()) put(primary.lowercase(Locale.ROOT), primary)
                val full = track.artistName.trim()
                if (full.isNotBlank()) putIfAbsent(full.lowercase(Locale.ROOT), primary.ifBlank { full })
            }
        }
        val totalPlayed = events.size
        val totalMinutes = (events.sumOf { ev ->
            when {
                ev.listenedMs > 0L -> ev.listenedMs
                ev.durationMs > 0L -> ev.durationMs / 2L
                else -> 0L
            }
        } / 60_000L).toInt().coerceAtLeast(if (events.isNotEmpty()) 1 else 0)

        val artistStats = events
            .filter { it.artistKey.isNotBlank() }
            .groupBy { it.artistKey.trim().lowercase(Locale.ROOT) }
            .entries
            .map { (key, rows) ->
                val displayName = displayNameByKey[key] ?: key.split(" ")
                    .filter { it.isNotBlank() }
                    .joinToString(" ") { word ->
                        word.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString() }
                    }
                val affinity = artistAffinity(displayName)
                Triple(displayName, rows.size, affinity)
            }
            .sortedWith(compareByDescending<Triple<String, Int, Float>> { it.second }.thenByDescending { it.third })
            .take(5)
            .map { (name, count, affinity) ->
                ArtistStat(name = name, playCount = count, affinityScore = affinity)
            }

        val genreCounts = events
            .mapNotNull { ev -> MusicGenre.fromId(ev.genre).takeIf { it != MusicGenre.ALL } }
            .groupingBy { it }
            .eachCount()
        val topGenres = when {
            events.isEmpty() -> emptyList()
            genreCounts.isNotEmpty() -> {
                val top = genreCounts.entries.sortedByDescending { it.value }.take(5)
                val total = top.sumOf { it.value }.toFloat().coerceAtLeast(1f)
                top.map { (g, c) -> GenreStat(genre = g, shareFraction = (c / total).coerceIn(0.05f, 1f)) }
            }
            else -> fallbackGenres()
        }

        return ListeningStatsState(
            period = period,
            isLoading = false,
            totalTracksPlayed = totalPlayed,
            estimatedMinutes = totalMinutes,
            likedSongsCount = liked.size,
            playlistsCount = playlistsCount,
            topArtists = artistStats,
            topGenres = topGenres,
            recentTracks = recent,
        )
    }

    val totalPlayed = combined.size.coerceAtLeast(recent.size)
    val totalMinutes = (combined.sumOf { it.durationMs.coerceAtLeast(0L) } / 60_000L).toInt()
    val artistCounts = combined.groupingBy {
        EchoRecommendationEngine.primaryArtistOf(it.artistName).ifBlank { it.artistName }
    }.eachCount()
    val topArtists = artistCounts.entries
        .sortedByDescending { (artist, count) -> count + artistAffinity(artist) * 3f }
        .take(5)
        .map { (artist, count) ->
            ArtistStat(name = artist, playCount = count.coerceAtLeast(1), affinityScore = artistAffinity(artist))
        }

    return ListeningStatsState(
        period = period,
        isLoading = false,
        totalTracksPlayed = totalPlayed,
        estimatedMinutes = totalMinutes,
        likedSongsCount = liked.size,
        playlistsCount = playlistsCount,
        topArtists = topArtists,
        topGenres = fallbackGenres(),
        recentTracks = recent,
    )
}

package com.spotify.clone.core.player

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.spotify.clone.core.cast.EchoCastPlayback
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.FullTrackStreamResolver
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.download.TrackDownloadManager
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.PlaybackState
import com.spotify.clone.core.model.PositionState
import com.spotify.clone.core.model.RepeatMode
import com.spotify.clone.core.model.ShuffleMode
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.automix.AutoMixPreferences
import com.spotify.clone.core.player.automix.DualDeckMixer
import com.spotify.clone.core.player.automix.TrackAnalyzer
import com.spotify.clone.core.player.automix.TransitionPlanner
import com.spotify.clone.core.player.haptics.MusicHapticsController
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.EchoTasteMlModel
import com.spotify.clone.core.recommendation.GenreAlbumCreator
import com.spotify.clone.core.recommendation.TasteSignalType
import com.spotify.clone.core.settings.SettingsManager
import com.spotify.clone.core.social.discord.DiscordPresenceManager
import com.spotify.clone.core.social.jam.JamConnectionStatus
import com.spotify.clone.core.social.jam.JamRepository
import com.spotify.clone.core.social.scrobble.ScrobbleManager
import com.spotify.clone.widget.EchoWidgetManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections
import kotlin.math.abs

/**
 * Clean, authoritative playback controller for ECHO.
 * Connects to PlaybackService MediaSession, resolves offline/online streams,
 * enforces Spotify-style queue ordering (artist-balanced shuffle, unplayed-first,
 * Play Next splice) and Same-Genre Smart Radio auto-continuation.
 */
class MusicController private constructor(rawContext: Context) {

    private val context: Context = rawContext.applicationContext

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var progressJob: Job? = null
    private var playJob: Job? = null
    private var continuationJob: Job? = null
    private val resolvingTrackIds: MutableSet<String> = Collections.synchronizedSet(HashSet())
    @Volatile private var queueGenerationId: Long = 0L
    @Volatile private var lastCompletedTrackId: String? = null
    private var pendingAction: (() -> Unit)? = null
    private var playerListener: Player.Listener? = null
    private var lastWidgetTrackId: String? = null
    private var lastWidgetIsPlaying: Boolean? = null
    private var lastWidgetError: String? = null

    private val repository = AudioRepository(context.applicationContext)
    private val scrobbleManager = ScrobbleManager.getInstance(context.applicationContext)
    private val discordPresence = DiscordPresenceManager.getInstance(context.applicationContext)
    private val jamRepository = JamRepository.getInstance(context.applicationContext)
    val hapticsController = MusicHapticsController(context.applicationContext)
    val castPlayback = EchoCastPlayback(context.applicationContext)
    val dualDeckMixer = DualDeckMixer(context.applicationContext)
    private var lastAutoMixPlannedTrackId: String? = null
    private var currentQueue: List<Track> = emptyList()
    private var originalQueueOrder: List<Track> = emptyList()
    private var isSpotifyShuffleEnabled: Boolean = false
    private var currentShuffleMode: ShuffleMode = ShuffleMode.OFF
    @Volatile private var cachedFavorites: List<Track> = emptyList()
    @Volatile private var cachedRecentlyPlayed: List<Track> = emptyList()

    private val _playbackState = MutableStateFlow(PlaybackState())
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    private val _positionState = MutableStateFlow(PositionState())
    val positionState: StateFlow<PositionState> = _positionState.asStateFlow()

    fun hasActiveTrackSnapshot(): Boolean = _playbackState.value.currentTrack != null

    private var sleepTimerJob: Job? = null
    private var sleepTimerEndOfTrack: Boolean = false
    private var consecutiveErrorSkips = 0
    private val _sleepTimerRemainingSeconds = MutableStateFlow<Long?>(null)
    val sleepTimerRemainingSeconds: StateFlow<Long?> = _sleepTimerRemainingSeconds.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val _isSmartRadioEnabled = MutableStateFlow(true)
    val isSmartRadioEnabled: StateFlow<Boolean> = _isSmartRadioEnabled.asStateFlow()

    private val _activeGenreLock = MutableStateFlow(MusicGenre.ALL)
    val activeGenreLock: StateFlow<MusicGenre> = _activeGenreLock.asStateFlow()

    private val _autoMatchGenre = MutableStateFlow(true)
    val autoMatchGenre: StateFlow<Boolean> = _autoMatchGenre.asStateFlow()

    init {
        SettingsManager.init(context)
        AutoMixPreferences.init(context)
        EchoRecommendationEngine.init(context)
        _playbackSpeed.value = SettingsManager.playbackSpeed.value
        _isSmartRadioEnabled.value = SettingsManager.smartRadioEnabled.value
        _activeGenreLock.value = SettingsManager.selectedGenreLock.value
        _autoMatchGenre.value = SettingsManager.autoMatchGenre.value
        initializeController()
        observeSettings()
    }

    private fun observeSettings() {
        scope.launch {
            SettingsManager.playbackSpeed.collectLatest { speed ->
                if (abs(_playbackSpeed.value - speed) > 0.01f) {
                    _playbackSpeed.value = speed
                    controller?.setPlaybackSpeed(speed)
                }
            }
        }
        scope.launch {
            SettingsManager.smartRadioEnabled.collectLatest { enabled ->
                _isSmartRadioEnabled.value = enabled
            }
        }
        scope.launch {
            SettingsManager.selectedGenreLock.collectLatest { genre ->
                _activeGenreLock.value = genre
            }
        }
        scope.launch {
            SettingsManager.autoMatchGenre.collectLatest { auto ->
                _autoMatchGenre.value = auto
            }
        }
        scope.launch(Dispatchers.IO) {
            repository.getFavoriteTracks().collectLatest { favs ->
                cachedFavorites = favs
            }
        }
        scope.launch(Dispatchers.IO) {
            repository.getRecentlyPlayedTracks().collectLatest { recent ->
                cachedRecentlyPlayed = recent
            }
        }
    }

    private fun initializeController() {
        val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture?.addListener({
            try {
                val player = controllerFuture?.get() ?: return@addListener
                controller = player
                // Keep ExoPlayer linear so MusicController's Spotify-ordered permutation stays authoritative
                player.shuffleModeEnabled = false
                restoreQueueFromPlayer(player)
                setupPlayerListener(player)
                if (abs(_playbackSpeed.value - 1.0f) > 0.01f) {
                    player.setPlaybackSpeed(_playbackSpeed.value)
                }
                updateState()
                pendingAction?.invoke()
                pendingAction = null
            } catch (e: Exception) {
                Log.e(TAG, "Failed to connect to MediaController", e)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun restoreQueueFromPlayer(player: MediaController) {
        if (player.mediaItemCount <= 0 || currentQueue.isNotEmpty()) return
        currentQueue = (0 until player.mediaItemCount).map { i ->
            val item = player.getMediaItemAt(i)
            val meta = item.mediaMetadata
            Track(
                id = item.mediaId.ifBlank { "media_$i" },
                title = meta.title?.toString() ?: "Track $i",
                artistName = meta.artist?.toString() ?: "Unknown Artist",
                albumName = meta.albumTitle?.toString() ?: "",
                coverArtUrl = meta.artworkUri?.toString() ?: "",
                durationMs = if (i == player.currentMediaItemIndex) player.duration.coerceAtLeast(0L) else 0L,
                mediaUri = item.requestMetadata.mediaUri?.toString() ?: ""
            )
        }
        originalQueueOrder = currentQueue
    }

    private fun setupPlayerListener(player: MediaController) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) consecutiveErrorSkips = 0
                updateState()
                val activeTrack = _playbackState.value.currentTrack
                val posMs = player.currentPosition.coerceAtLeast(0L)
                if (activeTrack != null) {
                    discordPresence.updatePresence(
                        track = activeTrack,
                        quality = TrackDownloadManager.getInstance(context).downloadQuality.value,
                        isPlaying = isPlaying,
                        positionMs = posMs
                    )
                }
                if (jamRepository.roomState.value.status == JamConnectionStatus.CONNECTED) {
                    jamRepository.syncPlayback(activeTrack, posMs, isPlaying)
                }
                if (castPlayback.sessionState.value.isConnected &&
                    castPlayback.sessionState.value.isPlaying != isPlaying
                ) {
                    castPlayback.togglePlayPause()
                }
                if (isPlaying) startProgressPolling() else stopProgressPolling()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _playbackState.update { it.copy(isLoading = playbackState == Player.STATE_BUFFERING) }
                updateState()
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.e(TAG, "Playback error: ${error.errorCodeName}", error)
                val current = _playbackState.value.currentTrack
                if (current != null && (current.mediaUri.isBlank() || FullTrackStreamResolver.needsResolution(current))) {
                    resolveTrackInBackgroundIfNeeded(current, queueGenerationId)
                    return
                }
                if (skipBrokenTrack()) return
                _playbackState.update {
                    it.copy(
                        isPlaying = false,
                        isLoading = false,
                        errorMessage = "Playback failed (${error.errorCodeName})"
                    )
                }
                notifyWidgetIfNeeded(force = true)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // Ensure volume is never left faded down from a previous track transition.
                if (SettingsManager.crossfadeSeconds.value <= 0 ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
                ) {
                    ensureFullVolume(controller)
                }
                // Only a natural track end triggers "end of track"; a manual skip or a
                // new queue (PLAYLIST_CHANGED) must not pause playback.
                if (sleepTimerEndOfTrack && (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                        reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)) {
                    controller?.pause()
                    cancelSleepTimer()
                    updateState()
                    return
                }

                val mediaId = mediaItem?.mediaId
                val track = currentQueue.find { it.id == mediaId }
                val genAtStart = queueGenerationId

                if (track != null) {
                    lastCompletedTrackId = null
                    lastAutoMixPlannedTrackId = null
                    _playbackState.update { it.copy(currentTrack = track, errorMessage = null) }
                    SmartRadioQueue.recordTrackPlayed(track)
                    EchoRecommendationEngine.recordTrackPlay(track)
                    applyAutoGenreEqIfEnabled(track)
                    scrobbleManager.onTrackStarted(track)
                    discordPresence.updatePresence(
                        track = track,
                        quality = TrackDownloadManager.getInstance(context).downloadQuality.value,
                        isPlaying = player.isPlaying,
                        positionMs = 0L
                    )
                    if (castPlayback.sessionState.value.isConnected) {
                        castPlayback.castTrack(track, 0L)
                    }
                    if (jamRepository.roomState.value.status == JamConnectionStatus.CONNECTED) {
                        jamRepository.syncPlayback(track, 0L, player.isPlaying)
                    }
                    scope.launch(Dispatchers.IO) {
                        try { repository.recordTrackPlayed(track) } catch (_: Exception) {}
                    }
                    maybeAppendSmartRadio(track, genAtStart)
                    resolveTrackInBackgroundIfNeeded(track, genAtStart)
                }
                updateState()
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                val mode = when (repeatMode) {
                    Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                    Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                    else -> RepeatMode.OFF
                }
                _playbackState.update { it.copy(repeatMode = mode) }
            }
        }
        playerListener?.let { old -> player.removeListener(old) }
        playerListener = listener
        player.addListener(listener)
        if (player.isPlaying) {
            startProgressPolling()
        }
    }

    fun getEffectiveGenre(track: Track? = _playbackState.value.currentTrack): MusicGenre {
        val lock = _activeGenreLock.value
        if (lock != MusicGenre.ALL) return lock
        if (_autoMatchGenre.value && track != null) return MusicGenre.inferGenre(track)
        return MusicGenre.ALL
    }

    private fun maybeAppendSmartRadio(currentTrack: Track, genAtStart: Long) {
        val currentIndex = controller?.currentMediaItemIndex ?: 0
        val remaining = currentQueue.size - 1 - currentIndex
        if (!_isSmartRadioEnabled.value || remaining > 2 || currentQueue.isEmpty() || continuationJob?.isActive == true) {
            return
        }
        val snapshot = currentQueue.toList()
        val locked = _activeGenreLock.value
        val autoMatch = _autoMatchGenre.value

        continuationJob = scope.launch(Dispatchers.IO) {
            val autoAdd = SmartRadioQueue.generateRadioContinuationAsync(
                seedTrack = currentTrack,
                currentQueue = snapshot,
                repository = repository,
                lockedGenre = locked,
                autoMatchGenre = autoMatch
            )
            if (autoAdd.isEmpty()) return@launch
            withContext(Dispatchers.Main) {
                if (genAtStart != queueGenerationId) return@withContext
                val existingIds = currentQueue.mapTo(HashSet()) { it.id }
                val unique = autoAdd.filter { existingIds.add(it.id) }
                if (unique.isNotEmpty()) {
                    currentQueue = currentQueue + unique
                    originalQueueOrder = originalQueueOrder + unique
                    unique.forEach { controller?.addMediaItem(it.toMediaItem()) }
                    updateState()
                }
            }
        }
    }

    private fun resolveTrackInBackgroundIfNeeded(track: Track, genAtStart: Long) {
        val downloadMgr = TrackDownloadManager.getInstance(context)
        if (downloadMgr.isTrackDownloaded(track.id) || !FullTrackStreamResolver.needsResolution(track)) return
        if (!resolvingTrackIds.add(track.id)) return

        scope.launch(Dispatchers.IO) {
            try {
                val resolved = resolvePlayableTrack(track, downloadMgr)
                withContext(Dispatchers.Main) {
                    if (genAtStart != queueGenerationId) return@withContext
                    val idx = currentQueue.indexOfFirst { it.id == track.id }
                    if (resolved.mediaUri.isNotBlank() && !resolved.mediaUri.startsWith("saavn_enc:") && resolved.mediaUri != track.mediaUri) {
                        if (idx != -1) {
                            val updated = currentQueue.toMutableList()
                            updated[idx] = resolved
                            currentQueue = updated
                            originalQueueOrder = originalQueueOrder.map { if (it.id == resolved.id) resolved else it }
                            val player = controller
                            val currentPos = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
                            val wasIdleOrErrored = player?.playbackState == Player.STATE_IDLE
                            player?.replaceMediaItem(idx, resolved.toMediaItem())
                            if (player?.currentMediaItemIndex == idx) {
                                player.seekTo(idx, currentPos)
                                if (wasIdleOrErrored) {
                                    player.prepare()
                                    player.play()
                                }
                            }
                            _playbackState.update { it.copy(currentTrack = resolved, errorMessage = null) }
                        }
                    } else if (controller?.currentMediaItemIndex == idx && controller?.playbackState == Player.STATE_IDLE) {
                        if (skipBrokenTrack()) return@withContext
                        _playbackState.update {
                            it.copy(
                                isPlaying = false,
                                isLoading = false,
                                errorMessage = "Unable to stream this track. Check your connection."
                            )
                        }
                    }
                }
            } finally {
                resolvingTrackIds.remove(track.id)
            }
        }
    }

    /**
     * One unplayable stream should not stop a whole queue/radio. Skips forward,
     * capped so a dead network doesn't spin through every track.
     * ponytail: fixed cap of 3; reset whenever a track actually starts playing.
     */
    private fun skipBrokenTrack(): Boolean {
        val player = controller ?: return false
        if (consecutiveErrorSkips >= MAX_ERROR_SKIPS || !player.hasNextMediaItem()) return false
        consecutiveErrorSkips++
        player.seekToNextMediaItem()
        player.prepare()
        player.play()
        return true
    }

    private suspend fun resolvePlayableTrack(track: Track, downloadMgr: TrackDownloadManager): Track {
        if (downloadMgr.isTrackDownloaded(track.id)) {
            return downloadMgr.resolveTrackForPlayback(track)
        }
        if (!FullTrackStreamResolver.needsResolution(track)) {
            return track
        }
        return if (track.mediaUri.startsWith("saavn_enc:")) {
            val enc = track.mediaUri.removePrefix("saavn_enc:")
            val url = FullTrackStreamResolver.resolveAuthToken(enc, bitrate = "320")
                ?: FullTrackStreamResolver.resolveAuthToken(enc, bitrate = "160")
                ?: FullTrackStreamResolver.resolveStreamUrl(track.title, track.artistName, track.albumName)
            if (!url.isNullOrBlank()) track.copy(mediaUri = url) else track
        } else {
            val details = FullTrackStreamResolver.resolveTrackDetails(track.title, track.artistName, track.albumName)
            if (details != null && details.streamUrl.isNotBlank()) {
                track.copy(
                    mediaUri = details.streamUrl,
                    coverArtUrl = track.coverArtUrl.ifBlank { details.coverArtUrl ?: "" },
                    albumName = if (track.albumName.isBlank() || track.albumName.equals("Single", ignoreCase = true)) {
                        details.albumName ?: track.albumName
                    } else track.albumName,
                    durationMs = details.durationMs?.takeIf { it > 0L } ?: track.durationMs
                )
            } else {
                track
            }
        }
    }

    private fun notifyWidgetIfNeeded(force: Boolean = false) {
        val state = _playbackState.value
        val trackId = state.currentTrack?.id
        if (force ||
            trackId != lastWidgetTrackId ||
            state.isPlaying != lastWidgetIsPlaying ||
            state.errorMessage != lastWidgetError
        ) {
            lastWidgetTrackId = trackId
            lastWidgetIsPlaying = state.isPlaying
            lastWidgetError = state.errorMessage
            val posState = _positionState.value
            EchoWidgetManager.updateAll(
                context,
                state.copy(
                    currentPositionMs = posState.currentPositionMs,
                    bufferedPositionMs = posState.bufferedPositionMs
                )
            )
        }
    }

    private fun updateState() {
        val player = controller ?: return
        val activeMediaId = player.currentMediaItem?.mediaId
        val currentTrack = currentQueue.find { it.id == activeMediaId }
            ?: currentQueue.getOrNull(player.currentMediaItemIndex)
            ?: player.currentMediaItem?.let { item ->
                val meta = item.mediaMetadata
                Track(
                    id = item.mediaId,
                    title = meta.title?.toString() ?: "Track",
                    artistName = meta.artist?.toString() ?: "Unknown",
                    albumName = meta.albumTitle?.toString() ?: "",
                    coverArtUrl = meta.artworkUri?.toString() ?: "",
                    durationMs = player.duration.coerceAtLeast(0L),
                    mediaUri = ""
                )
            }

        val pos = player.currentPosition.coerceAtLeast(0L)
        val buffered = player.bufferedPosition.coerceAtLeast(0L)
        val dur = player.duration.coerceAtLeast(0L)

        _positionState.value = PositionState(
            currentPositionMs = pos,
            bufferedPositionMs = buffered,
            durationMs = dur
        )

        _playbackState.update {
            it.copy(
                currentTrack = currentTrack,
                isPlaying = player.isPlaying,
                isLoading = player.playbackState == Player.STATE_BUFFERING,
                currentPositionMs = pos,
                bufferedPositionMs = buffered,
                durationMs = dur,
                queue = currentQueue,
                queueIndex = player.currentMediaItemIndex,
                shuffleMode = isSpotifyShuffleEnabled,
                smartShuffleMode = currentShuffleMode
            )
        }
        notifyWidgetIfNeeded()
    }

    private fun applyAutoGenreEqIfEnabled(track: Track) {
        if (!SettingsManager.autoGenreEq.value) return
        val genre = MusicGenre.inferGenre(track)
        val bands = when (genre) {
            MusicGenre.MASS_BEATS, MusicGenre.HIP_HOP, MusicGenre.ELECTRONIC -> listOf(5f, 3f, 0f, 2f, 4f)
            MusicGenre.MELODIES, MusicGenre.BOLLYWOOD -> listOf(-1f, 1f, 4f, 3f, 0f)
            MusicGenre.ROCK -> listOf(4f, 2f, -1f, 3f, 5f)
            MusicGenre.LO_FI, MusicGenre.INDIE -> listOf(2f, 2f, 1f, 0f, -1f)
            MusicGenre.DEVOTIONAL -> listOf(2f, 1f, 3f, 3f, 2f)
            else -> listOf(0f, 1f, 3f, 2f, 1f)
        }
        val prefs = context.getSharedPreferences("spotify_eq_prefs", Context.MODE_PRIVATE)
        val editor = prefs.edit().putString("auto_eq_preset", "Auto (${genre.shortLabel})")
        bands.forEachIndexed { idx, v -> editor.putFloat("auto_band_$idx", v) }
        editor.apply()
        SettingsManager.notifyEqualizerChanged()
    }

    private fun startProgressPolling() {
        if (controller?.isPlaying != true) return
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val player = controller
                if (player == null || !player.isPlaying) break

                val crossfadeSec = SettingsManager.crossfadeSeconds.value
                val hasSubscribers = _positionState.subscriptionCount.value > 0
                val pos = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration.coerceAtLeast(0L)
                val halfFadeMs = if (crossfadeSec > 0 && dur > 15_000L) {
                    (crossfadeSec * 500L).coerceAtLeast(CrossfadeCurve.MIN_OVERLAP_MS)
                } else 0L
                val inCrossfadeWindow = halfFadeMs > 0L && (pos < halfFadeMs || dur - pos < halfFadeMs)

                var pollDelayMs = if (hasSubscribers) 150L else 500L
                if (halfFadeMs > 0L) {
                    val gain = when {
                        pos < halfFadeMs -> {
                            pollDelayMs = 40L
                            val p = (pos.toFloat() / halfFadeMs.toFloat()).coerceIn(0f, 1f)
                            CrossfadeCurve.incomingGain(p)
                        }
                        dur - pos < halfFadeMs -> {
                            pollDelayMs = 40L
                            val p = (1f - (dur - pos).toFloat() / halfFadeMs.toFloat()).coerceIn(0f, 1f)
                            CrossfadeCurve.outgoingGain(p)
                        }
                        else -> 1.0f
                    }
                    player.volume = gain.coerceIn(0f, 1f)
                } else if (abs(player.volume - 1.0f) > 0.01f) {
                    player.volume = 1.0f
                }

                if (hasSubscribers || inCrossfadeWindow || _playbackState.value.durationMs != dur) {
                    _positionState.value = PositionState(
                        currentPositionMs = pos,
                        bufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L),
                        durationMs = dur
                    )
                    if (dur > 0L && _playbackState.value.durationMs != dur) {
                        _playbackState.update { it.copy(durationMs = dur) }
                    }
                }

                val activeTrack = _playbackState.value.currentTrack
                if (activeTrack != null) {
                    scrobbleManager.onPlaybackProgress(activeTrack, pos)
                    if (dur > 15_000L && pos >= (dur * 0.75).toLong() && lastCompletedTrackId != activeTrack.id) {
                        lastCompletedTrackId = activeTrack.id
                        EchoTasteMlModel.recordInteraction(activeTrack, TasteSignalType.COMPLETION)
                    }
                    if (AutoMixPreferences.enabled.value && dur > 20_000L && lastAutoMixPlannedTrackId != activeTrack.id) {
                        val leadWindowMs = AutoMixPreferences.maxTransitionSeconds.value * 1000L
                        if (dur - pos <= leadWindowMs) {
                            val nextIdx = (player.currentMediaItemIndex + 1)
                            val nextTrack = currentQueue.getOrNull(nextIdx)
                            if (nextTrack != null) {
                                lastAutoMixPlannedTrackId = activeTrack.id
                                val outProfile = TrackAnalyzer.analyze(activeTrack)
                                val inProfile = TrackAnalyzer.analyze(nextTrack)
                                val plan = TransitionPlanner.planTransition(
                                    outgoing = activeTrack,
                                    outgoingProfile = outProfile,
                                    incoming = nextTrack,
                                    incomingProfile = inProfile,
                                    maxDurationMs = leadWindowMs
                                )
                                dualDeckMixer.prepareStandbyTrack(nextTrack, plan.incomingStartMs, plan.tempoRatio)
                            }
                        }
                    }
                }

                delay(pollDelayMs)
            }
        }
    }

    private fun ensureFullVolume(player: MediaController? = controller) {
        player ?: return
        if (abs(player.volume - 1.0f) > 0.01f) {
            player.volume = 1.0f
        }
    }

    private fun stopProgressPolling() {
        progressJob?.cancel()
        progressJob = null
        ensureFullVolume(controller)
    }

    fun playTrack(track: Track, queue: List<Track> = listOf(track), startPositionMs: Long = 0L) {
        val baseQueue = queue.ifEmpty { listOf(track) }
        val clickedIdx = baseQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        originalQueueOrder = baseQueue

        val activeQueue = when {
            currentShuffleMode == ShuffleMode.SMART_SHUFFLE && baseQueue.size > 1 ->
                EchoRecommendationEngine.buildSmartShuffleQueue(
                    queue = baseQueue,
                    currentIndex = clickedIdx,
                    catalogPool = SampleCatalog.sampleTracks,
                    favorites = cachedFavorites,
                    recentlyPlayed = cachedRecentlyPlayed
                )
            isSpotifyShuffleEnabled && baseQueue.size > 1 ->
                EchoRecommendationEngine.orderUnplayedFirstShuffle(
                    queue = baseQueue,
                    currentIndex = clickedIdx,
                    playedSongKeys = SmartRadioQueue.getRecentlyPlayedKeysSnapshot()
                )
            else -> baseQueue
        }
        val startIndex = activeQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        val generation = ++queueGenerationId
        playJob?.cancel()
        continuationJob?.cancel()

        _playbackState.update {
            it.copy(
                currentTrack = track,
                isPlaying = true,
                isLoading = true,
                queue = activeQueue,
                queueIndex = startIndex,
                shuffleMode = isSpotifyShuffleEnabled,
                smartShuffleMode = currentShuffleMode,
                errorMessage = null
            )
        }

        playJob = scope.launch(Dispatchers.IO) {
            try {
                ensureActive()
                val downloadMgr = TrackDownloadManager.getInstance(context)
                val updatedQueue = activeQueue.map { t ->
                    if (downloadMgr.isTrackDownloaded(t.id)) downloadMgr.resolveTrackForPlayback(t) else t
                }.toMutableList()

                val target = updatedQueue.getOrNull(startIndex) ?: track
                val resolved = resolvePlayableTrack(target, downloadMgr)
                ensureActive()
                if (generation != queueGenerationId) return@launch

                if (startIndex in updatedQueue.indices) {
                    updatedQueue[startIndex] = resolved
                }

                if (resolved.mediaUri.isBlank() || resolved.mediaUri.startsWith("saavn_enc:")) {
                    withContext(Dispatchers.Main) {
                        if (generation != queueGenerationId) return@withContext
                        controller?.stop()
                        controller?.clearMediaItems()
                        currentQueue = updatedQueue
                        _playbackState.update {
                            it.copy(
                                currentTrack = resolved,
                                isPlaying = false,
                                isLoading = false,
                                queue = updatedQueue,
                                queueIndex = startIndex,
                                errorMessage = "Unable to stream this track. Check your connection."
                            )
                        }
                        notifyWidgetIfNeeded(force = true)
                    }
                    return@launch
                }

                SmartRadioQueue.recordTrackPlayed(resolved)
                EchoRecommendationEngine.recordTrackPlay(resolved)
                try { repository.recordTrackPlayed(resolved) } catch (_: Exception) {}

                val mediaItems = updatedQueue.map { it.toMediaItem() }
                withContext(Dispatchers.Main) {
                    if (generation != queueGenerationId) return@withContext
                    currentQueue = updatedQueue
                    val player = controller
                    val clampedStartMs = startPositionMs.coerceAtLeast(0L)
                    if (player != null) {
                        ensureFullVolume(player)
                        player.shuffleModeEnabled = false
                        player.setMediaItems(mediaItems, startIndex, clampedStartMs)
                        player.prepare()
                        player.play()
                    } else {
                        pendingAction = {
                            controller?.let {
                                ensureFullVolume(it)
                                it.shuffleModeEnabled = false
                                it.setMediaItems(mediaItems, startIndex, clampedStartMs)
                                it.prepare()
                                it.play()
                            }
                        }
                    }

                    _positionState.value = PositionState(
                        currentPositionMs = 0L,
                        bufferedPositionMs = 0L,
                        durationMs = resolved.durationMs.coerceAtLeast(0L)
                    )
                    _playbackState.update {
                        it.copy(
                            currentTrack = resolved,
                            isPlaying = true,
                            isLoading = player == null || player.playbackState == Player.STATE_BUFFERING,
                            queue = updatedQueue,
                            queueIndex = startIndex,
                            shuffleMode = isSpotifyShuffleEnabled,
                            smartShuffleMode = currentShuffleMode,
                            errorMessage = null
                        )
                    }
                    notifyWidgetIfNeeded(force = true)
                    if (player?.isPlaying == true) {
                        startProgressPolling()
                    }
                }

                // Pre-resolve the next track in queue for smooth transitions
                val nextIndex = startIndex + 1
                if (nextIndex < updatedQueue.size) {
                    val nextTrack = updatedQueue[nextIndex]
                    val nextResolved = resolvePlayableTrack(nextTrack, downloadMgr)
                    if (nextResolved.mediaUri != nextTrack.mediaUri && nextResolved.mediaUri.isNotBlank()) {
                        withContext(Dispatchers.Main) {
                            if (generation == queueGenerationId && nextIndex in currentQueue.indices) {
                                val mutable = currentQueue.toMutableList()
                                mutable[nextIndex] = nextResolved
                                currentQueue = mutable
                                controller?.replaceMediaItem(nextIndex, nextResolved.toMediaItem())
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.e(TAG, "playTrack failed unexpectedly", e)
                withContext(Dispatchers.Main) {
                    if (generation == queueGenerationId) {
                        _playbackState.update {
                            it.copy(
                                isPlaying = false,
                                isLoading = false,
                                errorMessage = "Unable to play this track. Try again."
                            )
                        }
                        notifyWidgetIfNeeded(force = true)
                    }
                }
            }
        }
    }

    /**
     * Starts an immediate Same-Genre Radio queue seeded by [seedTrack] and ordered with
     * Spotify's balanced artist-spacing interleave, then enriches asynchronously online.
     */
    fun playSameGenreRadio(seedTrack: Track, genreOverride: MusicGenre? = null) {
        val targetGenre = genreOverride ?: getEffectiveGenre(seedTrack).let {
            if (it == MusicGenre.ALL) MusicGenre.inferGenre(seedTrack) else it
        }
        setGenreLock(targetGenre)
        val initialQueue = EchoRecommendationEngine.buildSameGenreOrderedQueue(
            seedTrack = seedTrack,
            candidates = SampleCatalog.sampleTracks,
            targetGenre = targetGenre,
            limit = 16
        )
        playTrack(seedTrack, initialQueue)

        // Enrich remaining queue with live online same-genre tracks
        val genAtStart = queueGenerationId
        scope.launch(Dispatchers.IO) {
            val live = SmartRadioQueue.generateRadioContinuationAsync(
                seedTrack = seedTrack,
                currentQueue = initialQueue,
                repository = repository,
                lockedGenre = targetGenre,
                autoMatchGenre = true
            )
            if (live.isEmpty()) return@launch
            withContext(Dispatchers.Main) {
                if (genAtStart != queueGenerationId) return@withContext
                val existingIds = currentQueue.mapTo(HashSet()) { it.id }
                val unique = live.filter { existingIds.add(it.id) }
                if (unique.isNotEmpty()) {
                    currentQueue = currentQueue + unique
                    originalQueueOrder = originalQueueOrder + unique
                    unique.forEach { controller?.addMediaItem(it.toMediaItem()) }
                    updateState()
                }
            }
        }
    }

    /**
     * Launches an endless deep Same-Genre Player station for any [MusicGenre] (hydrates across
     * all genre search queries + persisted/sample tracks up to 60 songs).
     */
    fun playGenreRadio(genre: MusicGenre) {
        setGenreLock(genre)
        scope.launch(Dispatchers.IO) {
            val queries = genre.searchQueries.ifEmpty { listOf("top hits") }.take(4)
            val online = if (genre == MusicGenre.ALL) {
                runCatching { repository.getDailyTop100() }.getOrDefault(emptyList())
            } else {
                coroutineScope {
                    queries.map { q ->
                        async { runCatching { repository.search(q) }.getOrDefault(emptyList()) }
                    }.awaitAll().flatten()
                }
            }
            val persisted = runCatching { repository.getAllPersistedTracks() }.getOrDefault(emptyList())
            val pool = (online + persisted + cachedRecentlyPlayed + cachedFavorites + SampleCatalog.sampleTracks)
                .distinctBy { SmartRadioQueue.normalizedSongKey(it.title, it.artistName) }
            val matching = if (genre == MusicGenre.ALL) {
                pool
            } else {
                pool.filter { genre.matchesTrack(it) || MusicGenre.inferGenre(it) == genre }
                    .ifEmpty { pool }
            }
            val seed = matching.firstOrNull() ?: SampleCatalog.sampleTracks.firstOrNull() ?: return@launch
            val orderedQueue = GenreAlbumCreator.buildMaxGenreTracks(
                targetGenre = genre,
                candidatePool = pool,
                seedTracks = listOf(seed),
                favorites = cachedFavorites,
                recentlyPlayed = cachedRecentlyPlayed,
                maxTracks = 60,
                harmonizeOrder = true
            ).ifEmpty {
                EchoRecommendationEngine.buildSameGenreOrderedQueue(
                    seedTrack = seed,
                    candidates = matching,
                    targetGenre = genre,
                    limit = 60
                )
            }
            withContext(Dispatchers.Main) {
                playTrack(orderedQueue.firstOrNull() ?: seed, orderedQueue)
            }
        }
    }

    /**
     * Infers the active genre from currently playing & recently played tracks and launches
     * a continuous deep Same-Genre Player queue following the user's played songs.
     */
    fun playPlayedSongsSameGenre(seedOverride: Track? = null): MusicGenre {
        val activeSeed = seedOverride ?: _playbackState.value.currentTrack ?: cachedRecentlyPlayed.firstOrNull()
        val inferred = GenreAlbumCreator.detectPlayedSongsGenre(
            currentTrack = activeSeed,
            recentlyPlayed = cachedRecentlyPlayed,
            favorites = cachedFavorites
        )
        if (activeSeed != null) {
            playSameGenreRadio(activeSeed, inferred)
        } else {
            playGenreRadio(inferred)
        }
        return inferred
    }

    fun setGenreLock(genre: MusicGenre) {
        _activeGenreLock.value = genre
        SettingsManager.setGenreLock(genre)
        if (genre != MusicGenre.ALL) {
            // Re-align upcoming continuation if queue is low
            _playbackState.value.currentTrack?.let { maybeAppendSmartRadio(it, queueGenerationId) }
        }
    }

    fun setAutoMatchGenre(enabled: Boolean) {
        _autoMatchGenre.value = enabled
        SettingsManager.setAutoMatchGenre(enabled)
        if (enabled) {
            setGenreLock(MusicGenre.ALL)
        }
    }

    fun lockGenreToCurrentTrack() {
        val current = _playbackState.value.currentTrack ?: return
        val inferred = MusicGenre.inferGenre(current)
        setGenreLock(inferred)
    }

    fun togglePlayPause() {
        val state = _playbackState.value
        val player = controller
        if (player == null) {
            val targetTrack = state.currentTrack ?: EchoWidgetManager.getPersistedTrack(context)
            if (targetTrack != null) {
                playTrack(targetTrack, currentQueue.ifEmpty { listOf(targetTrack) })
            } else {
                pendingAction = { togglePlayPause() }
            }
            return
        }
        if (state.errorMessage != null || player.mediaItemCount == 0 || player.playbackState == Player.STATE_IDLE) {
            val current = state.currentTrack ?: EchoWidgetManager.getPersistedTrack(context)
            if (current != null) {
                playTrack(current, currentQueue.ifEmpty { listOf(current) })
                return
            }
        }
        if (player.playbackState == Player.STATE_ENDED) {
            player.seekTo(player.currentMediaItemIndex.coerceAtLeast(0), 0L)
            player.play()
            return
        }
        if (player.isPlaying) player.pause() else player.play()
    }

    fun skipNext() {
        val player = controller
        if (player == null) {
            pendingAction = { skipNext() }
            return
        }
        val currentTrack = _playbackState.value.currentTrack
        val pos = player.currentPosition
        if (currentTrack != null && pos in 1L..24_999L) {
            EchoRecommendationEngine.recordEarlySkip(currentTrack)
        }
        if (player.hasNextMediaItem()) {
            ensureFullVolume(player)
            player.seekToNextMediaItem()
        } else {
            val nextIdx = (_playbackState.value.queueIndex + 1)
            if (nextIdx in currentQueue.indices) {
                playTrack(currentQueue[nextIdx], currentQueue)
            }
        }
    }

    fun skipPrevious() {
        val player = controller
        if (player == null) {
            pendingAction = { skipPrevious() }
            return
        }
        ensureFullVolume(player)
        if (player.currentPosition > 3000L || !player.hasPreviousMediaItem()) {
            player.seekTo(0L)
        } else {
            player.seekToPreviousMediaItem()
        }
    }

    fun seekTo(positionMs: Long) {
        ensureFullVolume(controller)
        controller?.seekTo(positionMs)
        val dur = controller?.duration?.coerceAtLeast(0L) ?: _playbackState.value.durationMs
        _positionState.value = PositionState(
            currentPositionMs = positionMs,
            bufferedPositionMs = _positionState.value.bufferedPositionMs,
            durationMs = dur
        )
        val activeTrack = _playbackState.value.currentTrack
        val playing = controller?.isPlaying == true
        if (activeTrack != null) {
            discordPresence.updatePresence(
                track = activeTrack,
                quality = TrackDownloadManager.getInstance(context).downloadQuality.value,
                isPlaying = playing,
                positionMs = positionMs
            )
        }
        if (castPlayback.sessionState.value.isConnected) {
            castPlayback.seekTo(positionMs)
        }
        if (jamRepository.roomState.value.status == JamConnectionStatus.CONNECTED) {
            jamRepository.syncPlayback(activeTrack, positionMs, playing)
        }
        notifyWidgetIfNeeded(force = true)
    }

    /**
     * Spotify-style Shuffle Toggle:
     * Applies Unplayed-First + Balanced Artist-Spacing Shuffle to the upcoming queue
     * without interrupting the currently playing audio stream.
     */
    fun toggleShuffle() {
        val next = if (currentShuffleMode == ShuffleMode.OFF) ShuffleMode.SHUFFLE else ShuffleMode.OFF
        applyShuffleMode(next)
    }

    /**
     * Spotify 3-state Shuffle Cycle: OFF -> SHUFFLE -> SMART_SHUFFLE (with AI recommendations) -> OFF.
     */
    fun cycleShuffleMode() {
        val next = when (currentShuffleMode) {
            ShuffleMode.OFF -> ShuffleMode.SHUFFLE
            ShuffleMode.SHUFFLE -> ShuffleMode.SMART_SHUFFLE
            ShuffleMode.SMART_SHUFFLE -> ShuffleMode.OFF
        }
        applyShuffleMode(next)
    }

    private fun applyShuffleMode(nextMode: ShuffleMode) {
        currentShuffleMode = nextMode
        isSpotifyShuffleEnabled = nextMode != ShuffleMode.OFF
        val player = controller
        val currentIdx = player?.currentMediaItemIndex ?: _playbackState.value.queueIndex
        val activeTrack = currentQueue.getOrNull(currentIdx) ?: _playbackState.value.currentTrack

        if (currentQueue.size > 1 && activeTrack != null) {
            val reordered = when (nextMode) {
                ShuffleMode.SHUFFLE -> EchoRecommendationEngine.orderUnplayedFirstShuffle(
                    queue = currentQueue,
                    currentIndex = currentIdx.coerceIn(0, currentQueue.lastIndex),
                    playedSongKeys = SmartRadioQueue.getRecentlyPlayedKeysSnapshot()
                )
                ShuffleMode.SMART_SHUFFLE -> {
                    val smartBaseQueue = if (originalQueueOrder.isNotEmpty()) {
                        if (originalQueueOrder.any { it.id == activeTrack.id }) {
                            originalQueueOrder
                        } else {
                            listOf(activeTrack) + originalQueueOrder
                        }
                    } else {
                        currentQueue
                    }
                    EchoRecommendationEngine.buildSmartShuffleQueue(
                        queue = smartBaseQueue,
                        currentIndex = smartBaseQueue.indexOfFirst { it.id == activeTrack.id }
                            .takeIf { it >= 0 } ?: 0,
                        catalogPool = SampleCatalog.sampleTracks,
                        favorites = cachedFavorites,
                        recentlyPlayed = cachedRecentlyPlayed
                    )
                }
                ShuffleMode.OFF -> {
                    val base = originalQueueOrder.ifEmpty { currentQueue }
                    val baseActiveIdx = base.indexOfFirst { it.id == activeTrack.id }
                    if (baseActiveIdx != -1) {
                        val tail = base.subList(baseActiveIdx + 1, base.size)
                        val head = base.subList(0, baseActiveIdx)
                        listOf(activeTrack) + tail + head
                    } else {
                        currentQueue
                    }
                }
            }

            if (player != null && currentIdx in 0 until player.mediaItemCount) {
                if (currentIdx + 1 < player.mediaItemCount) {
                    player.removeMediaItems(currentIdx + 1, player.mediaItemCount)
                }
                if (currentIdx > 0) {
                    player.removeMediaItems(0, currentIdx)
                }
                val upcoming = reordered.drop(1)
                if (upcoming.isNotEmpty()) {
                    player.addMediaItems(upcoming.map { it.toMediaItem() })
                }
            }
            currentQueue = reordered
        }

        _playbackState.update {
            it.copy(
                shuffleMode = isSpotifyShuffleEnabled,
                smartShuffleMode = currentShuffleMode,
                queue = currentQueue,
                queueIndex = controller?.currentMediaItemIndex ?: 0
            )
        }
        notifyWidgetIfNeeded()
    }

    /**
     * Reorders upcoming queue tracks via Spotify Harmonize (BPM + Camelot harmonic key flow).
     * Returns average harmonic compatibility (0f..1f).
     */
    fun harmonizeUpcomingQueue(): Float {
        if (currentQueue.size < 3) return 1f
        val currentIdx = (controller?.currentMediaItemIndex ?: _playbackState.value.queueIndex)
            .coerceIn(0, currentQueue.lastIndex)
        val activeAndPast = currentQueue.subList(0, currentIdx + 1)
        val upcoming = currentQueue.subList(currentIdx + 1, currentQueue.size)
        if (upcoming.size < 2) return 1f

        val (harmonized, avgScore) = EchoRecommendationEngine.harmonizeTracks(upcoming)
        val newQueue = activeAndPast + harmonized
        val player = controller
        if (player != null && currentIdx in 0 until player.mediaItemCount) {
            if (currentIdx + 1 < player.mediaItemCount) {
                player.removeMediaItems(currentIdx + 1, player.mediaItemCount)
            }
            player.addMediaItems(harmonized.map { it.toMediaItem() })
        }
        currentQueue = newQueue
        _playbackState.update { it.copy(queue = currentQueue) }
        return avgScore
    }

    fun toggleRepeat() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    fun toggleFavorite(track: Track) {
        scope.launch(Dispatchers.IO) {
            val newStatus = repository.toggleFavorite(track)
            EchoTasteMlModel.recordInteraction(
                track = track.copy(isFavorite = newStatus),
                signal = if (newStatus) TasteSignalType.LIKE else TasteSignalType.UNLIKE
            )
            withContext(Dispatchers.Main) {
                _playbackState.update { state ->
                    val updatedCurrent = if (state.currentTrack?.id == track.id) {
                        state.currentTrack.copy(isFavorite = newStatus)
                    } else state.currentTrack
                    val updatedQueue = state.queue.map {
                        if (it.id == track.id) it.copy(isFavorite = newStatus) else it
                    }
                    currentQueue = currentQueue.map {
                        if (it.id == track.id) it.copy(isFavorite = newStatus) else it
                    }
                    originalQueueOrder = originalQueueOrder.map {
                        if (it.id == track.id) it.copy(isFavorite = newStatus) else it
                    }
                    state.copy(currentTrack = updatedCurrent, queue = updatedQueue)
                }
            }
        }
    }

    /**
     * Splices [track] directly after the currently playing track (Spotify/LastWave Play Next).
     */
    fun playNext(track: Track) {
        if (currentQueue.isEmpty()) {
            playTrack(track)
            return
        }
        val currentIdx = (controller?.currentMediaItemIndex ?: _playbackState.value.queueIndex)
            .coerceIn(0, currentQueue.lastIndex)
        val insertPos = currentIdx + 1
        val activeTrack = currentQueue.getOrNull(currentIdx)

        // Remove duplicate upcoming entries in player if present
        val ctrlCount = controller?.mediaItemCount ?: 0
        for (i in currentQueue.lastIndex downTo (currentIdx + 1)) {
            if (currentQueue[i].id == track.id && i < ctrlCount) {
                controller?.removeMediaItem(i)
            }
        }

        currentQueue = EchoRecommendationEngine.insertPlayNext(currentQueue, currentIdx, track)
        val origIdx = activeTrack?.let { a -> originalQueueOrder.indexOfFirst { it.id == a.id } }
            ?.takeIf { it >= 0 } ?: currentIdx.coerceIn(0, (originalQueueOrder.size - 1).coerceAtLeast(0))
        originalQueueOrder = EchoRecommendationEngine.insertPlayNext(originalQueueOrder, origIdx, track)
        controller?.addMediaItem(insertPos.coerceAtMost(controller?.mediaItemCount ?: insertPos), track.toMediaItem())
        _playbackState.update {
            it.copy(queue = currentQueue, queueIndex = controller?.currentMediaItemIndex ?: currentIdx)
        }
    }

    fun addToQueue(track: Track) {
        currentQueue = currentQueue + track
        originalQueueOrder = originalQueueOrder + track
        controller?.addMediaItem(track.toMediaItem())
        _playbackState.update { it.copy(queue = currentQueue) }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in currentQueue.indices || toIndex !in currentQueue.indices || fromIndex == toIndex) return
        val updated = currentQueue.toMutableList()
        val item = updated.removeAt(fromIndex)
        updated.add(toIndex, item)
        currentQueue = updated
        val ctrlCount = controller?.mediaItemCount ?: 0
        if (fromIndex < ctrlCount && toIndex < ctrlCount) {
            controller?.moveMediaItem(fromIndex, toIndex)
        }
        val nextQueueIdx = controller?.currentMediaItemIndex ?: run {
            val prevIdx = _playbackState.value.queueIndex
            when {
                prevIdx == fromIndex -> toIndex
                fromIndex < prevIdx && toIndex >= prevIdx -> prevIdx - 1
                fromIndex > prevIdx && toIndex <= prevIdx -> prevIdx + 1
                else -> prevIdx
            }
        }
        _playbackState.update { it.copy(queue = currentQueue, queueIndex = nextQueueIdx) }
    }

    fun removeFromQueue(index: Int) {
        if (index !in currentQueue.indices) return
        val updated = currentQueue.toMutableList()
        val removed = updated.removeAt(index)
        currentQueue = updated
        originalQueueOrder = originalQueueOrder.filterNot { it.id == removed.id }
        val ctrlCount = controller?.mediaItemCount ?: 0
        if (index < ctrlCount) {
            controller?.removeMediaItem(index)
        }
        if (currentQueue.isEmpty()) {
            _positionState.value = PositionState()
            _playbackState.update {
                it.copy(
                    currentTrack = null,
                    isPlaying = false,
                    isLoading = false,
                    queue = emptyList(),
                    queueIndex = 0
                )
            }
            notifyWidgetIfNeeded(force = true)
        } else {
            val nextIdx = (controller?.currentMediaItemIndex ?: _playbackState.value.queueIndex)
                .coerceIn(0, currentQueue.lastIndex)
            _playbackState.update {
                it.copy(
                    currentTrack = currentQueue.getOrNull(nextIdx),
                    queue = currentQueue,
                    queueIndex = nextIdx
                )
            }
        }
    }

    /**
     * Clears all upcoming tracks after the currently playing item without interrupting playback.
     */
    fun clearUpcomingQueue() {
        val player = controller
        val currentIdx = (player?.currentMediaItemIndex ?: _playbackState.value.queueIndex)
            .coerceIn(0, (currentQueue.size - 1).coerceAtLeast(0))
        if (currentQueue.size <= currentIdx + 1) return

        val kept = currentQueue.subList(0, currentIdx + 1).toList()
        currentQueue = kept
        originalQueueOrder = kept
        if (player != null && currentIdx + 1 < player.mediaItemCount) {
            player.removeMediaItems(currentIdx + 1, player.mediaItemCount)
        }
        _playbackState.update { it.copy(queue = currentQueue, queueIndex = currentIdx) }
        notifyWidgetIfNeeded()
    }

    /**
     * Re-orders upcoming tracks with Spotify's Unplayed-First + Artist-Balanced shuffle
     * while keeping the active track playing seamlessly.
     */
    fun shuffleUpcomingQueue() {
        val player = controller
        val currentIdx = (player?.currentMediaItemIndex ?: _playbackState.value.queueIndex)
            .coerceIn(0, (currentQueue.size - 1).coerceAtLeast(0))
        if (currentQueue.size <= currentIdx + 2) return

        val playedOrCurrent = currentQueue.subList(0, currentIdx + 1)
        val upcoming = currentQueue.subList(currentIdx + 1, currentQueue.size)
        val shuffledUpcoming = EchoRecommendationEngine.orderUnplayedFirstShuffle(
            queue = upcoming,
            currentIndex = 0,
            playedSongKeys = SmartRadioQueue.getRecentlyPlayedKeysSnapshot()
        )
        val newQueue = playedOrCurrent + shuffledUpcoming
        currentQueue = newQueue
        if (player != null && currentIdx + 1 < player.mediaItemCount) {
            player.removeMediaItems(currentIdx + 1, player.mediaItemCount)
            player.addMediaItems(shuffledUpcoming.map { it.toMediaItem() })
        }
        _playbackState.update { it.copy(queue = currentQueue, queueIndex = currentIdx) }
        notifyWidgetIfNeeded()
    }

    fun playQueueIndex(index: Int) {
        if (index !in currentQueue.indices) return
        controller?.seekTo(index, 0L)
    }

    fun setSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepTimerEndOfTrack = false
        if (minutes <= 0) {
            _sleepTimerRemainingSeconds.value = null
            return
        }
        val totalSeconds = minutes * 60L
        _sleepTimerRemainingSeconds.value = totalSeconds
        sleepTimerJob = scope.launch {
            var remaining = totalSeconds
            while (remaining > 0 && isActive) {
                delay(1000)
                remaining--
                _sleepTimerRemainingSeconds.value = remaining
            }
            if (remaining <= 0) {
                controller?.pause()
                _sleepTimerRemainingSeconds.value = null
            }
        }
    }

    fun setSleepTimerEndOfTrack() {
        sleepTimerJob?.cancel()
        sleepTimerEndOfTrack = true
        val posState = _positionState.value
        val durMs = if (posState.durationMs > 0L) posState.durationMs else _playbackState.value.durationMs
        val initialRem = if (durMs > 0L) {
            ((durMs - posState.currentPositionMs) / 1000L).coerceAtLeast(1L)
        } else null
        _sleepTimerRemainingSeconds.value = initialRem
        sleepTimerJob = scope.launch {
            while (isActive && sleepTimerEndOfTrack) {
                delay(1000)
                val p = _positionState.value
                val s = _playbackState.value
                val totalDur = if (p.durationMs > 0L) p.durationMs else s.durationMs
                if (totalDur <= 0L) {
                    _sleepTimerRemainingSeconds.value = null
                    continue
                }
                val rem = ((totalDur - p.currentPositionMs) / 1000L).coerceAtLeast(0L)
                // Countdown display only. The pause happens in onMediaItemTransition on the
                // real track end; positionState can be stale while the UI is hidden, so pausing
                // from here could cut the next song short.
                _sleepTimerRemainingSeconds.value = rem
            }
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepTimerEndOfTrack = false
        _sleepTimerRemainingSeconds.value = null
    }

    fun stopAndClear() {
        playJob?.cancel()
        playJob = null
        continuationJob?.cancel()
        continuationJob = null
        cancelSleepTimer()
        controller?.stop()
        controller?.clearMediaItems()
        currentQueue = emptyList()
        originalQueueOrder = emptyList()
        _positionState.value = PositionState()
        _playbackState.update {
            it.copy(
                currentTrack = null,
                isPlaying = false,
                isLoading = false,
                errorMessage = null,
                queue = emptyList(),
                queueIndex = 0,
            )
        }
        notifyWidgetIfNeeded(force = true)
    }

    fun release() {
        stopProgressPolling()
        cancelSleepTimer()
        discordPresence.clearPresence()
        hapticsController.detach()
        dualDeckMixer.release()
        castPlayback.release()
        playJob?.cancel()
        playJob = null
        continuationJob?.cancel()
        continuationJob = null
        pendingAction = null
        playerListener?.let { listener ->
            controller?.removeListener(listener)
        }
        playerListener = null
        controllerFuture?.let { future ->
            MediaController.releaseFuture(future)
        }
        controllerFuture = null
        controller = null
        kotlinx.coroutines.CoroutineScope(scope.coroutineContext).let {
            scope.coroutineContext[Job]?.cancel()
        }
        synchronized(MusicController::class.java) {
            if (INSTANCE === this) {
                INSTANCE = null
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        _playbackSpeed.value = clamped
        SettingsManager.setPlaybackSpeed(clamped)
        controller?.setPlaybackSpeed(clamped)
    }

    fun setSmartRadioEnabled(enabled: Boolean) {
        _isSmartRadioEnabled.value = enabled
        SettingsManager.setSmartRadioEnabled(enabled)
    }

    fun playFirstTrack() {
        val tracks = SampleCatalog.sampleTracks
        if (tracks.isNotEmpty()) {
            playTrack(tracks.first(), tracks)
        }
    }

    private fun Track.toMediaItem(): MediaItem {
        val artUri = if (coverArtUrl.isNotBlank()) Uri.parse(coverArtUrl) else null
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artistName)
            .setAlbumTitle(albumName)
            .setArtworkUri(artUri)
            .build()

        val safeUri = if (mediaUri.isNotBlank() &&
            !mediaUri.startsWith("saavn_enc:") &&
            !mediaUri.contains("codeskulptor") &&
            !mediaUri.contains("googleapis.com")
        ) {
            mediaUri
        } else {
            ""
        }

        return MediaItem.Builder()
            .setMediaId(id)
            .apply {
                if (safeUri.isNotBlank()) {
                    setUri(safeUri)
                } else {
                    setUri(Uri.EMPTY)
                }
            }
            .setMediaMetadata(metadata)
            .build()
    }

    companion object {
        private const val TAG = "EchoMusicController"
        private const val MAX_ERROR_SKIPS = 3

        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var INSTANCE: MusicController? = null

        fun getInstance(context: Context): MusicController {
            return INSTANCE ?: synchronized(this) {
                val instance = MusicController(context.applicationContext)
                INSTANCE = instance
                instance
            }
        }
    }
}

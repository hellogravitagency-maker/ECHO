package com.spotify.clone.core.player

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.spotify.clone.core.cast.EchoCastPlayback
import com.spotify.clone.core.lyrics.ExtrapolatingPositionClock
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.FullTrackStreamResolver
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.data.runCatchingCancellable
import com.spotify.clone.core.download.TrackDownloadManager
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.MusicMood
import com.spotify.clone.core.model.PlaybackState
import com.spotify.clone.core.model.PositionState
import com.spotify.clone.core.model.RepeatMode
import com.spotify.clone.core.model.ShuffleMode
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.automix.AutoMixPreferences
import com.spotify.clone.core.player.haptics.MusicHapticsController
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.EchoTasteMlModel
import com.spotify.clone.core.recommendation.GenreAlbumCreator
import com.spotify.clone.core.recommendation.TasteSignalType
import com.spotify.clone.core.recommendation.model.TrackKey
import com.spotify.clone.core.recommendation.queue.BalancedShuffle
import com.spotify.clone.core.recommendation.queue.SessionNextTrack
import com.spotify.clone.core.recommendation.queue.SmartShuffle
import com.spotify.clone.core.signals.EndReason
import com.spotify.clone.core.signals.ExplicitSignal
import com.spotify.clone.core.signals.PlaySource
import com.spotify.clone.core.signals.SignalStoreProvider
import com.spotify.clone.core.settings.SettingsManager
import com.spotify.clone.core.telemetry.EchoTelemetryManager
import com.spotify.clone.core.social.discord.DiscordPresenceManager
import com.spotify.clone.core.social.jam.JamConnectionStatus
import com.spotify.clone.core.social.jam.JamHostServer
import com.spotify.clone.core.social.jam.JamParticipationMode
import com.spotify.clone.core.social.jam.JamProtocol
import com.spotify.clone.core.social.jam.JamQueueItem
import com.spotify.clone.core.social.jam.JamRepository
import com.spotify.clone.core.social.jam.RemoteJamSyncEvent
import com.spotify.clone.core.social.scrobble.ScrobbleManager
import com.spotify.clone.core.notifications.EchoNotificationManager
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
    private val pendingActions = ArrayDeque<() -> Unit>()
    private var playerListener: Player.Listener? = null
    private var lastWidgetTrackId: String? = null
    private var lastWidgetIsPlaying: Boolean? = null
    private var lastWidgetError: String? = null
    private var lastWidgetProgressMs: Long = 0L

    private val repository = AudioRepository(context.applicationContext)
    private val scrobbleManager = ScrobbleManager.getInstance(context.applicationContext)
    private val discordPresence = DiscordPresenceManager.getInstance(context.applicationContext)
    private val jamRepository = JamRepository.getInstance(context.applicationContext)
    val hapticsController = MusicHapticsController(context.applicationContext)
    val castPlayback = EchoCastPlayback(context.applicationContext)

    /**
     * App-wide playback clock for lyrics: read `positionClock.positionMs()` per frame, no polling.
     * Fed on play/pause/seek/speed/buffering/track change and re-synced about once a second.
     */
    val positionClock = ExtrapolatingPositionClock()

    private val signalStore by lazy { SignalStoreProvider.get(context) }
    private val telemetryManager by lazy { EchoTelemetryManager.getInstance(context) }

    /** Exactly one PlayEvent per track start. Sinks leave Main (store hops itself, ML runs on Default). */
    private val tracker = ListeningTracker(
        onPlay = { event ->
            signalStore.recordPlayAsync(event)
            telemetryManager.onPlayEvent(event)
        },
        onOutcome = { scope.launch(Dispatchers.Default) { EchoTasteMlModel.recordOutcome(it) } }
    )
    private var pendingSource = PlaySource.USER
    private val autoplayIds: MutableSet<String> = HashSet()
    private val retriedErrorTrackIds: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    private var autoplayRun = 0
    private var lastEqGenre: MusicGenre? = null
    private var lastClockResyncMs = 0L
    private var lastJamHeartbeatMs = 0L
    private var lastRemoteJamRevision = 0L
    private var lastParticipationMode: JamParticipationMode? = null
    private var jamInFlightTrackKey: String? = null
    private var pendingJamSyncAfterLoad: RemoteJamSyncEvent? = null

    private var queueRevision = 0L
    private var quietQueue = false
    private var scheduledKey: Pair<Long, Int>? = null

    private val preResolver = QueuePreResolver(
        scope = scope,
        needsResolve = { FullTrackStreamResolver.needsResolution(it) },
        resolve = { t ->
            withContext(Dispatchers.IO) { resolvePlayableTrack(t, TrackDownloadManager.getInstance(context)) }
        },
        onResolved = ::applyPreResolved
    )

    /** Queue changes bump the revision, cancel stale async work and re-arm the look-ahead. */
    private var currentQueue: List<Track> = emptyList()
        set(value) {
            field = value
            if (quietQueue) return
            queueRevision++
            preResolver.cancel()
            _playbackState.update { it.copy(queue = value, queueRevision = queueRevision) }
            scope.launch { schedulePreResolve() }
        }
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

    private val _activeMoodLock = MutableStateFlow<MusicMood?>(null)
    val activeMoodLock: StateFlow<MusicMood?> = _activeMoodLock.asStateFlow()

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
        observeJam()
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
                while (pendingActions.isNotEmpty()) {
                    pendingActions.removeFirst().invoke()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to connect to MediaController", e)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    @OptIn(UnstableApi::class)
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
                durationMs = meta.durationMs ?: 0L,
                mediaUri = (item.localConfiguration?.uri ?: item.requestMetadata.mediaUri)?.toString() ?: ""
            )
        }
        originalQueueOrder = currentQueue
    }

    /** Hard re-anchor of [positionClock] from the player (play/pause/seek/speed/buffering/track change). */
    private fun syncClock() {
        val p = controller ?: return
        positionClock.setAnchor(
            p.currentPosition.coerceAtLeast(0L),
            p.isPlaying,
            p.playbackParameters.speed,
            p.playbackState == Player.STATE_BUFFERING
        )
    }

    private fun sourceFor(track: Track, reason: Int): PlaySource = when {
        SmartShuffle.isRecommended(track) -> PlaySource.SMART_SHUFFLE
        track.id in autoplayIds -> PlaySource.RADIO
        reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> PlaySource.AUTO_ADVANCE
        reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> PlaySource.USER
        else -> pendingSource
    }

    private fun setupPlayerListener(player: MediaController) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) consecutiveErrorSkips = 0
                tracker.setPlaying(isPlaying)
                syncClock()
                updateState()
                val activeTrack = _playbackState.value.currentTrack
                telemetryManager.onPlaybackStateChanged(activeTrack, isPlaying)
                val posMs = player.currentPosition.coerceAtLeast(0L)
                if (activeTrack != null) {
                    discordPresence.updatePresence(
                        track = activeTrack,
                        quality = TrackDownloadManager.getInstance(context).downloadQuality.value,
                        isPlaying = isPlaying,
                        positionMs = posMs
                    )
                }
                if (isJamHostSession()) {
                    val bufferingWithPlayIntent = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING
                    if (!bufferingWithPlayIntent) {
                        publishJamHostState(activeTrack, posMs, isPlaying)
                    }
                }
                if (castPlayback.sessionState.value.isConnected &&
                    castPlayback.sessionState.value.isPlaying != isPlaying
                ) {
                    castPlayback.togglePlayPause()
                }
                if (isPlaying) startProgressPolling() else stopProgressPolling()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    tracker.end(EndReason.COMPLETED)
                    if (sleepTimerEndOfTrack) {
                        controller?.pause()
                        cancelSleepTimer()
                        EchoNotificationManager.showSleepTimerEnded(context)
                    }
                }
                syncClock()
                _playbackState.update { it.copy(isLoading = playbackState == Player.STATE_BUFFERING) }
                updateState()
                if (playbackState == Player.STATE_READY) {
                    if (isJamHostSession() && player.playWhenReady) {
                        lastJamHeartbeatMs = android.os.SystemClock.elapsedRealtime()
                        publishJamHostState(
                            _playbackState.value.currentTrack,
                            player.currentPosition.coerceAtLeast(0L),
                            player.isPlaying || player.playWhenReady
                        )
                    } else if (isJamGuestSession()) {
                        val pending = pendingJamSyncAfterLoad
                        if (pending != null) {
                            pendingJamSyncAfterLoad = null
                            applyRemoteJamSync(pending, forceReapply = true)
                        }
                    }
                }
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                tracker.setSpeed(playbackParameters.speed)
                syncClock()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) = syncClock()

            override fun onPlayerError(error: PlaybackException) {
                Log.e(TAG, "Playback error: ${error.errorCodeName}", error)
                tracker.end(EndReason.ERROR)
                val current = _playbackState.value.currentTrack
                if (current != null && (current.mediaUri.isBlank() || FullTrackStreamResolver.needsResolution(current))) {
                    resolveTrackInBackgroundIfNeeded(current, queueGenerationId)
                    return
                }
                if (current != null &&
                    (current.mediaUri.startsWith("http://", true) || current.mediaUri.startsWith("https://", true)) &&
                    retriedErrorTrackIds.add(current.id)
                ) {
                    resolveTrackInBackgroundIfNeeded(current, queueGenerationId, forceReResolve = true)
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
                val mediaId = mediaItem?.mediaId
                // Swapping in a re-resolved stream URL for the playing item is the same play, not a new start.
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
                    mediaId != null && tracker.isTracking(mediaId)
                ) {
                    syncClock()
                    updateState()
                    return
                }
                tracker.end(
                    when (reason) {
                        Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
                        Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> EndReason.COMPLETED
                        Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> EndReason.SKIPPED_EARLY
                        else -> EndReason.REPLACED
                    }
                )
                val track = currentQueue.getOrNull(player.currentMediaItemIndex)?.takeIf { it.id == mediaId }
                    ?: currentQueue.find { it.id == mediaId }
                val genAtStart = queueGenerationId
                // Only a natural track end triggers "end of track"; a manual skip or a
                // new queue (PLAYLIST_CHANGED) must not pause playback.
                if (sleepTimerEndOfTrack && (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                        reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)) {
                    controller?.pause()
                    cancelSleepTimer()
                    EchoNotificationManager.showSleepTimerEnded(context)
                    if (track != null) {
                        _playbackState.update { it.copy(currentTrack = track, errorMessage = null) }
                        tracker.start(track, sourceFor(track, reason), player.currentMediaItemIndex, isSpotifyShuffleEnabled, playing = false)
                        resolveTrackInBackgroundIfNeeded(track, genAtStart)
                    }
                    syncClock()
                    updateState()
                    return
                }

                if (track != null) {
                    _playbackState.update { it.copy(currentTrack = track, errorMessage = null) }
                    tracker.start(
                        track = track,
                        source = sourceFor(track, reason),
                        queuePosition = player.currentMediaItemIndex,
                        shuffled = isSpotifyShuffleEnabled,
                        playing = player.isPlaying,
                        repeat = reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                    )
                    pendingSource = PlaySource.USER
                    SmartRadioQueue.recordTrackPlayed(track)
                    applyAutoGenreEqIfEnabled(track)
                    scrobbleManager.onTrackStarted(track)
                    telemetryManager.onPlaybackStateChanged(track, player.isPlaying)
                    discordPresence.updatePresence(
                        track = track,
                        quality = TrackDownloadManager.getInstance(context).downloadQuality.value,
                        isPlaying = player.isPlaying,
                        positionMs = 0L
                    )
                    if (castPlayback.sessionState.value.isConnected) {
                        castPlayback.castTrack(track, 0L)
                    }
                    if (isJamHostSession()) {
                        publishJamHostState(track, 0L, player.isPlaying || player.playWhenReady)
                    }
                    // Legacy counters + DB lastPlayed, once per start, off Main.
                    scope.launch(Dispatchers.IO) {
                        EchoRecommendationEngine.recordTrackPlay(track)
                        try { repository.recordTrackPlayed(track) } catch (_: Exception) {}
                    }
                    maybeAppendSmartRadio(track, genAtStart)
                    resolveTrackInBackgroundIfNeeded(track, genAtStart)
                }
                syncClock()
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
        if (!_isSmartRadioEnabled.value || remaining > 2 || currentQueue.isEmpty() || continuationJob?.isActive == true ||
            autoplayRun >= SessionNextTrack.MAX_AUTOPLAY_RUN
        ) {
            return
        }
        val snapshot = currentQueue.toList()
        val locked = _activeGenreLock.value
        val lockedMood = _activeMoodLock.value
        val autoMatch = _autoMatchGenre.value

        continuationJob = scope.launch(Dispatchers.IO) {
            val autoAdd = SmartRadioQueue.generateRadioContinuationAsync(
                seedTrack = currentTrack,
                currentQueue = snapshot,
                repository = repository,
                lockedGenre = locked,
                autoMatchGenre = autoMatch,
                lastPlays = listOf(currentTrack) + cachedRecentlyPlayed.take(4),
                lockedMood = lockedMood,
                favorites = cachedFavorites
            )
            if (autoAdd.isEmpty()) return@launch
            withContext(Dispatchers.Main) {
                if (genAtStart != queueGenerationId) return@withContext
                val existingIds = currentQueue.mapTo(HashSet()) { it.id }
                val unique = autoAdd.filter { existingIds.add(it.id) }
                if (unique.isNotEmpty()) {
                    autoplayIds += unique.map { it.id }
                    autoplayRun += unique.size
                    currentQueue = currentQueue + unique
                    originalQueueOrder = originalQueueOrder + unique
                    val p = controller
                    if (p != null) {
                        unique.forEach { p.addMediaItem(it.toMediaItem()) }
                    } else {
                        pendingActions.addLast {
                            unique.forEach { controller?.addMediaItem(it.toMediaItem()) }
                        }
                    }
                    EchoNotificationManager.showSmartRadioStarted(context, currentTrack, unique.size)
                    updateState()
                }
            }
        }
    }

    private fun resolveTrackInBackgroundIfNeeded(
        track: Track,
        genAtStart: Long,
        forceReResolve: Boolean = false
    ) {
        val downloadMgr = TrackDownloadManager.getInstance(context)
        if (downloadMgr.isTrackDownloaded(track.id)) return
        if (!forceReResolve && !FullTrackStreamResolver.needsResolution(track)) return
        if (!resolvingTrackIds.add(track.id)) return
        val failedUri = track.mediaUri.takeIf { forceReResolve && it.isNotBlank() }
        val resolveTarget = if (failedUri != null) track.copy(mediaUri = "") else track

        scope.launch(Dispatchers.IO) {
            try {
                val resolved = resolvePlayableTrack(resolveTarget, downloadMgr, forceReResolve = forceReResolve)
                withContext(Dispatchers.Main) {
                    if (genAtStart != queueGenerationId) return@withContext
                    val idx = currentQueue.indexOfFirst { it.id == track.id }
                    val gotFreshStream = resolved.mediaUri.isNotBlank() &&
                        !resolved.mediaUri.startsWith("saavn_enc:") &&
                        resolved.mediaUri != resolveTarget.mediaUri &&
                        resolved.mediaUri != failedUri
                    if (gotFreshStream) {
                        if (idx != -1) {
                            swapResolved(idx, resolved)
                            val player = controller
                            val currentPos = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
                            val wasIdleOrErrored = player?.playbackState == Player.STATE_IDLE
                            player?.replaceMediaItem(idx, resolved.toMediaItem())
                            val isActiveSlot = player == null || player.currentMediaItemIndex == idx
                            if (player?.currentMediaItemIndex == idx) {
                                player.seekTo(idx, currentPos)
                                if (wasIdleOrErrored) {
                                    player.prepare()
                                    player.play()
                                }
                            }
                            if (isActiveSlot && _playbackState.value.currentTrack?.id == track.id) {
                                _playbackState.update { it.copy(currentTrack = resolved, errorMessage = null) }
                                if (castPlayback.sessionState.value.isConnected) {
                                    castPlayback.castTrack(resolved, currentPos)
                                }
                            }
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
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.w(TAG, "Background stream resolution failed for '${track.title}': ${e.message}")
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

    /** Replaces slot [idx] with its resolved twin. Same queue structure, so no revision bump and no cancel. */
    private fun swapResolved(idx: Int, resolved: Track) {
        quietQueue = true
        try {
            currentQueue = currentQueue.toMutableList().also { it[idx] = resolved }
        } finally {
            quietQueue = false
        }
        originalQueueOrder = originalQueueOrder.map { if (it.id == resolved.id) resolved else it }
    }

    /** Look-ahead result: swap the URL in, but only for a slot that is still upcoming. */
    private fun applyPreResolved(resolved: Track) {
        val player = controller ?: return
        val from = player.currentMediaItemIndex + 1
        val idx = (from until minOf(currentQueue.size, player.mediaItemCount))
            .firstOrNull { currentQueue[it].id == resolved.id } ?: return
        swapResolved(idx, resolved)
        player.replaceMediaItem(idx, resolved.toMediaItem())
    }

    /** Arms the rolling pre-resolve for the next 3 upcoming tracks once per (queue revision, index). */
    private fun schedulePreResolve() {
        val idx = controller?.currentMediaItemIndex ?: return
        val key = queueRevision to idx
        if (key == scheduledKey) return
        scheduledKey = key
        preResolver.update(currentQueue.drop(idx + 1))
    }

    private suspend fun resolvePlayableTrack(
        track: Track,
        downloadMgr: TrackDownloadManager,
        isJamRemoteSync: Boolean = false,
        forceReResolve: Boolean = false
    ): Track {
        if (!forceReResolve && downloadMgr.isTrackDownloaded(track.id)) {
            return downloadMgr.resolveTrackForPlayback(track)
        }
        // In a Jam session, honor the host's unexpired HTTPS stream directly so guests never
        // re-search and drift onto a different language or dubbed version of the same title.
        if (!forceReResolve && isJamRemoteSync &&
            (track.mediaUri.startsWith("http://", true) || track.mediaUri.startsWith("https://", true)) &&
            !FullTrackStreamResolver.isPreviewOrExpiredUrl(track.mediaUri)
        ) {
            return track
        }
        if (!forceReResolve && !FullTrackStreamResolver.needsResolution(track)) {
            return track
        }
        val durationHint = track.durationMs.takeIf { it > 0L }
        if (forceReResolve) {
            FullTrackStreamResolver.invalidateTrackCache(
                title = track.title,
                artistName = track.artistName,
                albumName = track.albumName,
                durationMs = durationHint,
                languageHint = track.genre,
                trackIdHint = track.id
            )
        }
        return if (track.mediaUri.startsWith("saavn_enc:")) {
            val enc = track.mediaUri.removePrefix("saavn_enc:")
            val preferredBitrate = SettingsManager.preferredSaavnBitrate
            val url = FullTrackStreamResolver.resolveAuthToken(enc, bitrate = preferredBitrate)
                ?: (if (preferredBitrate != "320") FullTrackStreamResolver.resolveAuthToken(enc, bitrate = "320") else null)
                ?: (if (preferredBitrate != "160") FullTrackStreamResolver.resolveAuthToken(enc, bitrate = "160") else null)
                ?: FullTrackStreamResolver.resolveStreamUrl(
                    title = track.title,
                    artistName = track.artistName,
                    albumName = track.albumName,
                    durationMs = durationHint,
                    languageHint = track.genre,
                    trackIdHint = track.id
                )
            if (!url.isNullOrBlank()) track.copy(mediaUri = url) else track
        } else {
            val details = FullTrackStreamResolver.resolveTrackDetails(
                title = track.title,
                artistName = track.artistName,
                albumName = track.albumName,
                durationMs = durationHint,
                languageHint = track.genre,
                trackIdHint = track.id
            )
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
            val updatedState = state.copy(
                currentPositionMs = posState.currentPositionMs,
                bufferedPositionMs = posState.bufferedPositionMs
            )
            EchoWidgetManager.updateAll(context, updatedState)
            // Local ExoPlayer playback already displays Media3's sticky system media notification
            // via PlaybackService on CHANNEL_PLAYBACK; post standalone Cast updates only when casting.
            if (castPlayback.sessionState.value.isConnected) {
                EchoNotificationManager.showNowPlaying(
                    context = context,
                    track = state.currentTrack,
                    isPlaying = state.isPlaying
                )
            }
        }
    }

    private fun updateState() {
        val player = controller ?: return
        val activeMediaId = player.currentMediaItem?.mediaId
        // By index first: the same song can sit in the queue twice.
        val currentTrack = currentQueue.getOrNull(player.currentMediaItemIndex)?.takeIf { it.id == activeMediaId }
            ?: currentQueue.find { it.id == activeMediaId }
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
                queueRevision = queueRevision,
                queueIndex = player.currentMediaItemIndex,
                shuffleMode = isSpotifyShuffleEnabled,
                smartShuffleMode = currentShuffleMode
            )
        }
        notifyWidgetIfNeeded()
        schedulePreResolve()
    }

    /** Writes the genre EQ preset once per genre change, off Main. */
    private fun applyAutoGenreEqIfEnabled(track: Track) {
        if (!SettingsManager.autoGenreEq.value) return
        val genre = MusicGenre.inferGenre(track)
        if (genre == lastEqGenre) return
        lastEqGenre = genre
        val bands = when (genre) {
            MusicGenre.MASS_BEATS, MusicGenre.HIP_HOP, MusicGenre.ELECTRONIC -> listOf(5f, 3f, 0f, 2f, 4f)
            MusicGenre.MELODIES, MusicGenre.BOLLYWOOD -> listOf(-1f, 1f, 4f, 3f, 0f)
            MusicGenre.ROCK -> listOf(4f, 2f, -1f, 3f, 5f)
            MusicGenre.LO_FI, MusicGenre.INDIE -> listOf(2f, 2f, 1f, 0f, -1f)
            MusicGenre.DEVOTIONAL -> listOf(2f, 1f, 3f, 3f, 2f)
            else -> listOf(0f, 1f, 3f, 2f, 1f)
        }
        scope.launch(Dispatchers.IO) {
            val prefs = context.getSharedPreferences("spotify_eq_prefs", Context.MODE_PRIVATE)
            val editor = prefs.edit().putString("auto_eq_preset", "Auto (${genre.shortLabel})")
            bands.forEachIndexed { idx, v -> editor.putFloat("auto_band_$idx", v) }
            editor.apply()
            SettingsManager.notifyEqualizerChanged()
        }
    }

    private fun startProgressPolling() {
        if (controller?.isPlaying != true) return
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val player = controller
                if (player == null || !player.isPlaying) break

                val hasSubscribers = _positionState.subscriptionCount.value > 0
                val pos = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration.coerceAtLeast(0L)
                tracker.setDuration(dur)

                // Soft ~1 Hz drift correction of the lyrics clock; it only re-anchors when off by > 80 ms.
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastClockResyncMs >= 1_000L) {
                    lastClockResyncMs = now
                    positionClock.resync(pos, true, player.playbackParameters.speed)
                    telemetryManager.onPlaybackStateChanged(_playbackState.value.currentTrack, true)
                }

                if (hasSubscribers || _playbackState.value.durationMs != dur) {
                    _positionState.value = PositionState(
                        currentPositionMs = pos,
                        bufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L),
                        durationMs = dur
                    )
                    if (dur > 0L && _playbackState.value.durationMs != dur) {
                        _playbackState.update { it.copy(durationMs = dur) }
                    }
                }

                _playbackState.value.currentTrack?.let { scrobbleManager.onPlaybackProgress(it, pos) }

                if (isJamHostSession() && now - lastJamHeartbeatMs >= 2_000L) {
                    lastJamHeartbeatMs = now
                    publishJamHostState(_playbackState.value.currentTrack, pos, true)
                }

                if (now - lastWidgetProgressMs >= 5_000L) {
                    lastWidgetProgressMs = now
                    notifyWidgetIfNeeded(force = true)
                }

                delay(if (hasSubscribers) 150L else 500L)
            }
        }
    }

    private fun stopProgressPolling() {
        progressJob?.cancel()
        progressJob = null
    }

    fun playTrack(track: Track, queue: List<Track> = listOf(track), startPositionMs: Long = 0L) {
        if (isJamGuestSession()) {
            jamRepository.requestPlayTrack(track, startPositionMs)
            return
        }
        _activeMoodLock.value = null
        // Clear any old genre station lock when the user plays a track under auto-match mode
        // so Up Next strictly follows the newly played track's language, singers, and genre.
        if (_autoMatchGenre.value && _activeGenreLock.value != MusicGenre.ALL) {
            val clickedGenre = MusicGenre.inferGenre(track)
            if (clickedGenre != _activeGenreLock.value) {
                _activeGenreLock.value = MusicGenre.ALL
                SettingsManager.setGenreLock(MusicGenre.ALL)
            }
        }
        playTrackInternal(track = track, queue = queue, startPositionMs = startPositionMs, playWhenReady = true)
    }

    /**
     * Filters a heterogeneous list (such as Search hits or mixed charts) when a single track is
     * tapped so Up Next keeps only same-language tracks by the same singers or matching genre,
     * allowing Smart Radio to immediately fill any remaining Up Next slots consistently.
     */
    fun filterQueueForSeedSong(seedTrack: Track, rawQueue: List<Track>): List<Track> {
        if (rawQueue.size <= 1) return listOf(seedTrack)
        val seedLang = WorldOnboardingCatalog.inferLanguageFromTrack(seedTrack)
        val isConcreteLang = seedLang.isNotBlank() && !seedLang.equals("Global", ignoreCase = true)
        val seedGenre = MusicGenre.inferGenre(seedTrack)
        val seedSingers = WorldOnboardingCatalog.extractArtistTokens(seedTrack.artistName)
            .mapTo(HashSet()) { EchoRecommendationEngine.primaryArtistOf(it).lowercase() }
            .apply { add(EchoRecommendationEngine.primaryArtistOf(seedTrack.artistName).lowercase()) }
        val seedKey = SmartRadioQueue.normalizedSongKey(seedTrack.title, seedTrack.artistName)
        val seenKeys = HashSet<String>().apply { add(seedKey) }

        val sameSinger = ArrayList<Track>()
        val sameGenreAndLang = ArrayList<Track>()
        for (item in rawQueue) {
            if (item.id == seedTrack.id) continue
            val key = SmartRadioQueue.normalizedSongKey(item.title, item.artistName)
            if (!seenKeys.add(key)) continue
            val langOk = !isConcreteLang || WorldOnboardingCatalog.matchesLanguage(item, seedLang)
            if (!langOk) continue
            val sharesSinger = SmartRadioQueue.sharesAnySinger(item, seedSingers)
            if (sharesSinger) {
                sameSinger.add(item)
            } else if (seedGenre == MusicGenre.ALL || seedGenre.matchesTrack(item) || MusicGenre.inferGenre(item) == seedGenre) {
                sameGenreAndLang.add(item)
            }
        }
        return listOf(seedTrack) + sameSinger + sameGenreAndLang
    }

    private fun playTrackInternal(
        track: Track,
        queue: List<Track>,
        startPositionMs: Long,
        playWhenReady: Boolean,
        remoteSync: RemoteJamSyncEvent? = null,
        preserveOrder: Boolean = false
    ) {
        val baseQueue = queue.ifEmpty { listOf(track) }
        val clickedIdx = baseQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        originalQueueOrder = baseQueue
        val mode = if (preserveOrder) ShuffleMode.OFF else currentShuffleMode

        val generation = ++queueGenerationId
        playJob?.cancel()
        continuationJob?.cancel()
        retriedErrorTrackIds.clear()
        autoplayRun = 0
        autoplayIds.clear()
        pendingSource = PlaySource.USER
        // Picking another track while one plays counts as a skip; the new play is recorded by its transition.
        tracker.end(EndReason.SKIPPED_EARLY)

        _playbackState.update {
            it.copy(
                currentTrack = track,
                isPlaying = playWhenReady,
                isLoading = true,
                queue = baseQueue,
                queueIndex = clickedIdx,
                shuffleMode = isSpotifyShuffleEnabled,
                smartShuffleMode = currentShuffleMode,
                errorMessage = null
            )
        }

        playJob = scope.launch(Dispatchers.IO) {
            try {
                ensureActive()
                val activeQueue = if (preserveOrder) baseQueue else orderForPlay(baseQueue, clickedIdx, mode)
                val startIndex = activeQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                val downloadMgr = TrackDownloadManager.getInstance(context)
                val updatedQueue = activeQueue.map { t ->
                    if (downloadMgr.isTrackDownloaded(t.id)) downloadMgr.resolveTrackForPlayback(t) else t
                }.toMutableList()

                val target = updatedQueue.getOrNull(startIndex) ?: track
                val resolved = resolvePlayableTrack(target, downloadMgr, isJamRemoteSync = remoteSync != null)
                ensureActive()
                if (generation != queueGenerationId) return@launch

                if (startIndex in updatedQueue.indices) {
                    updatedQueue[startIndex] = resolved
                }

                if (resolved.mediaUri.isBlank() || resolved.mediaUri.startsWith("saavn_enc:")) {
                    withContext(Dispatchers.Main) {
                        if (generation != queueGenerationId) return@withContext
                        if (remoteSync != null) {
                            jamInFlightTrackKey = null
                            pendingJamSyncAfterLoad = null
                        }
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

                // Play counters are recorded once per start by onMediaItemTransition, not here.
                val mediaItems = updatedQueue.map { it.toMediaItem() }
                withContext(Dispatchers.Main) {
                    if (generation != queueGenerationId) return@withContext
                    currentQueue = updatedQueue
                    val player = controller
                    val effectiveSync = if (remoteSync != null) {
                        val pending = pendingJamSyncAfterLoad
                        if (pending != null && pending.revision >= remoteSync.revision) pending else remoteSync
                    } else null
                    val effectivePlayWhenReady = effectiveSync?.isPlaying ?: playWhenReady
                    val computedStartMs = if (effectiveSync != null) {
                        JamProtocol.extrapolatePositionMs(
                            positionMs = effectiveSync.positionMs,
                            stateTimestampMs = effectiveSync.stateTimestampMs,
                            isPlaying = effectiveSync.isPlaying,
                            clockOffsetMs = effectiveSync.clockOffsetMs,
                            durationMs = resolved.durationMs
                        )
                    } else {
                        startPositionMs
                    }
                    val clampedStartMs = computedStartMs.coerceAtLeast(0L)
                    if (remoteSync != null) {
                        jamInFlightTrackKey = null
                        pendingJamSyncAfterLoad = effectiveSync
                    }
                    if (player != null) {
                        player.shuffleModeEnabled = false
                        player.setMediaItems(mediaItems, startIndex, clampedStartMs)
                        player.prepare()
                        if (effectivePlayWhenReady) player.play() else player.pause()
                    } else {
                        pendingActions.clear()
                        pendingActions.addLast {
                            controller?.let {
                                it.shuffleModeEnabled = false
                                it.setMediaItems(mediaItems, startIndex, clampedStartMs)
                                it.prepare()
                                if (effectivePlayWhenReady) it.play() else it.pause()
                            }
                        }
                    }

                    _positionState.value = PositionState(
                        currentPositionMs = clampedStartMs,
                        bufferedPositionMs = 0L,
                        durationMs = resolved.durationMs.coerceAtLeast(0L)
                    )
                    _playbackState.update {
                        it.copy(
                            currentTrack = resolved,
                            isPlaying = effectivePlayWhenReady,
                            isLoading = player == null || player.playbackState == Player.STATE_BUFFERING,
                            queue = updatedQueue,
                            queueIndex = startIndex,
                            shuffleMode = isSpotifyShuffleEnabled,
                            smartShuffleMode = currentShuffleMode,
                            errorMessage = null
                        )
                    }
                    notifyWidgetIfNeeded(force = true)
                    if (isJamHostSession()) {
                        publishJamHostState(resolved, clampedStartMs, effectivePlayWhenReady)
                    }
                    if (player?.isPlaying == true) {
                        startProgressPolling()
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.e(TAG, "playTrack failed unexpectedly", e)
                withContext(Dispatchers.Main) {
                    if (generation == queueGenerationId) {
                        if (remoteSync != null) {
                            jamInFlightTrackKey = null
                            pendingJamSyncAfterLoad = null
                        }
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

    /** Library plus recent plays: the pool Smart Shuffle draws recommendations from. Off Main. */
    private suspend fun shufflePool(): List<Track> {
        val raw = (runCatchingCancellable { repository.getAllPersistedTracks() }.getOrDefault(emptyList()) +
            cachedRecentlyPlayed + cachedFavorites + WorldOnboardingCatalog.allOnboardingTracks())
            .distinctBy { TrackKey.of(it) }
            .ifEmpty { SampleCatalog.sampleTracks }
        val activeTrack = _playbackState.value.currentTrack
        val activeLang = activeTrack?.let { WorldOnboardingCatalog.inferLanguageFromTrack(it) }
            ?.takeIf { it.isNotBlank() && !it.equals("Global", ignoreCase = true) }
        val langScoped = if (activeLang != null) {
            raw.filter { WorldOnboardingCatalog.matchesLanguage(it, activeLang) }.ifEmpty { raw }
        } else {
            raw
        }
        val lockedGenre = _activeGenreLock.value
        val lockedMood = _activeMoodLock.value
        val effectiveGenre = when {
            lockedGenre != MusicGenre.ALL -> lockedGenre
            lockedMood == null && _autoMatchGenre.value && activeTrack != null -> MusicGenre.inferGenre(activeTrack)
            else -> MusicGenre.ALL
        }
        val filtered = when {
            lockedMood != null -> langScoped.filter { lockedMood.matchesTrack(it) }
            effectiveGenre != MusicGenre.ALL -> langScoped.filter { effectiveGenre.matchesTrack(it) || MusicGenre.inferGenre(it) == effectiveGenre }
            else -> EchoRecommendationEngine.filterByUserPreferences(langScoped, minResults = 6)
        }
        return filtered.ifEmpty { langScoped }
    }

    /** Shuffle call site for a fresh queue: current track first, artist spread, never on Main. */
    private suspend fun orderForPlay(base: List<Track>, currentIdx: Int, mode: ShuffleMode): List<Track> {
        if (base.size < 2 || mode == ShuffleMode.OFF) return base
        val played = SmartRadioQueue.getRecentlyPlayedKeysSnapshot()
        return if (mode == ShuffleMode.SMART_SHUFFLE) {
            SmartShuffle.build(EchoTasteMlModel, base, currentIdx, shufflePool(), cachedFavorites, cachedRecentlyPlayed, played)
        } else {
            BalancedShuffle.shuffleQueue(base, currentIdx, played)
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
        _activeMoodLock.value = null
        setGenreLock(targetGenre)
        val initialPool = (WorldOnboardingCatalog.allOnboardingTracks() + SampleCatalog.sampleTracks + cachedFavorites + cachedRecentlyPlayed)
            .distinctBy { TrackKey.of(it) }
        val seedLang = WorldOnboardingCatalog.inferLanguageFromTrack(seedTrack)
        val langScopedPool = if (seedLang.isNotBlank() && !seedLang.equals("Global", ignoreCase = true)) {
            initialPool.filter { WorldOnboardingCatalog.matchesLanguage(it, seedLang) }.ifEmpty { initialPool }
        } else {
            initialPool
        }
        val initialQueue = EchoRecommendationEngine.buildSameGenreOrderedQueue(
            seedTrack = seedTrack,
            candidates = langScopedPool,
            targetGenre = targetGenre,
            limit = 16
        )
        playTrackInternal(seedTrack, initialQueue, startPositionMs = 0L, playWhenReady = true, preserveOrder = true)

        // Enrich remaining queue with live online same-genre tracks
        val genAtStart = queueGenerationId
        scope.launch(Dispatchers.IO) {
            val live = SmartRadioQueue.generateRadioContinuationAsync(
                seedTrack = seedTrack,
                currentQueue = initialQueue,
                repository = repository,
                lockedGenre = targetGenre,
                autoMatchGenre = true,
                favorites = cachedFavorites
            )
            if (live.isEmpty()) return@launch
            withContext(Dispatchers.Main) {
                if (genAtStart != queueGenerationId) return@withContext
                val existingIds = currentQueue.mapTo(HashSet()) { it.id }
                val unique = live.filter { existingIds.add(it.id) }
                if (unique.isNotEmpty()) {
                    autoplayIds += unique.map { it.id }
                    autoplayRun += unique.size
                    currentQueue = currentQueue + unique
                    originalQueueOrder = originalQueueOrder + unique
                    val p = controller
                    if (p != null) {
                        unique.forEach { p.addMediaItem(it.toMediaItem()) }
                    } else {
                        pendingActions.addLast {
                            unique.forEach { controller?.addMediaItem(it.toMediaItem()) }
                        }
                    }
                    EchoNotificationManager.showSmartRadioStarted(context, seedTrack, unique.size)
                    updateState()
                }
            }
        }
    }

    /**
     * Launches an endless deep Same-Genre Player station for any [MusicGenre] (hydrates across
     * all genre search queries + persisted/onboarding/sample tracks up to 60 songs, honoring user language/artist taste).
     */
    fun playGenreRadio(genre: MusicGenre) {
        _activeMoodLock.value = null
        setGenreLock(genre)
        scope.launch(Dispatchers.IO) {
            val onboardedLangs = EchoRecommendationEngine.getOnboardedLanguages()
            val onboardedArtists = EchoRecommendationEngine.getOnboardedArtists()
            val langQuery = onboardedLangs.firstOrNull { !it.equals("Global", ignoreCase = true) }
                ?.let { lang -> if (genre == MusicGenre.ALL) lang else "$lang ${genre.shortLabel} hits" }
            val queries = buildList {
                if (langQuery != null) add(langQuery)
                addAll(genre.searchQueries.ifEmpty { listOf("top hits") })
            }.distinct().take(4)

            val online = if (genre == MusicGenre.ALL && langQuery == null) {
                runCatchingCancellable { repository.getDailyTop100() }.getOrDefault(emptyList())
            } else {
                coroutineScope {
                    queries.map { q ->
                        async { runCatchingCancellable { repository.search(q) }.getOrDefault(emptyList()) }
                    }.awaitAll().flatten()
                }
            }
            val persisted = runCatchingCancellable { repository.getAllPersistedTracks() }.getOrDefault(emptyList())
            val pool = (online + persisted + cachedRecentlyPlayed + cachedFavorites +
                WorldOnboardingCatalog.allOnboardingTracks() + SampleCatalog.sampleTracks)
                .distinctBy { SmartRadioQueue.normalizedSongKey(it.title, it.artistName) }

            val strictMatching = if (genre == MusicGenre.ALL) {
                EchoRecommendationEngine.filterByUserPreferences(pool, minResults = 12)
            } else {
                pool.filter { genre.matchesTrack(it) || MusicGenre.inferGenre(it) == genre }
            }
            val matching = if (strictMatching.size >= 4 || genre == MusicGenre.ALL) {
                strictMatching
            } else {
                val neighbors = genre.neighborGenres().toSet()
                (strictMatching + pool.filter { MusicGenre.inferGenre(it) in neighbors })
                    .distinctBy { SmartRadioQueue.normalizedSongKey(it.title, it.artistName) }
                    .ifEmpty { pool }
            }
            val preferredSeed = matching.firstOrNull { tr ->
                val langOk = onboardedLangs.isEmpty() || WorldOnboardingCatalog.matchesPreferredLanguages(tr, onboardedLangs)
                val artOk = onboardedArtists.isEmpty() ||
                    EchoRecommendationEngine.primaryArtistOf(tr.artistName).lowercase() in onboardedArtists
                langOk && artOk
            } ?: matching.firstOrNull { tr ->
                onboardedLangs.isEmpty() || WorldOnboardingCatalog.matchesPreferredLanguages(tr, onboardedLangs)
            }
            val seed = preferredSeed ?: matching.firstOrNull() ?: SampleCatalog.sampleTracks.firstOrNull() ?: return@launch
            val orderedQueue = GenreAlbumCreator.buildMaxGenreTracks(
                targetGenre = genre,
                candidatePool = matching,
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
                val finalQueue = orderedQueue.ifEmpty { listOf(seed) }
                playTrackInternal(finalQueue.first(), finalQueue, startPositionMs = 0L, playWhenReady = true, preserveOrder = true)
            }
        }
    }

    fun setMoodLock(mood: MusicMood?) {
        _activeMoodLock.value = mood
        EchoRecommendationEngine.setActiveMood(mood)
    }

    fun playMoodMix(mood: MusicMood, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        setMoodLock(mood)
        setGenreLock(MusicGenre.ALL)
        playTrackInternal(tracks.first(), tracks, startPositionMs = 0L, playWhenReady = true, preserveOrder = true)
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
            val idx = controller?.currentMediaItemIndex ?: _playbackState.value.queueIndex
            if (autoplayIds.isNotEmpty() && idx in currentQueue.indices) {
                val keptManual = currentQueue.drop(idx + 1).filterNot { it.id in autoplayIds }
                autoplayIds.clear()
                autoplayRun = 0
                replaceUpcoming(idx, keptManual)
            }
            _playbackState.value.currentTrack?.let { maybeAppendSmartRadio(it, queueGenerationId) }
        }
    }

    fun setAutoMatchGenre(enabled: Boolean) {
        _autoMatchGenre.value = enabled
        SettingsManager.setAutoMatchGenre(enabled)
        if (enabled) {
            _activeMoodLock.value = null
            setGenreLock(MusicGenre.ALL)
        }
    }

    fun lockGenreToCurrentTrack() {
        val current = _playbackState.value.currentTrack ?: return
        val inferred = MusicGenre.inferGenre(current)
        setGenreLock(inferred)
    }

    fun togglePlayPause() {
        if (isJamGuestSession()) {
            val jamState = jamRepository.roomState.value
            val pos = JamProtocol.extrapolatePositionMs(
                positionMs = jamState.positionMs,
                stateTimestampMs = jamState.stateTimestampMs,
                isPlaying = jamState.isPlaying,
                clockOffsetMs = jamState.clockOffsetMs
            )
            jamRepository.requestTogglePlay(!jamState.isPlaying, pos)
            return
        }
        togglePlayPauseInternal()
    }

    private fun togglePlayPauseInternal() {
        val state = _playbackState.value
        val player = controller
        if (player == null) {
            val targetTrack = state.currentTrack ?: EchoWidgetManager.getPersistedTrack(context)
            if (targetTrack != null) {
                playTrackInternal(targetTrack, currentQueue.ifEmpty { listOf(targetTrack) }, 0L, playWhenReady = true)
            } else {
                pendingActions.addLast { togglePlayPauseInternal() }
            }
            return
        }
        if (state.errorMessage != null || player.mediaItemCount == 0 || player.playbackState == Player.STATE_IDLE) {
            val current = state.currentTrack ?: EchoWidgetManager.getPersistedTrack(context)
            if (current != null) {
                playTrackInternal(current, currentQueue.ifEmpty { listOf(current) }, 0L, playWhenReady = true)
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
        if (isJamGuestSession()) {
            jamRepository.requestSkipNext()
            return
        }
        skipNextInternal()
    }

    /** Suspends up to [timeoutMs] until the underlying MediaController connects. */
    suspend fun awaitConnected(timeoutMs: Long = 3_000L): Boolean {
        val start = android.os.SystemClock.elapsedRealtime()
        while (controller == null && android.os.SystemClock.elapsedRealtime() - start < timeoutMs) {
            delay(50L)
        }
        return controller != null
    }

    private fun skipNextInternal() {
        val player = controller
        if (player == null) {
            val target = _playbackState.value.currentTrack ?: EchoWidgetManager.getPersistedTrack(context)
            if (currentQueue.isEmpty() && target != null) {
                playTrackInternal(target, listOf(target), 0L, playWhenReady = true)
            } else {
                pendingActions.addLast { skipNextInternal() }
            }
            return
        }
        autoplayRun = 0
        // The skip itself is classified by ListeningTracker when the transition arrives.
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
        } else {
            val nextIdx = (_playbackState.value.queueIndex + 1)
            if (nextIdx in currentQueue.indices) {
                playTrackInternal(currentQueue[nextIdx], currentQueue, 0L, playWhenReady = true)
            }
        }
    }

    fun skipPrevious() {
        if (isJamGuestSession()) {
            jamRepository.requestSkipPrevious()
            return
        }
        skipPreviousInternal()
    }

    private fun skipPreviousInternal() {
        val player = controller
        if (player == null) {
            val target = _playbackState.value.currentTrack ?: EchoWidgetManager.getPersistedTrack(context)
            if (currentQueue.isEmpty() && target != null) {
                playTrackInternal(target, listOf(target), 0L, playWhenReady = true)
            } else {
                pendingActions.addLast { skipPreviousInternal() }
            }
            return
        }
        autoplayRun = 0
        if (player.currentPosition > 3000L || !player.hasPreviousMediaItem()) {
            player.seekTo(0L)
            if (isJamHostSession()) {
                publishJamHostState(_playbackState.value.currentTrack, 0L, player.isPlaying)
            }
        } else {
            player.seekToPreviousMediaItem()
        }
    }

    fun seekTo(positionMs: Long) {
        if (isJamGuestSession()) {
            jamRepository.requestSeek(positionMs)
            return
        }
        seekToInternal(positionMs)
    }

    private fun seekToInternal(positionMs: Long) {
        controller?.seekTo(positionMs)
        syncClock()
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
        if (isJamHostSession()) {
            publishJamHostState(activeTrack, positionMs, playing)
        }
        notifyWidgetIfNeeded(force = true)
    }

    /**
     * Shuffle on/off (OFF <-> SHUFFLE). Only the upcoming part of the queue is reordered; the playing
     * track and everything already played stay where they are, so Previous keeps working.
     */
    fun toggleShuffle() {
        if (isJamGuestSession()) return
        val next = if (currentShuffleMode == ShuffleMode.OFF) ShuffleMode.SHUFFLE else ShuffleMode.OFF
        applyShuffleMode(next)
    }

    /**
     * 3-state shuffle cycle: OFF -> SHUFFLE -> SMART_SHUFFLE (recommendations woven in) -> OFF.
     * UI call site for the smart shuffle toggle.
     */
    fun cycleShuffleMode() {
        if (isJamGuestSession()) return
        val next = when (currentShuffleMode) {
            ShuffleMode.OFF -> ShuffleMode.SHUFFLE
            ShuffleMode.SHUFFLE -> ShuffleMode.SMART_SHUFFLE
            ShuffleMode.SMART_SHUFFLE -> ShuffleMode.OFF
        }
        applyShuffleMode(next)
    }

    fun setShuffleMode(mode: ShuffleMode) {
        if (isJamGuestSession() || currentShuffleMode == mode) return
        applyShuffleMode(mode)
    }

    private fun applyShuffleMode(nextMode: ShuffleMode) {
        currentShuffleMode = nextMode
        isSpotifyShuffleEnabled = nextMode != ShuffleMode.OFF
        _playbackState.update { it.copy(shuffleMode = isSpotifyShuffleEnabled, smartShuffleMode = nextMode) }
        notifyWidgetIfNeeded()

        val idx = controller?.currentMediaItemIndex ?: _playbackState.value.queueIndex
        val snapshot = currentQueue
        val active = snapshot.getOrNull(idx) ?: return
        if (snapshot.size < 2) return
        val original = originalQueueOrder
        val revision = queueRevision

        // Ranking and shuffling run on Default; the result is applied only if the queue did not change meanwhile.
        scope.launch(Dispatchers.Default) {
            val played = SmartRadioQueue.getRecentlyPlayedKeysSnapshot()
            val upcoming = SmartShuffle.strip(snapshot.drop(idx + 1))
            val reordered = when (nextMode) {
                ShuffleMode.SHUFFLE -> BalancedShuffle.shuffleQueue(listOf(active) + upcoming, 0, played).drop(1)
                ShuffleMode.SMART_SHUFFLE -> SmartShuffle.build(
                    EchoTasteMlModel, listOf(active) + upcoming, 0, shufflePool(), cachedFavorites, cachedRecentlyPlayed, played
                ).drop(1)
                ShuffleMode.OFF -> originalOrderOf(original, active, upcoming)
            }
            withContext(Dispatchers.Main) {
                if (queueRevision == revision) replaceUpcoming(idx, reordered)
            }
        }
    }

    /** Upcoming tracks back in their pre-shuffle order (those after [active] first, then the wrapped head). */
    private fun originalOrderOf(original: List<Track>, active: Track, upcoming: List<Track>): List<Track> {
        val remainingCounts = HashMap<String, Int>(upcoming.size)
        for (t in upcoming) {
            remainingCounts[t.id] = (remainingCounts[t.id] ?: 0) + 1
        }
        val ai = original.indexOfFirst { it.id == active.id }
        val rotated = original.drop(ai + 1) + original.take(ai.coerceAtLeast(0))
        val ordered = ArrayList<Track>(upcoming.size)
        for (t in rotated) {
            val left = remainingCounts[t.id] ?: 0
            if (left > 0) {
                ordered.add(t)
                remainingCounts[t.id] = left - 1
            }
        }
        for (t in upcoming) {
            val left = remainingCounts[t.id] ?: 0
            if (left > 0) {
                ordered.add(t)
                remainingCounts[t.id] = left - 1
            }
        }
        return ordered
    }

    /** Swaps everything after [idx] in the player and in the logical queue. Main thread. */
    private fun replaceUpcoming(idx: Int, upcoming: List<Track>) {
        val player = controller
        if (player != null && idx in 0 until player.mediaItemCount) {
            if (idx + 1 < player.mediaItemCount) player.removeMediaItems(idx + 1, player.mediaItemCount)
            if (upcoming.isNotEmpty()) player.addMediaItems(upcoming.map { it.toMediaItem() })
        }
        currentQueue = currentQueue.take(idx + 1) + upcoming
        _playbackState.update { it.copy(queueIndex = controller?.currentMediaItemIndex ?: idx) }
        notifyWidgetIfNeeded()
    }

    /**
     * Reorders upcoming queue tracks via Spotify Harmonize (BPM + Camelot harmonic key flow).
     * Returns average harmonic compatibility (0f..1f).
     */
    fun harmonizeUpcomingQueue(): Float {
        if (isJamGuestSession() && !jamRepository.roomState.value.canControlPlayback) return 1f
        if (currentQueue.size < 3) return 1f
        val currentIdx = (controller?.currentMediaItemIndex ?: _playbackState.value.queueIndex)
            .coerceIn(0, currentQueue.lastIndex)
        val upcoming = currentQueue.subList(currentIdx + 1, currentQueue.size)
        if (upcoming.size < 2) return 1f

        val (harmonized, avgScore) = EchoRecommendationEngine.harmonizeTracks(upcoming)
        replaceUpcoming(currentIdx, harmonized)
        return avgScore
    }

    fun toggleRepeat() {
        if (isJamGuestSession()) return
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
            recordExplicit(track, if (newStatus) ExplicitSignal.LIKE else ExplicitSignal.UNLIKE)
            withContext(Dispatchers.Main) {
                // Side effects live outside update { }: its lambda may re-run on a CAS retry.
                fun List<Track>.flagged() = map { if (it.id == track.id) it.copy(isFavorite = newStatus) else it }
                quietQueue = true
                try { currentQueue = currentQueue.flagged() } finally { quietQueue = false }
                originalQueueOrder = originalQueueOrder.flagged()
                _playbackState.update { state ->
                    state.copy(
                        currentTrack = state.currentTrack?.let { if (it.id == track.id) it.copy(isFavorite = newStatus) else it },
                        queue = state.queue.flagged()
                    )
                }
            }
        }
    }

    /**
     * Splices [track] directly after the currently playing track (Spotify/LastWave Play Next).
     */
    fun playNext(track: Track) {
        if (isJamGuestSession()) {
            val allowPriority = jamRepository.roomState.value.canControlPlayback
            jamRepository.requestAddToQueue(track, playNext = allowPriority)
            return
        }
        playNextInternal(track)
    }

    private fun playNextInternal(track: Track) {
        if (currentQueue.isEmpty()) {
            playTrackInternal(track, listOf(track), 0L, playWhenReady = true)
            return
        }
        val currentIdx = (controller?.currentMediaItemIndex ?: _playbackState.value.queueIndex)
            .coerceIn(0, currentQueue.lastIndex)
        val insertPos = currentIdx + 1
        scope.launch { recordExplicit(track, ExplicitSignal.ADD_TO_QUEUE) }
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
        if (isJamHostSession()) {
            publishJamHostState(_playbackState.value.currentTrack, controller?.currentPosition ?: 0L, controller?.isPlaying == true)
        }
    }

    private suspend fun recordExplicit(track: Track, signal: ExplicitSignal) =
        signalStore.recordExplicit(TrackKey.of(track), TrackKey.artist(track.artistName), signal)

    fun addToQueue(track: Track) {
        if (isJamGuestSession()) {
            jamRepository.requestAddToQueue(track, playNext = false)
            return
        }
        addToQueueInternal(track)
    }

    private fun addToQueueInternal(track: Track) {
        if (currentQueue.isEmpty()) {
            playTrackInternal(track, listOf(track), 0L, playWhenReady = true)
            return
        }
        scope.launch { recordExplicit(track, ExplicitSignal.ADD_TO_QUEUE) }
        currentQueue = currentQueue + track
        originalQueueOrder = originalQueueOrder + track
        controller?.addMediaItem(track.toMediaItem())
        _playbackState.update { it.copy(queue = currentQueue) }
        if (isJamHostSession()) {
            publishJamHostState(_playbackState.value.currentTrack, controller?.currentPosition ?: 0L, controller?.isPlaying == true)
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (isJamGuestSession()) {
            jamRepository.requestMoveQueueItem(fromIndex, toIndex)
            return
        }
        moveQueueItemInternal(fromIndex, toIndex)
    }

    private fun moveQueueItemInternal(fromIndex: Int, toIndex: Int) {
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
        if (isJamHostSession()) {
            publishJamHostState(_playbackState.value.currentTrack, controller?.currentPosition ?: 0L, controller?.isPlaying == true)
        }
    }

    fun removeFromQueue(index: Int) {
        if (isJamGuestSession()) {
            jamRepository.requestRemoveFromQueue(index)
            return
        }
        removeFromQueueInternal(index)
    }

    private fun removeFromQueueInternal(index: Int) {
        if (index !in currentQueue.indices) return
        val updated = currentQueue.toMutableList()
        val removed = updated.removeAt(index)
        currentQueue = updated
        val origRemoveIdx = originalQueueOrder.indexOfLast { it.id == removed.id }
        if (origRemoveIdx >= 0) {
            originalQueueOrder = originalQueueOrder.toMutableList().apply { removeAt(origRemoveIdx) }
        }
        val ctrlCount = controller?.mediaItemCount ?: 0
        if (index < ctrlCount) {
            controller?.removeMediaItem(index)
        }
        if (currentQueue.isEmpty()) {
            controller?.stop()
            controller?.clearMediaItems()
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
        if (isJamHostSession()) {
            publishJamHostState(_playbackState.value.currentTrack, controller?.currentPosition ?: 0L, controller?.isPlaying == true)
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
        if (isJamHostSession()) {
            publishJamHostState(_playbackState.value.currentTrack, player?.currentPosition ?: 0L, player?.isPlaying == true)
        }
    }

    /**
     * Re-orders upcoming tracks with Spotify's Unplayed-First + Artist-Balanced shuffle
     * while keeping the active track playing seamlessly.
     */
    fun shuffleUpcomingQueue() {
        if (isJamGuestSession()) return
        val idx = (controller?.currentMediaItemIndex ?: _playbackState.value.queueIndex)
            .coerceIn(0, (currentQueue.size - 1).coerceAtLeast(0))
        if (currentQueue.size <= idx + 2) return
        val played = SmartRadioQueue.getRecentlyPlayedKeysSnapshot()
        val shuffled = BalancedShuffle.shuffle(
            currentQueue.drop(idx + 1),
            artistOf = { TrackKey.artist(it.artistName) },
            demoted = { TrackKey.of(it) in played }
        )
        replaceUpcoming(idx, shuffled)
        if (isJamHostSession()) {
            publishJamHostState(_playbackState.value.currentTrack, controller?.currentPosition ?: 0L, controller?.isPlaying == true)
        }
    }

    fun playQueueIndex(index: Int) {
        if (isJamGuestSession()) {
            val target = jamRepository.roomState.value.queue.getOrNull(index)?.track ?: return
            jamRepository.requestPlayTrack(target, 0L)
            return
        }
        if (index !in currentQueue.indices) return
        autoplayRun = 0
        controller?.let {
            it.seekTo(index, 0L)
            it.prepare()
            it.play()
        }
        if (isJamHostSession()) {
            publishJamHostState(currentQueue[index], 0L, true)
        }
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
                EchoNotificationManager.showSleepTimerEnded(context)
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
        tracker.end(EndReason.USER_PAUSED_EXIT)
        preResolver.cancel()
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
        tracker.end(EndReason.USER_PAUSED_EXIT)
        preResolver.cancel()
        castPlayback.release()
        playJob?.cancel()
        playJob = null
        continuationJob?.cancel()
        continuationJob = null
        pendingActions.clear()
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

    @OptIn(UnstableApi::class)
    private fun Track.toMediaItem(): MediaItem {
        val artUri = if (coverArtUrl.isNotBlank()) Uri.parse(coverArtUrl) else null
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artistName)
            .setAlbumTitle(albumName)
            .setArtworkUri(artUri)
            .setDurationMs(durationMs.takeIf { it > 0L })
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
                    setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(Uri.parse(safeUri)).build())
                    // One cache entry per song, whatever token the URL carries (see CacheKeys).
                    CacheKeys.forTrack(id, safeUri)?.let { setCustomCacheKey(it) }
                } else {
                    setUri(Uri.EMPTY)
                }
            }
            .setMediaMetadata(metadata)
            .build()
    }

    private fun isJamHostSession(): Boolean {
        val s = jamRepository.roomState.value
        return s.status == JamConnectionStatus.CONNECTED && s.isHost
    }

    private fun isJamGuestSession(): Boolean {
        val s = jamRepository.roomState.value
        return s.status == JamConnectionStatus.CONNECTED && !s.isHost
    }

    private fun publishJamHostState(track: Track?, positionMs: Long, isPlaying: Boolean) {
        val idx = (controller?.currentMediaItemIndex ?: _playbackState.value.queueIndex)
            .coerceIn(0, (currentQueue.size - 1).coerceAtLeast(0))
        jamRepository.publishHostPlaybackState(
            track = track ?: _playbackState.value.currentTrack,
            queue = currentQueue,
            queueIndex = idx,
            positionMs = positionMs.coerceAtLeast(0L),
            isPlaying = isPlaying
        )
    }

    private fun observeJam() {
        scope.launch {
            jamRepository.hostCommands.collect { cmd ->
                if (!isJamHostSession()) return@collect
                handleJamHostCommand(cmd)
            }
        }
        scope.launch {
            jamRepository.remoteSyncEvents.collect { event ->
                if (!isJamGuestSession()) return@collect
                applyRemoteJamSync(event)
            }
        }
        scope.launch {
            jamRepository.roomState.collectLatest { state ->
                if (state.status != JamConnectionStatus.CONNECTED) {
                    lastRemoteJamRevision = 0L
                    lastParticipationMode = null
                    jamInFlightTrackKey = null
                    pendingJamSyncAfterLoad = null
                    return@collectLatest
                }
                if (!state.isHost && lastParticipationMode != state.participationMode) {
                    lastParticipationMode = state.participationMode
                    if (state.participationMode == JamParticipationMode.REMOTE_CONTROL) {
                        controller?.pause()
                    } else if (state.currentTrack != null) {
                        applyRemoteJamSync(
                            RemoteJamSyncEvent(
                                revision = state.revision,
                                track = state.currentTrack,
                                queue = state.queue,
                                queueIndex = state.queueIndex,
                                positionMs = state.positionMs,
                                stateTimestampMs = state.stateTimestampMs,
                                clockOffsetMs = state.clockOffsetMs,
                                isPlaying = state.isPlaying
                            ),
                            forceReapply = true
                        )
                    }
                }
            }
        }
    }

    private fun handleJamHostCommand(cmd: JamHostServer.HostCommand) {
        when (cmd) {
            is JamHostServer.HostCommand.RequestPlayTrack -> {
                val existingIdx = currentQueue.indexOfFirst { it.id == cmd.track.id }
                if (existingIdx >= 0) {
                    playTrackInternal(cmd.track, currentQueue, cmd.positionMs, playWhenReady = true, preserveOrder = true)
                } else {
                    val curIdx = (_playbackState.value.queueIndex + 1).coerceAtLeast(0)
                    val upcoming = if (curIdx < currentQueue.size) currentQueue.drop(curIdx) else emptyList()
                    playTrackInternal(cmd.track, listOf(cmd.track) + upcoming, cmd.positionMs, playWhenReady = true, preserveOrder = true)
                }
            }
            is JamHostServer.HostCommand.RequestTogglePlay -> {
                val player = controller
                if (player == null || player.mediaItemCount == 0 || player.playbackState == Player.STATE_IDLE) {
                    val target = _playbackState.value.currentTrack ?: jamRepository.roomState.value.currentTrack
                    if (target != null) {
                        playTrackInternal(target, currentQueue.ifEmpty { listOf(target) }, cmd.positionMs, playWhenReady = cmd.isPlaying, preserveOrder = true)
                    }
                } else {
                    if (cmd.isPlaying) player.play() else player.pause()
                    if (abs((player.currentPosition.coerceAtLeast(0L)) - cmd.positionMs) > JamProtocol.DRIFT_THRESHOLD_MS) {
                        player.seekTo(cmd.positionMs.coerceAtLeast(0L))
                    }
                    publishJamHostState(_playbackState.value.currentTrack, player.currentPosition.coerceAtLeast(0L), cmd.isPlaying)
                }
            }
            is JamHostServer.HostCommand.RequestSeek -> seekToInternal(cmd.positionMs)
            is JamHostServer.HostCommand.RequestSkipNext -> skipNextInternal()
            is JamHostServer.HostCommand.RequestSkipPrevious -> skipPreviousInternal()
            is JamHostServer.HostCommand.RequestQueueAdd -> {
                jamRepository.rememberQueueAttribution(cmd.item)
                if (cmd.playNext) playNextInternal(cmd.item.track) else addToQueueInternal(cmd.item.track)
            }
            is JamHostServer.HostCommand.RequestQueueRemove -> removeFromQueueInternal(cmd.index)
            is JamHostServer.HostCommand.RequestQueueMove -> moveQueueItemInternal(cmd.fromIndex, cmd.toIndex)
        }
    }

    private fun applyRemoteJamSync(event: RemoteJamSyncEvent, forceReapply: Boolean = false) {
        if (!forceReapply && event.revision > 0L && event.revision <= lastRemoteJamRevision) return
        if (event.revision > 0L) lastRemoteJamRevision = event.revision

        val jamState = jamRepository.roomState.value
        if (jamState.participationMode == JamParticipationMode.REMOTE_CONTROL) {
            if (controller?.isPlaying == true) controller?.pause()
            return
        }

        val remoteTrack = event.track ?: return
        val remoteKey = SmartRadioQueue.normalizedSongKey(remoteTrack.title, remoteTrack.artistName)

        // If this exact track is currently resolving its stream on IO, do NOT cancel playJob on
        // incoming heartbeats; store the latest event so playTrackInternal applies the freshest timestamp.
        if (playJob?.isActive == true && jamInFlightTrackKey == remoteKey) {
            pendingJamSyncAfterLoad = event
            return
        }

        val targetPosMs = JamProtocol.extrapolatePositionMs(
            positionMs = event.positionMs,
            stateTimestampMs = event.stateTimestampMs,
            isPlaying = event.isPlaying,
            clockOffsetMs = event.clockOffsetMs,
            durationMs = remoteTrack.durationMs
        )

        val currentTrack = _playbackState.value.currentTrack
        val sameTrack = currentTrack != null && (
            currentTrack.id == remoteTrack.id ||
                SmartRadioQueue.normalizedSongKey(currentTrack.title, currentTrack.artistName) == remoteKey
            )
        val hasAuthoritativeRemoteUri = (remoteTrack.mediaUri.startsWith("http://", true) ||
            remoteTrack.mediaUri.startsWith("https://", true)) &&
            !FullTrackStreamResolver.isPreviewOrExpiredUrl(remoteTrack.mediaUri)
        val localNeedsAuthoritativeStream = currentTrack != null && (
            currentTrack.mediaUri.isBlank() ||
                FullTrackStreamResolver.isPreviewOrExpiredUrl(currentTrack.mediaUri) ||
                _playbackState.value.errorMessage != null
            ) && hasAuthoritativeRemoteUri
        val player = controller
        val remoteQueueTracks = event.queue.map { it.track }.ifEmpty { listOf(remoteTrack) }

        if (!sameTrack || localNeedsAuthoritativeStream || player == null || player.mediaItemCount == 0 || player.playbackState == Player.STATE_IDLE) {
            jamInFlightTrackKey = remoteKey
            pendingJamSyncAfterLoad = event
            playTrackInternal(
                track = remoteTrack,
                queue = remoteQueueTracks,
                startPositionMs = targetPosMs,
                playWhenReady = event.isPlaying,
                remoteSync = event,
                preserveOrder = true
            )
            return
        }

        // Keep upcoming queue synced if changed
        val currentIds = currentQueue.map { it.id }
        val remoteIds = remoteQueueTracks.map { it.id }
        if (currentIds != remoteIds) {
            quietQueue = true
            try {
                currentQueue = remoteQueueTracks
                originalQueueOrder = remoteQueueTracks
            } finally {
                quietQueue = false
            }
            queueRevision++
            val activeIdx = player.currentMediaItemIndex
            val activeId = player.currentMediaItem?.mediaId
            val remoteActiveIdx = remoteQueueTracks.indexOfFirst { it.id == activeId }
            if (activeIdx in 0 until player.mediaItemCount && remoteActiveIdx >= 0) {
                if (player.mediaItemCount > activeIdx + 1) {
                    player.removeMediaItems(activeIdx + 1, player.mediaItemCount)
                }
                if (activeIdx > 0) {
                    player.removeMediaItems(0, activeIdx)
                }
                val headItems = remoteQueueTracks.take(remoteActiveIdx).map { it.toMediaItem() }
                val tailItems = remoteQueueTracks.drop(remoteActiveIdx + 1).map { it.toMediaItem() }
                if (headItems.isNotEmpty()) player.addMediaItems(0, headItems)
                if (tailItems.isNotEmpty()) player.addMediaItems(tailItems)
            }
            _playbackState.update { it.copy(queue = remoteQueueTracks, queueRevision = queueRevision) }
        }

        if (event.isPlaying != player.playWhenReady) {
            if (event.isPlaying) player.play() else player.pause()
        }

        // Do not seek while ExoPlayer is buffering; defer precision alignment until STATE_READY.
        if (player.playbackState == Player.STATE_BUFFERING) {
            pendingJamSyncAfterLoad = event
            return
        }

        val localPos = player.currentPosition.coerceAtLeast(0L)
        val signedDriftMs = localPos - targetPosMs
        val absDriftMs = abs(signedDriftMs)
        when {
            absDriftMs > JAM_HARD_SEEK_THRESHOLD_MS -> {
                player.setPlaybackSpeed(1.0f)
                player.seekTo(targetPosMs)
                syncClock()
            }
            event.isPlaying && absDriftMs in JAM_SPEED_CATCHUP_MIN_MS..JAM_HARD_SEEK_THRESHOLD_MS -> {
                val catchupSpeed = if (signedDriftMs < 0L) 1.04f else 0.96f
                if (abs(player.playbackParameters.speed - catchupSpeed) > 0.01f) {
                    player.setPlaybackSpeed(catchupSpeed)
                }
            }
            abs(player.playbackParameters.speed - 1.0f) > 0.01f -> {
                player.setPlaybackSpeed(1.0f)
            }
        }
    }

    companion object {
        private const val TAG = "EchoMusicController"
        private const val MAX_ERROR_SKIPS = 3
        private const val JAM_SPEED_CATCHUP_MIN_MS = 180L
        private const val JAM_HARD_SEEK_THRESHOLD_MS = 650L

        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var INSTANCE: MusicController? = null

        fun getInstance(context: Context): MusicController {
            return INSTANCE ?: synchronized(MusicController::class.java) {
                INSTANCE ?: MusicController(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}

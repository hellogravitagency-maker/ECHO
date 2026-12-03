package com.spotify.clone.core.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.spotify.clone.MainActivity
import com.spotify.clone.R
import com.spotify.clone.SpotifyCloneApp
import com.spotify.clone.core.player.automix.AutoMixPreferences
import com.spotify.clone.core.player.dsp.AdvancedEqualizer
import com.spotify.clone.core.player.dsp.AutoEqManager
import com.spotify.clone.core.player.dsp.ClarityProcessor
import com.spotify.clone.core.player.dsp.DspPreferences
import com.spotify.clone.core.player.dsp.LoudnessNormalizer
import com.spotify.clone.core.player.dsp.ParametricEqualizer
import com.spotify.clone.core.player.dsp.SignalPathInspector
import com.spotify.clone.core.settings.SettingsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class PlaybackService : MediaSessionService() {

    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private var equalizer: Equalizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var fadeJob: Job? = null

    @OptIn(UnstableApi::class)
    private lateinit var parametricEqualizer: ParametricEqualizer
    @OptIn(UnstableApi::class)
    private lateinit var clarityProcessor: ClarityProcessor
    @OptIn(UnstableApi::class)
    private lateinit var loudnessNormalizer: LoudnessNormalizer
    private lateinit var advancedEqualizer: AdvancedEqualizer
    @OptIn(UnstableApi::class)
    private lateinit var autoEqManager: AutoEqManager

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        SettingsManager.init(this)
        AutoMixPreferences.init(this)
        DspPreferences.init(this)
        parametricEqualizer = ParametricEqualizer()
        clarityProcessor = ClarityProcessor()
        loudnessNormalizer = LoudnessNormalizer()
        advancedEqualizer = AdvancedEqualizer(this)
        autoEqManager = AutoEqManager(this, parametricEqualizer).apply { startListening() }
        SignalPathInspector.refreshStages()
        initializePlayer()
        observeDspSettings()
    }

    @OptIn(UnstableApi::class)
    private fun observeDspSettings() {
        serviceScope.launch {
            SettingsManager.crossfadeSeconds.collectLatest { restartFade() }
        }
        serviceScope.launch {
            AutoMixPreferences.enabled.collectLatest { restartFade() }
        }
        serviceScope.launch {
            AutoMixPreferences.maxTransitionSeconds.collectLatest { restartFade() }
        }
        serviceScope.launch {
            SettingsManager.eqUpdateSignal.collectLatest { applyDspSettings() }
        }
        serviceScope.launch {
            SettingsManager.audioNormalization.collectLatest { applyDspSettings() }
        }
        serviceScope.launch {
            DspPreferences.dspUpdateSignal.collectLatest { sig ->
                if (sig > 0L) {
                    if (::parametricEqualizer.isInitialized) parametricEqualizer.reloadFromPreferences()
                    if (::clarityProcessor.isInitialized) clarityProcessor.reloadFromPreferences()
                    if (::loudnessNormalizer.isInitialized) loudnessNormalizer.reloadFromPreferences()
                    if (::advancedEqualizer.isInitialized) advancedEqualizer.reloadFromPreferences()
                    if (::autoEqManager.isInitialized) autoEqManager.reloadFromPreferences()
                    applyDspSettings()
                }
            }
        }
    }

    /**
     * Crossfade lives here, next to the player, so the ramp never crosses the controller IPC. While
     * playing with crossfade on, volume follows [CrossfadeCurve.gain]; otherwise it stays 1 and
     * ExoPlayer's gapless transition is untouched.
     */
    private fun restartFade() {
        fadeJob?.cancel()
        fadeJob = null
        val p = player ?: return
        val manualFadeSec = SettingsManager.crossfadeSeconds.value
        val autoMixSec = if (AutoMixPreferences.enabled.value) AutoMixPreferences.maxTransitionSeconds.value else 0
        val fadeMs = maxOf(manualFadeSec, autoMixSec) * 1000L
        if (fadeMs <= 0L || !p.isPlaying) {
            if (p.volume != 1f) p.volume = 1f
            return
        }
        fadeJob = serviceScope.launch {
            while (isActive) {
                p.volume = CrossfadeCurve.gain(p.currentPosition, p.duration, fadeMs)
                delay(FADE_TICK_MS)
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun attachAudioEffects(audioSessionId: Int) {
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId <= 0) return
        releaseAudioEffects()
        try {
            equalizer = Equalizer(0, audioSessionId)
        } catch (e: Exception) {
            Log.w(TAG, "Hardware Equalizer unavailable on session $audioSessionId: ${e.message}")
        }
        advancedEqualizer.attachSharedEqualizer(equalizer)
        try {
            loudnessEnhancer = LoudnessEnhancer(audioSessionId)
        } catch (e: Exception) {
            Log.w(TAG, "LoudnessEnhancer unavailable on session $audioSessionId: ${e.message}")
        }
        runCatching {
            MusicController.getInstance(this).hapticsController.attachAudioSession(audioSessionId)
        }
        applyDspSettings()
    }

    @OptIn(UnstableApi::class)
    private fun applyDspSettings() {
        val prefs = getSharedPreferences("spotify_eq_prefs", Context.MODE_PRIVATE)
        val userEqEnabled = prefs.getBoolean("eq_enabled", true)
        val normEnabled = SettingsManager.audioNormalization.value
        val useAutoBands = SettingsManager.autoGenreEq.value && prefs.contains("auto_eq_preset")
        val bandPrefix = if (useAutoBands) "auto_band_" else "band_"
        val userBands = FloatArray(5) { i ->
            prefs.getFloat("$bandPrefix$i", prefs.getFloat("band_$i", 0f))
        }
        // Bypass hardware/HAL Equalizer when flat ("Normal" = all 0 dB) so Android's
        // AudioEffect mixer does not apply a -3..-6 dB preamp headroom cut unnecessarily.
        val enableEq = shouldEnableEqualizer(userEqEnabled, userBands)

        // When 15-band Graphic EQ is active, it owns the single hardware Equalizer instance.
        if (::advancedEqualizer.isInitialized && advancedEqualizer.isActive()) {
            advancedEqualizer.attachSharedEqualizer(equalizer)
        } else {
            try {
                equalizer?.let { eq ->
                    eq.enabled = enableEq
                    if (enableEq) {
                        val range = eq.bandLevelRange
                        val minMb = range[0].toInt()
                        val maxMb = range[1].toInt()
                        val numBands = eq.numberOfBands.toInt()

                        for (b in 0 until numBands) {
                            val centerHz = eq.getCenterFreq(b.toShort()) / 1000f
                            val userBandIdx = when {
                                centerHz < 120f -> 0
                                centerHz < 450f -> 1
                                centerHz < 1800f -> 2
                                centerHz < 6500f -> 3
                                else -> 4
                            }
                            val levelMb = scaleEqMillibels(userBands[userBandIdx], minMb, maxMb)
                            eq.setBandLevel(b.toShort(), levelMb)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed applying EQ settings: ${e.message}")
            }
        }

        // Route loudness normalization cleanly through the 32-bit float LoudnessNormalizer DSP
        // stage and keep Android HAL LoudnessEnhancer disabled so HAL lookahead compression does
        // not crush transients or double-process the signal.
        if (::loudnessNormalizer.isInitialized) {
            loudnessNormalizer.setNormalizationEnabled(normEnabled)
        }
        try {
            loudnessEnhancer?.let { le ->
                le.enabled = false
                le.setTargetGain(0)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed resetting LoudnessEnhancer: ${e.message}")
        }
    }

    private fun releaseAudioEffects() {
        if (::advancedEqualizer.isInitialized) {
            advancedEqualizer.attachSharedEqualizer(null)
        }
        try { equalizer?.release() } catch (_: Exception) {}
        equalizer = null
        try { loudnessEnhancer?.release() } catch (_: Exception) {}
        loudnessEnhancer = null
    }

    @OptIn(UnstableApi::class)
    private fun initializePlayer() {
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36")
            .setDefaultRequestProperties(mapOf("Referer" to "https://www.jiosaavn.com/"))
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(20000)
            .setAllowCrossProtocolRedirects(true)

        val cachedDataSourceFactory = AudioCacheManager.createCacheDataSourceFactory(this, httpDataSourceFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(cachedDataSourceFactory)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000, // minBufferMs: 15s audio cushion
                45_000, // maxBufferMs: 45s max RAM/disk streaming buffer
                750,    // bufferForPlaybackMs: fast start (<1s)
                1_500   // bufferForPlaybackAfterRebufferMs
            )
            .setBackBuffer(15_000, true)
            .build()

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(true)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(
                        arrayOf(
                            parametricEqualizer,
                            clarityProcessor,
                            loudnessNormalizer
                        )
                    )
                    .build()
            }
        }

        player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build().apply {
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        Log.e(TAG, "ExoPlayer error: ${error.errorCodeName} - ${error.message}", error)
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        restartFade()
                    }

                    override fun onAudioSessionIdChanged(audioSessionId: Int) {
                        attachAudioEffects(audioSessionId)
                    }

                    override fun onTracksChanged(tracks: Tracks) {
                        val audioFormat = tracks.groups
                            .firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                            ?.let { group ->
                                (0 until group.length)
                                    .firstOrNull { group.isTrackSelected(it) }
                                    ?.let { group.getTrackFormat(it) }
                            }
                        if (audioFormat != null) {
                            val codec = audioFormat.sampleMimeType
                                ?.substringAfter('/')
                                ?.uppercase()
                                ?: audioFormat.codecs
                                ?: "PCM"
                            val sampleRate = audioFormat.sampleRate.takeIf { it > 0 } ?: 44_100
                            val bitDepth = when (audioFormat.pcmEncoding) {
                                C.ENCODING_PCM_24BIT -> 24
                                C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 32
                                else -> 16
                            }
                            val uriStr = player?.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                            val urlInferredKbps = when {
                                uriStr.contains("_320.", ignoreCase = true) -> 320
                                uriStr.contains("_160.", ignoreCase = true) -> 160
                                uriStr.contains("_96.", ignoreCase = true) -> 96
                                else -> 320
                            }
                            val bitrateKbps = audioFormat.bitrate
                                .takeIf { it > 0 }
                                ?.div(1000)
                                ?: urlInferredKbps
                            SignalPathInspector.updateSource(
                                codec = codec,
                                sampleRateHz = sampleRate,
                                bitDepth = bitDepth,
                                bitrateKbps = bitrateKbps
                            )
                        }
                    }
                })
                attachAudioEffects(audioSessionId)
            }

        val sessionActivityIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            sessionActivityIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val callback = object : MediaSession.Callback {
            private fun sanitizeExternalMediaItems(
                controller: MediaSession.ControllerInfo,
                items: MutableList<MediaItem>
            ): MutableList<MediaItem> {
                if (controller.packageName == packageName) return items
                return items.filterTo(mutableListOf()) { item ->
                    val uri = item.localConfiguration?.uri ?: item.requestMetadata.mediaUri
                    val scheme = uri?.scheme?.lowercase()
                    scheme == "https" || scheme == "http"
                }
            }

            override fun onSetMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>,
                startIndex: Int,
                startPositionMs: Long
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                val safeItems = sanitizeExternalMediaItems(controller, mediaItems)
                val safeStart = startIndex.coerceIn(0, (safeItems.size - 1).coerceAtLeast(0))
                return Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(safeItems, safeStart, startPositionMs)
                )
            }

            override fun onAddMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>
            ): ListenableFuture<MutableList<MediaItem>> {
                return Futures.immediateFuture(sanitizeExternalMediaItems(controller, mediaItems))
            }
        }

        mediaSession = MediaSession.Builder(this, player!!)
            .setSessionActivity(pendingIntent)
            .setCallback(callback)
            .build()

        try {
            val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
                .setChannelId(SpotifyCloneApp.PLAYBACK_CHANNEL_ID)
                .setChannelName(R.string.app_name)
                .build().apply {
                    setSmallIcon(R.drawable.ic_notif_music)
                }
            setMediaNotificationProvider(notificationProvider)
        } catch (e: Exception) {
            Log.w(TAG, "Notification provider fallback: ${e.message}")
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = mediaSession?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0 || p.playbackState == Player.STATE_ENDED || p.playbackState == Player.STATE_IDLE) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    @OptIn(UnstableApi::class)
    override fun onDestroy() {
        fadeJob?.cancel()
        serviceScope.cancel()
        if (::autoEqManager.isInitialized) {
            autoEqManager.stopListening()
        }
        if (::advancedEqualizer.isInitialized) {
            advancedEqualizer.release()
        }
        releaseAudioEffects()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        player = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "EchoPlaybackService"
        const val NORMALIZATION_TARGET_GAIN_MB = 600
        private const val FADE_TICK_MS = 50L

        /**
         * Returns true only when EQ is enabled AND at least one band deviates from 0 dB,
         * avoiding unnecessary Android AudioEffect headroom attenuation on flat presets.
         */
        fun shouldEnableEqualizer(userEqEnabled: Boolean, bands: FloatArray): Boolean {
            return userEqEnabled && bands.any { kotlin.math.abs(it) >= 0.05f }
        }

        /**
         * Maps a user dB setting in [-12, +12] into hardware millibels respecting
         * asymmetric min/max device ranges.
         */
        fun scaleEqMillibels(userDb: Float, minMb: Int, maxMb: Int): Short {
            val clampedDb = userDb.coerceIn(-12f, 12f)
            val scaled = if (clampedDb >= 0f) {
                (clampedDb / 12f) * maxMb
            } else {
                (clampedDb / 12f) * (-minMb)
            }
            return scaled.toInt().coerceIn(minMb, maxMb).toShort()
        }
    }
}

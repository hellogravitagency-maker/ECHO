package com.spotify.clone.core.data.recognition

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.spotify.clone.core.data.FullTrackStreamResolver
import com.spotify.clone.core.data.runCatchingCancellable
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.sqrt
import com.spotify.clone.core.notifications.EchoNotificationManager

sealed class RecognitionState {
    data object Idle : RecognitionState()

    data class Listening(
        val amplitude: Float = 0f,
        val elapsedSeconds: Int = 0,
        val spectrum: List<Float> = listOf(0.05f, 0.05f, 0.05f, 0.05f),
        val audioSource: RecognitionAudioSource = RecognitionAudioSource.MICROPHONE,
        val attemptCount: Int = 0,
        val stageHint: String? = null
    ) : RecognitionState()

    data class Matching(
        val attemptCount: Int = 1,
        val audioSource: RecognitionAudioSource = RecognitionAudioSource.MICROPHONE
    ) : RecognitionState()

    data class Matched(
        val track: Track,
        val confidence: Float,
        val source: String,
        val shazamUrl: String? = null,
        val album: String? = null,
        val isPlayableStreamReady: Boolean = true
    ) : RecognitionState()

    data object NoMatch : RecognitionState()

    data class Error(
        val message: String,
        val isPermissionError: Boolean = false,
        val savedOffline: Boolean = false
    ) : RecognitionState()
}

/**
 * Shazam-architecture Listen & Find engine for Echo.
 *
 * Implements the architecture extracted from `Shazam.apk`:
 * 1. **Music-Grade Dual-Source Capture (`ad0` + `i72.c`):** Prefers `UNPROCESSED` / `VOICE_RECOGNITION`
 *    at 48 kHz / 44.1 kHz (avoiding OEM voice noise suppression and AGC distortion), PCM-Float with
 *    PCM-16 fallback, plus Android 10+ `AudioPlaybackCaptureConfiguration` (`MediaProjection`) for
 *    direct internal audio capture, and transient audio-focus management during mic listening.
 * 2. **Streaming Resample + DC Block + Incremental `SigX` Session (`g4a` + `e4a`):** Conditioned chunks
 *    stream continuously into a polyphase resampler, sub-100 Hz high-pass filter, and incremental
 *    [AudioSignature.IncrementalSession] alongside 4-band live FFT UI visualization.
 * 3. **Fast Progressive & Multi-Window Matching (`cm9` / `tta`):** Begins probing at 2.2 s, tracks
 *    server `retryInMilliseconds`, trims leading dead air / amplifies ultra-quiet speakers, and probes
 *    trailing clean windows on noisy/delayed starts up to 18 s.
 * 4. **Instant Match Reveal + History & Offline Queue:** Displays matches immediately (<50 ms) while
 *    resolving Echo playback streams asynchronously, saves history to [RecognitionHistoryStore], and
 *    persists offline failures in [PendingTagStore].
 */
class MusicRecognitionService(context: Context) {

    private val appContext = context.applicationContext
    private val client = ShazamRecognitionClient()
    private val pendingStore = PendingTagStore(appContext)
    private val historyStore = RecognitionHistoryStore(appContext)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val sessionMutex = Mutex()
    private val sessionGeneration = AtomicLong(0L)
    private var activeJob: Job? = null
    private var streamResolveJob: Job? = null
    private var activeProjection: MediaProjection? = null
    private val recorderLock = Any()
    private val activeRecorderRef = AtomicReference<AudioRecord?>(null)

    private val _state = MutableStateFlow<RecognitionState>(RecognitionState.Idle)
    val state: StateFlow<RecognitionState> = _state.asStateFlow()

    private val _pendingCount = MutableStateFlow(pendingStore.count())
    val pendingCount: StateFlow<Int> = _pendingCount.asStateFlow()

    private val _history = MutableStateFlow(historyStore.getAll())
    val history: StateFlow<List<RecognizedHistoryItem>> = _history.asStateFlow()

    fun hasMicrophonePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isHeadphoneConnected(): Boolean = AudioSourceDetector.isHeadphoneOutputConnected(appContext)

    fun isExternalMusicPlaying(): Boolean = AudioSourceDetector.isExternalMusicPlaying(appContext)

    fun clearHistory() {
        _history.value = historyStore.clear()
    }

    fun startListening(durationMs: Long = MAX_LISTEN_MS) {
        if (!hasMicrophonePermission()) {
            _state.value = RecognitionState.Error(
                message = "Microphone permission is required to identify music.",
                isPermissionError = true
            )
            return
        }
        val gen = sessionGeneration.incrementAndGet()
        val prevJob = prepareNewSession(resetState = false, stopCaptureService = true)
        val initialSource = if (isHeadphoneConnected()) {
            RecognitionAudioSource.HEADPHONES
        } else {
            RecognitionAudioSource.MICROPHONE
        }
        activeJob = scope.launch {
            withTimeoutOrNull(1_500L) { prevJob?.join() }
            if (sessionGeneration.get() != gen) return@launch
            sessionMutex.withLock {
                if (sessionGeneration.get() != gen) return@withLock
                runListenAndFindPipeline(
                    maxDurationMs = durationMs.coerceIn(MIN_WINDOW_MS + 1_000L, MAX_LISTEN_MS),
                    mediaProjection = null,
                    initialSource = initialSource,
                    generation = gen
                )
            }
        }
    }

    /**
     * Starts internal device audio identification using a user-consented `MediaProjection` result.
     * Falls back automatically to the device microphone if projection setup fails.
     */
    fun startInternalPlaybackCapture(resultCode: Int, data: Intent, durationMs: Long = MAX_LISTEN_MS) {
        val gen = sessionGeneration.incrementAndGet()
        val prevJob = prepareNewSession(resetState = false, stopCaptureService = true)
        _state.value = RecognitionState.Listening(audioSource = RecognitionAudioSource.INTERNAL)

        activeJob = scope.launch {
            withTimeoutOrNull(1_500L) { prevJob?.join() }
            if (sessionGeneration.get() != gen) return@launch
            sessionMutex.withLock {
                if (sessionGeneration.get() != gen) return@withLock
                var projection: MediaProjection? = null
                try {
                    ContextCompat.startForegroundService(
                        appContext,
                        Intent(appContext, AudioPlaybackCaptureService::class.java)
                    )
                    val ready = withTimeoutOrNull(3_000L) {
                        combine(
                            AudioPlaybackCaptureService.isForegroundReady,
                            AudioPlaybackCaptureService.foregroundStartFailed
                        ) { readyFlag, failedFlag -> readyFlag to failedFlag }
                            .first { (readyFlag, failedFlag) -> readyFlag || failedFlag }
                            .first
                    } == true
                    if (ready && sessionGeneration.get() == gen) {
                        val mgr = appContext.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
                        projection = runCatching { mgr?.getMediaProjection(resultCode, data) }.getOrNull()
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    projection = null
                }

                if (sessionGeneration.get() != gen) {
                    runCatching { projection?.stop() }
                    AudioPlaybackCaptureService.stop(appContext)
                    return@withLock
                }

                if (projection == null) {
                    AudioPlaybackCaptureService.stop(appContext)
                    if (!hasMicrophonePermission()) {
                        _state.value = RecognitionState.Error(
                            message = "Device audio capture unavailable and microphone permission is missing.",
                            isPermissionError = true
                        )
                        return@withLock
                    }
                    runListenAndFindPipeline(
                        maxDurationMs = durationMs.coerceIn(MIN_WINDOW_MS + 1_000L, MAX_LISTEN_MS),
                        mediaProjection = null,
                        initialSource = if (isHeadphoneConnected()) {
                            RecognitionAudioSource.HEADPHONES
                        } else {
                            RecognitionAudioSource.MICROPHONE
                        },
                        generation = gen
                    )
                    return@withLock
                }

                activeProjection = projection
                runListenAndFindPipeline(
                    maxDurationMs = durationMs.coerceIn(MIN_WINDOW_MS + 1_000L, MAX_LISTEN_MS),
                    mediaProjection = projection,
                    initialSource = RecognitionAudioSource.INTERNAL,
                    generation = gen
                )
            }
        }
    }

    /**
     * Submits any offline-queued audio signatures saved from earlier failed network attempts.
     */
    fun retryPendingTags() {
        val pending = pendingStore.getAll()
        if (pending.isEmpty()) {
            _pendingCount.value = 0
            return
        }
        val gen = sessionGeneration.incrementAndGet()
        val prevJob = prepareNewSession(resetState = false, stopCaptureService = true)
        activeJob = scope.launch {
            withTimeoutOrNull(1_500L) { prevJob?.join() }
            if (sessionGeneration.get() != gen) return@launch
            sessionMutex.withLock {
                if (sessionGeneration.get() != gen) return@withLock
                _state.value = RecognitionState.Matching(attemptCount = 1, audioSource = pending.first().audioSource)
                var lastNetworkError: Exception? = null
                var matchedAny = false
                for (item in pending) {
                    if (!isActive || sessionGeneration.get() != gen) break
                    try {
                        var outcome = client.recognizeStep(item.signatureUri, item.sampleMs, item.audioSource, item.tagId)
                        if (outcome is TagMatchOutcome.Retry) {
                            delay(outcome.retryInMs.coerceIn(400L, 2_000L))
                            outcome = client.recognizeStep(item.signatureUri, item.sampleMs, item.audioSource, item.tagId)
                        }
                        when (outcome) {
                            is TagMatchOutcome.Match -> {
                                pendingStore.remove(item.tagId)
                                _pendingCount.value = pendingStore.count()
                                if (!matchedAny) {
                                    matchedAny = true
                                    emitMatchedSong(outcome.song, item.audioSource)
                                }
                            }
                            TagMatchOutcome.NoMatch -> {
                                pendingStore.remove(item.tagId)
                            }
                            is TagMatchOutcome.Retry -> {
                                // Retain queued item so the user can retry again later.
                            }
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        lastNetworkError = e
                    }
                }
                _pendingCount.value = pendingStore.count()
                if (!matchedAny && sessionGeneration.get() == gen) {
                    _state.value = if (lastNetworkError != null) {
                        RecognitionState.Error(
                            message = "Still offline or unreachable. ${pendingStore.count()} clip(s) kept for retry.",
                            savedOffline = pendingStore.count() > 0
                        )
                    } else {
                        RecognitionState.NoMatch
                    }
                }
            }
        }
    }

    fun cancel() {
        sessionGeneration.incrementAndGet()
        prepareNewSession(resetState = true, stopCaptureService = true)
    }

    private fun prepareNewSession(resetState: Boolean, stopCaptureService: Boolean): Job? {
        val prev = activeJob
        prev?.cancel()
        activeJob = null
        streamResolveJob?.cancel()
        streamResolveJob = null
        synchronized(recorderLock) {
            runCatching { activeRecorderRef.getAndSet(null)?.stop() }
        }
        runCatching { activeProjection?.stop() }
        activeProjection = null
        if (stopCaptureService) {
            AudioPlaybackCaptureService.stop(appContext)
        }
        if (resetState) {
            _state.value = RecognitionState.Idle
        }
        return prev
    }

    @SuppressLint("MissingPermission")
    private suspend fun runListenAndFindPipeline(
        maxDurationMs: Long,
        mediaProjection: MediaProjection?,
        initialSource: RecognitionAudioSource,
        generation: Long
    ) = coroutineScope {
        val ringBuffer16k = AudioRingBuffer(AudioSignature.SAMPLE_RATE, maxSeconds = 18.5f)
        val incrementalSession = AudioSignature.IncrementalSession(maxRollingSeconds = 12.0f)
        val captureRunning = AtomicBoolean(true)
        val sessionTerminated = AtomicBoolean(false)
        val captureFailedMessage = MutableStateFlow<String?>(null)
        val activeSource = MutableStateFlow(initialSource)
        val attemptCounter = MutableStateFlow(0)
        val stageHint = MutableStateFlow<String?>(null)
        val tagSessionId = UUID.randomUUID().toString().uppercase()

        val focusHandle = if (initialSource != RecognitionAudioSource.INTERNAL) {
            requestTransientAudioFocus()
        } else {
            null
        }

        val captureJob = launch(Dispatchers.IO) {
            try {
                captureAudioIntoRingBuffer(
                    ringBuffer16k = ringBuffer16k,
                    incrementalSession = incrementalSession,
                    maxDurationMs = maxDurationMs,
                    mediaProjection = mediaProjection,
                    captureRunning = captureRunning,
                    sessionTerminated = sessionTerminated,
                    activeSource = activeSource,
                    attemptCounter = attemptCounter,
                    stageHint = stageHint
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                captureFailedMessage.value = e.message ?: "Audio capture failed"
            } finally {
                captureRunning.set(false)
            }
        }

        try {
            var lastEvaluatedMs = 0L
            var latestSignatureUri: String? = null
            var latestSampleMs = 0L
            var lastNetworkFailure: Exception? = null
            var hadNonSilentAudio = false
            var usedTailRecovery = false

            while (isActive) {
                val bufferedMs = ringBuffer16k.availableDurationMs()
                val stillRecording = captureRunning.get()

                if (captureFailedMessage.value != null && bufferedMs < MIN_WINDOW_MS) {
                    _state.value = RecognitionState.Error(captureFailedMessage.value!!)
                    return@coroutineScope
                }

                val readyForInitialProbe = bufferedMs >= MIN_WINDOW_MS && lastEvaluatedMs == 0L
                val readyForProgressiveProbe = bufferedMs - lastEvaluatedMs >= PROBE_STEP_MS && bufferedMs >= MIN_WINDOW_MS
                val captureJustEnded = !stillRecording && bufferedMs > lastEvaluatedMs && bufferedMs >= 1_500L

                if (!readyForInitialProbe && !readyForProgressiveProbe && !captureJustEnded) {
                    if (!stillRecording) break
                    delay(100L)
                    continue
                }

                val full16k = ringBuffer16k.snapshotAll()
                val stats = AudioRingBuffer.analyzeSignal(full16k)
                if (stats.isSilent) {
                    lastEvaluatedMs = bufferedMs
                    stageHint.value = "Listening for music…"
                    if (!stillRecording) break
                    delay(350L)
                    continue
                }
                hadNonSilentAudio = true
                lastEvaluatedMs = bufferedMs

                val attempt = attemptCounter.value + 1
                attemptCounter.value = attempt
                stageHint.value = when {
                    attempt >= 4 && bufferedMs >= 8_500L -> "Extending listen window for difficult audio…"
                    attempt >= 2 -> "Checking match (pass $attempt)…"
                    else -> "Matching acoustic fingerprint…"
                }
                if (!stillRecording) {
                    _state.value = RecognitionState.Matching(attempt, activeSource.value)
                }

                val isQuiet = stats.peakAbs < 2_200
                val useTailWindow = attempt >= 4 && bufferedMs >= 8_000L && attempt % 2 == 0

                val (signatureUri, sampleMs) = withContext(Dispatchers.Default) {
                    buildBestSignature(
                        full16k = full16k,
                        bufferedMs = bufferedMs,
                        isQuiet = isQuiet,
                        useTailWindow = useTailWindow,
                        incrementalSession = incrementalSession
                    )
                }
                if (useTailWindow) usedTailRecovery = true
                latestSignatureUri = signatureUri
                latestSampleMs = sampleMs

                try {
                    when (val outcome = client.recognizeStep(signatureUri, sampleMs, activeSource.value, tagSessionId)) {
                        is TagMatchOutcome.Match -> {
                            sessionTerminated.set(true)
                            captureRunning.set(false)
                            synchronized(recorderLock) {
            runCatching { activeRecorderRef.getAndSet(null)?.stop() }
        }
                            withTimeoutOrNull(400L) { captureJob.cancelAndJoin() }
                            emitMatchedSong(outcome.song, activeSource.value)
                            return@coroutineScope
                        }
                        is TagMatchOutcome.Retry -> {
                            lastNetworkFailure = null
                            if (stillRecording) {
                                delay(outcome.retryInMs.coerceIn(450L, 1_800L))
                            }
                        }
                        TagMatchOutcome.NoMatch -> {
                            lastNetworkFailure = null
                            if (!stillRecording) {
                                // One final boosted/clean-tail fallback if capture ended without testing the tail
                                if (!usedTailRecovery && bufferedMs >= 6_000L) {
                                    usedTailRecovery = true
                                    val tail16k = PcmResampler.applySoftGainIfQuiet(ringBuffer16k.snapshotTail(5.5f))
                                    if (tail16k.size >= AudioSignature.SAMPLE_RATE * 2) {
                                        val tailUri = AudioSignature.toDataUri(tail16k, maxRollingSeconds = 6.0f)
                                        val tailMs = (tail16k.size * 1000L) / AudioSignature.SAMPLE_RATE
                                        val tailOutcome = runCatchingCancellable {
                                            client.recognizeStep(tailUri, tailMs, activeSource.value, tagSessionId)
                                        }.getOrNull()
                                        if (tailOutcome is TagMatchOutcome.Match) {
                                            sessionTerminated.set(true)
                                            captureRunning.set(false)
                                            synchronized(recorderLock) {
            runCatching { activeRecorderRef.getAndSet(null)?.stop() }
        }
                                            withTimeoutOrNull(400L) { captureJob.cancelAndJoin() }
                                            emitMatchedSong(tailOutcome.song, activeSource.value)
                                            return@coroutineScope
                                        }
                                    }
                                }
                                break
                            }
                            delay(400L)
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: RecognitionFailure.RateLimited) {
                    lastNetworkFailure = e
                    if (!stillRecording) break
                    delay(1_800L)
                } catch (e: Exception) {
                    lastNetworkFailure = e
                    if (!stillRecording) break
                    delay(750L)
                }
            }

            captureJob.join()

            captureFailedMessage.value?.let { msg ->
                if (!hadNonSilentAudio) {
                    _state.value = RecognitionState.Error(msg)
                    return@coroutineScope
                }
            }

            if (!hadNonSilentAudio) {
                _state.value = RecognitionState.NoMatch
                EchoNotificationManager.showRecognitionNoMatch(appContext)
                return@coroutineScope
            }

            if (lastNetworkFailure != null) {
                val canQueueOffline = activeSource.value != RecognitionAudioSource.INTERNAL &&
                    latestSignatureUri != null &&
                    latestSampleMs >= 2_000L
                if (canQueueOffline) {
                    pendingStore.enqueue(
                        PendingTag(
                            tagId = tagSessionId,
                            signatureUri = latestSignatureUri!!,
                            sampleMs = latestSampleMs,
                            audioSource = activeSource.value,
                            createdAtMs = System.currentTimeMillis()
                        )
                    )
                    _pendingCount.value = pendingStore.count()
                    EchoNotificationManager.showRecognitionSavedOffline(appContext)
                }
                _state.value = RecognitionState.Error(
                    message = if (lastNetworkFailure is RecognitionFailure.RateLimited) {
                        "Recognition rate limit reached. Try again in a moment."
                    } else if (canQueueOffline) {
                        "Network unavailable — audio clip saved for offline retry."
                    } else {
                        "Could not reach recognition server. Check your internet connection."
                    },
                    savedOffline = canQueueOffline
                )
            } else {
                _state.value = RecognitionState.NoMatch
            }
        } finally {
            sessionTerminated.set(true)
            captureRunning.set(false)
            synchronized(recorderLock) {
            runCatching { activeRecorderRef.getAndSet(null)?.stop() }
        }
            withContext(NonCancellable) {
                withTimeoutOrNull(500L) { captureJob.cancelAndJoin() }
                abandonTransientAudioFocus(focusHandle)
                if (mediaProjection != null) {
                    runCatching { mediaProjection.stop() }
                    if (activeProjection === mediaProjection) {
                        activeProjection = null
                    }
                    if (sessionGeneration.get() == generation) {
                        AudioPlaybackCaptureService.stop(appContext)
                    }
                }
            }
        }
    }

    private fun buildBestSignature(
        full16k: ShortArray,
        bufferedMs: Long,
        isQuiet: Boolean,
        useTailWindow: Boolean,
        incrementalSession: AudioSignature.IncrementalSession
    ): Pair<String, Long> {
        // Fast path: incremental session requires 0 FFT recomputation when signal has healthy level
        // and no tail-recovery slice is needed.
        if (!useTailWindow && !isQuiet && bufferedMs >= 3_200L) {
            val sampleMs = bufferedMs.coerceAtMost(12_000L)
            return incrementalSession.snapshotDataUri(windowSeconds = null) to sampleMs
        }

        val sourceSlice = if (useTailWindow) {
            val tailCount = minOf(full16k.size, AudioSignature.SAMPLE_RATE * 6)
            full16k.copyOfRange(full16k.size - tailCount, full16k.size)
        } else {
            AudioSignature.trimLeadingSilence(full16k)
        }
        val prepared = if (isQuiet || useTailWindow) {
            PcmResampler.applySoftGainIfQuiet(sourceSlice)
        } else {
            sourceSlice
        }
        val uri = if (prepared.size >= AudioSignature.SAMPLE_RATE) {
            AudioSignature.toDataUri(prepared, maxRollingSeconds = 12.0f)
        } else {
            incrementalSession.snapshotDataUri(windowSeconds = null)
        }
        val lenMs = (prepared.size * 1000L) / AudioSignature.SAMPLE_RATE
        return uri to lenMs.coerceIn(1_500L, 12_000L)
    }

    @SuppressLint("MissingPermission")
    private suspend fun captureAudioIntoRingBuffer(
        ringBuffer16k: AudioRingBuffer,
        incrementalSession: AudioSignature.IncrementalSession,
        maxDurationMs: Long,
        mediaProjection: MediaProjection?,
        captureRunning: AtomicBoolean,
        sessionTerminated: AtomicBoolean,
        activeSource: MutableStateFlow<RecognitionAudioSource>,
        attemptCounter: StateFlow<Int>,
        stageHint: StateFlow<String?>
    ) {
        var useFloat = false
        var captureRate = DEFAULT_HIGH_RATE
        var recorder: AudioRecord? = null
        var projectionCallback: MediaProjection.Callback? = null

        if (mediaProjection != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projectionCallback = object : MediaProjection.Callback() {
                override fun onStop() {
                    captureRunning.set(false)
                }
            }
            runCatching {
                mediaProjection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))
            }
            val playbackChoice = createBestPlaybackCaptureRecord(mediaProjection)
            if (playbackChoice != null) {
                recorder = playbackChoice.first
                captureRate = playbackChoice.second
            } else {
                projectionCallback?.let { cb ->
                    runCatching { mediaProjection.unregisterCallback(cb) }
                    projectionCallback = null
                }
                runCatching { mediaProjection.stop() }
                if (activeProjection === mediaProjection) {
                    activeProjection = null
                }
                AudioPlaybackCaptureService.stop(appContext)
                activeSource.value = if (isHeadphoneConnected()) {
                    RecognitionAudioSource.HEADPHONES
                } else {
                    RecognitionAudioSource.MICROPHONE
                }
            }
        }

        if (recorder == null) {
            if (!hasMicrophonePermission()) {
                throw IllegalStateException("Microphone permission is required to identify music.")
            }
            val floatChoice = createBestMicRecord(AudioFormat.ENCODING_PCM_FLOAT)
            if (floatChoice != null) {
                recorder = floatChoice.first
                captureRate = floatChoice.second
                useFloat = true
            } else {
                val pcm16Choice = createBestMicRecord(AudioFormat.ENCODING_PCM_16BIT)
                if (pcm16Choice != null) {
                    recorder = pcm16Choice.first
                    captureRate = pcm16Choice.second
                    useFloat = false
                } else {
                    throw IllegalStateException("Microphone is unavailable right now.")
                }
            }
        }

        val floatBuf = if (useFloat) FloatArray(CHUNK_SAMPLES) else null
        val shortBuf = ShortArray(CHUNK_SAMPLES)
        val resampler = PcmResampler.StreamingResampler(captureRate, AudioSignature.SAMPLE_RATE)
        val dcFilter = PcmResampler.HighPassDcFilter(alpha = 0.96)
        val fft = SpectralFft(512)
        val startMs = System.currentTimeMillis()
        var lastUiEmitMs = 0L

        try {
            activeRecorderRef.set(recorder)
            recorder.startRecording()
            while (captureRunning.get() && !sessionTerminated.get() && currentCoroutineContext().isActive &&
                (System.currentTimeMillis() - startMs < maxDurationMs)
            ) {
                val read = if (useFloat && floatBuf != null) {
                    recorder.read(floatBuf, 0, floatBuf.size, AudioRecord.READ_BLOCKING)
                } else {
                    recorder.read(shortBuf, 0, shortBuf.size)
                }
                if (!captureRunning.get() || sessionTerminated.get() || !currentCoroutineContext().isActive) {
                    break
                }
                if (read < 0) {
                    throw IllegalStateException("Audio read failed ($read)")
                }
                if (read == 0) continue

                val rawChunk = if (useFloat && floatBuf != null) {
                    PcmResampler.floatToPcm16(floatBuf, read)
                } else {
                    shortBuf
                }

                // Condition audio into clean 16 kHz PCM and stream incrementally into SigX-style session
                val pcm16k = resampler.process(rawChunk, read)
                if (pcm16k.isNotEmpty()) {
                    dcFilter.processInPlace(pcm16k)
                    ringBuffer16k.append(pcm16k)
                    incrementalSession.flow(pcm16k)
                }

                val now = System.currentTimeMillis()
                if (now - lastUiEmitMs >= 50L && captureRunning.get() && !sessionTerminated.get() && currentCoroutineContext().isActive) {
                    lastUiEmitMs = now
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val v = rawChunk[i].toDouble()
                        sumSq += v * v
                    }
                    val rms = sqrt(sumSq / read) / Short.MAX_VALUE.toDouble()
                    val amp = (rms * 5.5).toFloat().coerceIn(0f, 1f)
                    val bands = SpectralFft.computeVisualizerBands(rawChunk, read, captureRate, fft)
                    val elapsedSec = ((now - startMs) / 1000L).toInt()

                    _state.update { current ->
                        if (!sessionTerminated.get() && current !is RecognitionState.Matched) {
                            RecognitionState.Listening(
                                amplitude = amp,
                                elapsedSeconds = elapsedSec,
                                spectrum = bands,
                                audioSource = activeSource.value,
                                attemptCount = attemptCounter.value,
                                stageHint = stageHint.value
                            )
                        } else {
                            current
                        }
                    }
                }
            }
        } finally {
            synchronized(recorderLock) {
                activeRecorderRef.compareAndSet(recorder, null)
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
            }
            if (mediaProjection != null && projectionCallback != null) {
                runCatching { mediaProjection.unregisterCallback(projectionCallback) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createBestMicRecord(encoding: Int): Pair<AudioRecord, Int>? {
        val sources = AudioSourceDetector.preferredMicSources(appContext)
        for (rate in SAMPLE_RATE_PREFERENCE) {
            val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, encoding)
            if (minBuf <= 0) continue
            for (source in sources) {
                val candidate = runCatching {
                    AudioRecord(
                        source,
                        rate,
                        AudioFormat.CHANNEL_IN_MONO,
                        encoding,
                        (minBuf * 2).coerceAtLeast(CHUNK_SAMPLES * 4)
                    )
                }.getOrNull()
                if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                    return candidate to rate
                }
                runCatching { candidate?.release() }
            }
        }
        return null
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    @SuppressLint("MissingPermission")
    private fun createBestPlaybackCaptureRecord(mediaProjection: MediaProjection): Pair<AudioRecord, Int>? {
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        for (rate in SAMPLE_RATE_PREFERENCE) {
            val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, encoding)
            if (minBuf <= 0) continue

            val candidate = runCatching {
                val config = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()

                val format = AudioFormat.Builder()
                    .setEncoding(encoding)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build()

                AudioRecord.Builder()
                    .setAudioPlaybackCaptureConfig(config)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes((minBuf * 2).coerceAtLeast(CHUNK_SAMPLES * 4))
                    .build()
            }.getOrNull()

            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                return candidate to rate
            }
            runCatching { candidate?.release() }
        }
        return null
    }

    private class FocusHandle(
        val request: AudioFocusRequest? = null,
        val legacyListener: AudioManager.OnAudioFocusChangeListener? = null
    )

    private fun requestTransientAudioFocus(): FocusHandle? {
        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener { }
                .build()
            runCatching { audioManager.requestAudioFocus(req) }
            FocusHandle(request = req)
        } else {
            val listener = AudioManager.OnAudioFocusChangeListener { }
            @Suppress("DEPRECATION")
            runCatching {
                audioManager.requestAudioFocus(
                    listener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
            }
            FocusHandle(legacyListener = listener)
        }
    }

    private fun abandonTransientAudioFocus(handle: FocusHandle?) {
        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (handle == null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            handle.request?.let { req -> runCatching { audioManager.abandonAudioFocusRequest(req) } }
        } else {
            @Suppress("DEPRECATION")
            handle.legacyListener?.let { listener -> runCatching { audioManager.abandonAudioFocus(listener) } }
        }
    }

    private fun emitMatchedSong(song: RecognizedSong, source: RecognitionAudioSource) {
        val initialTrack = Track(
            id = "shazam_${song.trackKey ?: song.tagId ?: UUID.randomUUID()}",
            title = song.title,
            artistName = song.artist,
            albumName = song.album.orEmpty(),
            coverArtUrl = song.coverUrl.orEmpty(),
            durationMs = 0L,
            mediaUri = "",
            genre = song.genre ?: "Music",
            releaseYear = song.releaseYear.orEmpty(),
            badgeLabel = "Shazam"
        )
        val label = "Shazam Fingerprint · ${source.label}"

        // Record immediately in persistent recognition history
        _history.value = historyStore.add(
            RecognizedHistoryItem(
                id = initialTrack.id,
                title = song.title,
                artist = song.artist,
                album = song.album.orEmpty(),
                coverUrl = song.coverUrl.orEmpty(),
                shazamUrl = song.shazamUrl,
                releaseYear = song.releaseYear.orEmpty(),
                genre = song.genre.orEmpty(),
                sourceLabel = label,
                confidence = song.confidence
            )
        )

        // Show Matched state IMMEDIATELY (<50 ms) instead of blocking the UI up to 4.5 s on stream lookup
        _state.value = RecognitionState.Matched(
            track = initialTrack,
            confidence = song.confidence,
            source = label,
            shazamUrl = song.shazamUrl,
            album = initialTrack.albumName.ifBlank { null },
            isPlayableStreamReady = false
        )
        // Instant popup in Echo or over any other active app + high-priority notification fallback
        IdentifiedSongPopupManager.show(
            context = appContext,
            track = initialTrack,
            confidence = song.confidence,
            sourceLabel = label,
            isPlayableStreamReady = false
        )
        EchoNotificationManager.showRecognitionMatched(appContext, initialTrack)

        streamResolveJob?.cancel()
        streamResolveJob = scope.launch {
            val resolved = withTimeoutOrNull(5_000L) {
                runCatchingCancellable {
                    FullTrackStreamResolver.resolveTrackDetails(
                        title = song.title,
                        artistName = song.artist,
                        albumName = song.album.orEmpty()
                    )
                }.getOrNull()
            }
            val current = _state.value
            if (current is RecognitionState.Matched && current.track.id == initialTrack.id) {
                val readyTrack = if (resolved != null) {
                    current.track.copy(
                        mediaUri = resolved.streamUrl,
                        coverArtUrl = current.track.coverArtUrl.ifBlank { resolved.coverArtUrl.orEmpty() },
                        albumName = current.track.albumName.ifBlank { resolved.albumName.orEmpty() },
                        durationMs = resolved.durationMs ?: 0L
                    )
                } else {
                    current.track
                }
                val streamReady = readyTrack.mediaUri.isNotBlank()
                _state.value = current.copy(
                    track = readyTrack,
                    album = readyTrack.albumName.ifBlank { current.album },
                    isPlayableStreamReady = streamReady
                )
                IdentifiedSongPopupManager.updateMatchedStream(
                    context = appContext,
                    track = readyTrack,
                    isPlayableStreamReady = streamReady
                )
            }
        }
    }

    companion object {
        const val CAPTURE_RATE = 48_000
        private const val DEFAULT_HIGH_RATE = 48_000
        private val SAMPLE_RATE_PREFERENCE = intArrayOf(48_000, 44_100, 16_000)
        private const val CHUNK_SAMPLES = 2048
        private const val MIN_WINDOW_MS = 2_200L
        private const val PROBE_STEP_MS = 1_800L
        private const val MAX_LISTEN_MS = 18_000L

        @Volatile
        private var instance: MusicRecognitionService? = null

        fun getInstance(context: Context): MusicRecognitionService {
            return instance ?: synchronized(this) {
                instance ?: MusicRecognitionService(context.applicationContext).also { instance = it }
            }
        }
    }
}

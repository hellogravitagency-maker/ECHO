package com.spotify.clone.core.player.automix

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.CrossfadeCurve
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class DualDeckMixState(
    val isTransitioning: Boolean = false,
    val progress: Float = 0f,
    val outgoingGain: Float = 1f,
    val incomingGain: Float = 0f,
    val activePlan: MixTransitionPlan? = null
)

/**
 * Dual-deck AutoMix engine using two Media3 ExoPlayer decks and equal-power
 * [CrossfadeCurve] gain ramping with headroom limiting.
 */
class DualDeckMixer(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private var deckA: ExoPlayer? = null
    private var deckB: ExoPlayer? = null
    private var activeDeckIsA = true
    private var transitionJob: Job? = null

    private val _mixState = MutableStateFlow(DualDeckMixState())
    val mixState: StateFlow<DualDeckMixState> = _mixState.asStateFlow()

    private fun ensureDecks() {
        if (deckA == null) {
            deckA = ExoPlayer.Builder(appContext).build()
        }
        if (deckB == null) {
            deckB = ExoPlayer.Builder(appContext).build()
        }
    }

    fun getActiveDeck(): ExoPlayer {
        ensureDecks()
        return if (activeDeckIsA) deckA!! else deckB!!
    }

    fun getStandbyDeck(): ExoPlayer {
        ensureDecks()
        return if (activeDeckIsA) deckB!! else deckA!!
    }

    fun prepareStandbyTrack(track: Track, startPositionMs: Long = 0L, tempoRatio: Float = 1.0f) {
        if (track.mediaUri.isBlank()) return
        val standby = getStandbyDeck()
        standby.setMediaItem(MediaItem.fromUri(track.mediaUri))
        standby.volume = 0f
        standby.playbackParameters = PlaybackParameters(tempoRatio.coerceIn(0.90f, 1.10f))
        standby.prepare()
        if (startPositionMs > 0L) {
            standby.seekTo(startPositionMs)
        }
    }

    fun startTransition(plan: MixTransitionPlan, onComplete: () -> Unit = {}) {
        transitionJob?.cancel()
        val outgoing = getActiveDeck()
        val incoming = getStandbyDeck()

        val durationMs = plan.durationMs.coerceAtLeast(CrossfadeCurve.MIN_OVERLAP_MS)
        incoming.volume = 0f
        incoming.play()

        transitionJob = scope.launch {
            val startTime = System.currentTimeMillis()
            while (isActive) {
                val elapsed = System.currentTimeMillis() - startTime
                val progress = (elapsed.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

                val outRaw = CrossfadeCurve.outgoingGain(progress)
                val inRaw = CrossfadeCurve.incomingGain(progress)
                val trim = CrossfadeCurve.headroom(inRaw, outRaw)

                val outGain = (outRaw * trim).coerceIn(0f, 1f)
                val inGain = (inRaw * trim).coerceIn(0f, 1f)

                outgoing.volume = outGain
                incoming.volume = inGain

                _mixState.value = DualDeckMixState(
                    isTransitioning = progress < 1f,
                    progress = progress,
                    outgoingGain = outGain,
                    incomingGain = inGain,
                    activePlan = plan
                )

                if (progress >= 1f) break
                delay(24L)
            }

            outgoing.pause()
            outgoing.volume = 1f
            incoming.playbackParameters = PlaybackParameters(1.0f)
            activeDeckIsA = !activeDeckIsA
            _mixState.value = DualDeckMixState()
            onComplete()
        }
    }

    fun cancelTransition() {
        transitionJob?.cancel()
        transitionJob = null
        deckA?.volume = 1f
        deckB?.volume = 1f
        _mixState.value = DualDeckMixState()
    }

    fun release() {
        cancelTransition()
        deckA?.release()
        deckB?.release()
        deckA = null
        deckB = null
    }
}

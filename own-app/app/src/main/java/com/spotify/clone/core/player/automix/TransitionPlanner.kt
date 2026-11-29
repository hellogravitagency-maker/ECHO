package com.spotify.clone.core.player.automix

import com.spotify.clone.core.model.Track
import kotlin.math.abs

data class MixTransitionPlan(
    val outgoingTrackId: String,
    val incomingTrackId: String,
    val outgoingStartMs: Long,
    val incomingStartMs: Long,
    val durationMs: Long,
    val harmonicScore: Float,
    val tempoRatio: Float,
    val reason: String
)

/**
 * Computes beat-aligned, harmonically aware transition windows between an outgoing
 * and incoming track.
 */
object TransitionPlanner {

    fun planTransition(
        outgoing: Track,
        outgoingProfile: TrackAudioProfile,
        incoming: Track,
        incomingProfile: TrackAudioProfile,
        maxDurationMs: Long = 12_000L
    ): MixTransitionPlan {
        val harmonicScore = CamelotClassifier.compatibilityScore(
            outgoingProfile.camelotKey,
            incomingProfile.camelotKey
        )

        val rawTempoRatio = outgoingProfile.bpm / incomingProfile.bpm.coerceAtLeast(1f)
        val tempoRatio = rawTempoRatio.coerceIn(0.92f, 1.08f)

        val outgoingDuration = outgoing.durationMs.coerceAtLeast(20_000L)
        val availableOutroMs = (outgoingDuration - outgoingProfile.outroStartMs).coerceAtLeast(3_000L)
        val targetDuration = minOf(maxDurationMs, availableOutroMs, incomingProfile.introEndMs + 4_000L)
            .coerceIn(3_000L, maxDurationMs.coerceAtLeast(3_000L))

        // Snap transition duration to 4-bar / 8-bar beat grid of outgoing BPM
        val beatMs = (60_000f / outgoingProfile.bpm.coerceAtLeast(60f))
        val barMs = beatMs * 4f
        val bars = (targetDuration / barMs).toInt().coerceIn(1, 8)
        val snappedDurationMs = (bars * barMs).toLong().coerceIn(2_500L, maxDurationMs.coerceAtLeast(2_500L))

        val outgoingStartMs = (outgoingDuration - snappedDurationMs).coerceAtLeast(0L)
        val incomingStartMs = if (abs(outgoingProfile.energy - incomingProfile.energy) < 0.2f) {
            0L
        } else {
            (incomingProfile.introEndMs / 3L).coerceAtMost(3_000L)
        }

        val reason = buildString {
            append("${outgoingProfile.camelotKey.code} → ${incomingProfile.camelotKey.code}")
            append(" • ${bars} bars")
            if (harmonicScore >= 0.85f) append(" • Harmonic match")
        }

        return MixTransitionPlan(
            outgoingTrackId = outgoing.id,
            incomingTrackId = incoming.id,
            outgoingStartMs = outgoingStartMs,
            incomingStartMs = incomingStartMs,
            durationMs = snappedDurationMs,
            harmonicScore = harmonicScore,
            tempoRatio = tempoRatio,
            reason = reason
        )
    }
}

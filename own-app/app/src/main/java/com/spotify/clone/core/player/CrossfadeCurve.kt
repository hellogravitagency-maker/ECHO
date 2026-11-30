package com.spotify.clone.core.player

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Equal-power gain law for the track-boundary crossfade (outgoing^2 + incoming^2 == 1).
 *
 * The player is a single ExoPlayer stream, so the fade is a fade-out of the last half and a fade-in
 * of the first half of the next track. [gain] is a pure function of the position, so a seek can
 * never leave the volume stuck. With crossfade off [gain] is always 1 and ExoPlayer's own gapless
 * transition applies.
 */
object CrossfadeCurve {

    const val MIN_OVERLAP_MS = 250L
    private val HALF_PI = (PI / 2.0).toFloat()

    /** Outgoing fader gain at [progress] (0f = full, 1f = silent). */
    fun outgoingGain(progress: Float): Float = cos(progress.coerceIn(0f, 1f) * HALF_PI)

    /** Incoming fader gain at [progress] (0f = silent, 1f = full). */
    fun incomingGain(progress: Float): Float = sin(progress.coerceIn(0f, 1f) * HALF_PI)

    /**
     * Player volume at [positionMs]. [fadeMs] is the user's crossfade duration: half of it fades
     * out the end of a track, half fades in the start of the next. Tracks shorter than twice
     * [fadeMs] and unknown durations are left alone.
     */
    fun gain(positionMs: Long, durationMs: Long, fadeMs: Long): Float {
        if (fadeMs <= 0L || durationMs <= 0L || durationMs < 2 * fadeMs) return 1f
        val half = (fadeMs / 2).coerceAtLeast(MIN_OVERLAP_MS)
        val remaining = durationMs - positionMs
        return when {
            positionMs < half -> incomingGain(positionMs.coerceAtLeast(0L).toFloat() / half)
            remaining < half -> outgoingGain(1f - remaining.coerceAtLeast(0L).toFloat() / half)
            else -> 1f
        }
    }
}

package com.spotify.clone.core.player.automix

import kotlin.math.abs
import kotlin.math.min

data class CamelotKey(
    val number: Int,
    val mode: Mode
) {
    enum class Mode { A, B }

    val code: String get() = "$number${mode.name}"
}

/**
 * Camelot Wheel harmonic classifier for DJ beatmatching and key-compatible transitions.
 */
object CamelotClassifier {

    // Maps pitch class (0 = C, 1 = C#, ..., 11 = B) to Camelot number for Major (B) and Minor (A)
    private val MAJOR_CAMELOT = intArrayOf(8, 3, 10, 5, 12, 7, 2, 9, 4, 11, 6, 1)
    private val MINOR_CAMELOT = intArrayOf(5, 12, 7, 2, 9, 4, 11, 6, 1, 8, 3, 10)

    fun fromPitchClass(pitchClass: Int, isMajor: Boolean): CamelotKey {
        val normalized = ((pitchClass % 12) + 12) % 12
        return if (isMajor) {
            CamelotKey(MAJOR_CAMELOT[normalized], CamelotKey.Mode.B)
        } else {
            CamelotKey(MINOR_CAMELOT[normalized], CamelotKey.Mode.A)
        }
    }

    /**
     * Returns a harmonic compatibility score in [0f, 1f] between two Camelot keys.
     */
    fun compatibilityScore(a: CamelotKey, b: CamelotKey): Float {
        if (a == b) return 1.0f

        val rawDiff = abs(a.number - b.number)
        val wheelDist = min(rawDiff, 12 - rawDiff)

        return when {
            // Relative major/minor (same number, A <-> B)
            wheelDist == 0 && a.mode != b.mode -> 0.92f
            // Adjacent step on same ring (+/-1)
            wheelDist == 1 && a.mode == b.mode -> 0.88f
            // Energy boost (+2 or +7 semitones / +2 wheel steps)
            wheelDist == 2 && a.mode == b.mode -> 0.72f
            // Diagonal relative shift
            wheelDist == 1 && a.mode != b.mode -> 0.65f
            else -> 0.25f
        }
    }

    fun areHarmonicCompatible(a: CamelotKey, b: CamelotKey): Boolean =
        compatibilityScore(a, b) >= 0.65f
}

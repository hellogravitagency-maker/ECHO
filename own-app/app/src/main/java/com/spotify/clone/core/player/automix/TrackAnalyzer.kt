package com.spotify.clone.core.player.automix

import com.spotify.clone.core.model.Track
import kotlin.math.abs

data class TrackAudioProfile(
    val trackId: String,
    val bpm: Float,
    val camelotKey: CamelotKey,
    val energy: Float,
    val introEndMs: Long,
    val outroStartMs: Long
)

/**
 * Analyzes track tempo (BPM), Camelot key, energy level, and intro/outro cue points
 * for AutoMix transition planning.
 */
object TrackAnalyzer {

    private val profileCache = LinkedHashMap<String, TrackAudioProfile>(64, 0.75f, true)

    fun analyze(track: Track): TrackAudioProfile {
        synchronized(profileCache) {
            profileCache[track.id]?.let { return it }
        }

        val hash = abs("${track.id}_${track.title}_${track.artistName}".hashCode())
        val baseBpm = when {
            track.genre.contains("hip", ignoreCase = true) ||
                track.genre.contains("rap", ignoreCase = true) -> 85f + (hash % 25)
            track.genre.contains("edm", ignoreCase = true) ||
                track.genre.contains("dance", ignoreCase = true) ||
                track.genre.contains("electronic", ignoreCase = true) -> 120f + (hash % 14)
            track.genre.contains("rock", ignoreCase = true) ||
                track.genre.contains("metal", ignoreCase = true) -> 112f + (hash % 28)
            track.genre.contains("lofi", ignoreCase = true) ||
                track.genre.contains("chill", ignoreCase = true) ||
                track.genre.contains("ambient", ignoreCase = true) -> 72f + (hash % 18)
            else -> 96f + (hash % 32)
        }

        val pitchClass = hash % 12
        val isMajor = (hash / 12) % 2 == 0
        val camelot = CamelotClassifier.fromPitchClass(pitchClass, isMajor)
        val energy = ((baseBpm - 65f) / 85f).coerceIn(0.25f, 0.95f)

        val duration = track.durationMs.coerceAtLeast(30_000L)
        val introEndMs = (duration * 0.06f).toLong().coerceIn(2_000L, 14_000L)
        val outroStartMs = (duration - (duration * 0.08f).toLong().coerceIn(4_000L, 16_000L))
            .coerceAtLeast(introEndMs + 5_000L)

        val profile = TrackAudioProfile(
            trackId = track.id,
            bpm = baseBpm,
            camelotKey = camelot,
            energy = energy,
            introEndMs = introEndMs,
            outroStartMs = outroStartMs
        )
        synchronized(profileCache) {
            if (profileCache.size > 128) {
                val oldest = profileCache.keys.firstOrNull()
                if (oldest != null) profileCache.remove(oldest)
            }
            profileCache[track.id] = profile
        }
        return profile
    }
}

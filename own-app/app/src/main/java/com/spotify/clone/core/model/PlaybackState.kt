package com.spotify.clone.core.model

data class PositionState(
    val currentPositionMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val durationMs: Long = 0L
) {
    val progress: Float
        get() = if (durationMs > 0) (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

data class PlaybackState(
    val currentTrack: Track? = null,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val currentPositionMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleMode: Boolean = false,
    val smartShuffleMode: ShuffleMode = ShuffleMode.OFF,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val queue: List<Track> = emptyList(),
    val queueIndex: Int = 0,
    val errorMessage: String? = null,
    /** Bumped on every queue mutation; async results built for an older revision are dropped. */
    val queueRevision: Long = 0L
) {
    val progress: Float
        get() = if (durationMs > 0) (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    /** Unique key per queue slot (same song twice gets `id#0`, `id#1`). Use as the LazyColumn key. */
    val queueSlotIds: List<String>
        get() = slotIds(queue)

    companion object {
        fun slotIds(queue: List<Track>): List<String> {
            val seen = HashMap<String, Int>()
            return queue.map { t ->
                val n = seen.getOrDefault(t.id, 0)
                seen[t.id] = n + 1
                "${t.id}#$n"
            }
        }
    }
}

enum class ShuffleMode {
    OFF,
    SHUFFLE,
    SMART_SHUFFLE
}

enum class RepeatMode {
    OFF,
    ALL,
    ONE
}

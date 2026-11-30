package com.spotify.clone.core.player

import com.spotify.clone.core.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Rolling look-ahead: keeps the next [LOOKAHEAD] upcoming tracks resolved to fresh stream URLs so a
 * track boundary never waits on the network. [update] replaces the running pass; [cancel] stops it
 * (queue changed). A URL older than [staleMs] is resolved again.
 *
 * [resolve] gets a track with a blank `mediaUri` when a re-resolve is wanted. [onResolved] runs in
 * [scope]'s context and must be quick.
 */
class QueuePreResolver(
    private val scope: CoroutineScope,
    private val needsResolve: (Track) -> Boolean,
    private val resolve: suspend (Track) -> Track,
    private val onResolved: (Track) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val staleMs: Long = STALE_MS
) {
    private var job: Job? = null
    private val resolvedAt = ConcurrentHashMap<String, Long>()

    fun update(upcoming: List<Track>) {
        job?.cancel()
        val now = clock()
        val targets = upcoming.take(LOOKAHEAD).filter { t ->
            needsResolve(t) || (resolvedAt[t.id]?.let { now - it > staleMs } ?: false)
        }
        job = if (targets.isEmpty()) null else scope.launch {
            for (t in targets) {
                val stale = !needsResolve(t)
                val r = resolve(if (stale) t.copy(mediaUri = "") else t)
                resolvedAt[t.id] = clock()
                if (r.mediaUri.isNotBlank() && r.mediaUri != t.mediaUri) onResolved(r)
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }

    companion object {
        const val LOOKAHEAD = 3

        /** Longer than the resolver's own 20 min URL cache so a re-resolve really fetches. */
        const val STALE_MS = 25L * 60_000L
    }
}

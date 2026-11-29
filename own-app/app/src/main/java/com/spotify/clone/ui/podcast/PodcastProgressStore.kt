package com.spotify.clone.ui.podcast

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class EpisodeProgress(
    val episodeId: String,
    val positionMs: Long,
    val durationMs: Long,
    val isCompleted: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val fraction: Float
        get() = if (durationMs <= 0L) 0f else (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
}

/**
 * Persists podcast episode playback progress and subscribed shows.
 */
object PodcastProgressStore {
    private const val PREFS_NAME = "echo_podcast_progress"
    private const val KEY_PROGRESS_MAP = "episode_progress_json"
    private const val KEY_SUBSCRIPTIONS = "subscribed_shows"

    private var prefs: SharedPreferences? = null

    private val _progressMap = MutableStateFlow<Map<String, EpisodeProgress>>(emptyMap())
    val progressMap: StateFlow<Map<String, EpisodeProgress>> = _progressMap.asStateFlow()

    private val _subscribedShowIds = MutableStateFlow<Set<String>>(emptySet())
    val subscribedShowIds: StateFlow<Set<String>> = _subscribedShowIds.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = p
        val raw = p.getString(KEY_PROGRESS_MAP, null)
        if (!raw.isNullOrBlank()) {
            _progressMap.value = parseProgress(raw)
        }
        _subscribedShowIds.value = p.getStringSet(KEY_SUBSCRIPTIONS, emptySet())?.toSet() ?: emptySet()
    }

    fun updateProgress(episodeId: String, positionMs: Long, durationMs: Long) {
        val completed = durationMs > 0L && positionMs >= (durationMs * 0.95f)
        val entry = EpisodeProgress(
            episodeId = episodeId,
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(1L),
            isCompleted = completed,
            updatedAtMs = System.currentTimeMillis()
        )
        val updated = _progressMap.value.toMutableMap().apply { put(episodeId, entry) }
        _progressMap.value = updated
        persistProgress(updated)
    }

    fun markCompleted(episodeId: String, durationMs: Long) {
        updateProgress(episodeId, durationMs, durationMs)
    }

    fun toggleSubscribe(showId: String) {
        val next = _subscribedShowIds.value.toMutableSet()
        if (!next.add(showId)) next.remove(showId)
        _subscribedShowIds.value = next
        prefs?.edit()?.putStringSet(KEY_SUBSCRIPTIONS, next)?.apply()
    }

    private fun persistProgress(map: Map<String, EpisodeProgress>) {
        val root = JSONObject()
        map.forEach { (id, ep) ->
            root.put(
                id,
                JSONObject().apply {
                    put("pos", ep.positionMs)
                    put("dur", ep.durationMs)
                    put("done", ep.isCompleted)
                    put("ts", ep.updatedAtMs)
                }
            )
        }
        prefs?.edit()?.putString(KEY_PROGRESS_MAP, root.toString())?.apply()
    }

    private fun parseProgress(raw: String): Map<String, EpisodeProgress> {
        return runCatching {
            val root = JSONObject(raw)
            val result = mutableMapOf<String, EpisodeProgress>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val obj = root.optJSONObject(id) ?: continue
                result[id] = EpisodeProgress(
                    episodeId = id,
                    positionMs = obj.optLong("pos", 0L),
                    durationMs = obj.optLong("dur", 1L),
                    isCompleted = obj.optBoolean("done", false),
                    updatedAtMs = obj.optLong("ts", 0L)
                )
            }
            result
        }.getOrDefault(emptyMap())
    }
}

package com.spotify.clone.core.lyrics

import android.content.Context
import android.content.SharedPreferences

/** Minimal key/value seam so the offset logic is unit-testable without Android. */
interface LyricsKeyValueStore {
    fun getLong(key: String): Long?
    fun putLong(key: String, value: Long)
    fun remove(key: String)
    fun clear()
}

class InMemoryLyricsKeyValueStore : LyricsKeyValueStore {
    private val map = HashMap<String, Long>()
    @Synchronized override fun getLong(key: String): Long? = map[key]
    @Synchronized override fun putLong(key: String, value: Long) { map[key] = value }
    @Synchronized override fun remove(key: String) { map.remove(key) }
    @Synchronized override fun clear() { map.clear() }
}

private class SharedPrefsLyricsKeyValueStore(private val prefs: SharedPreferences) : LyricsKeyValueStore {
    override fun getLong(key: String): Long? = if (prefs.contains(key)) prefs.getLong(key, 0L) else null
    override fun putLong(key: String, value: Long) { prefs.edit().putLong(key, value).apply() }
    override fun remove(key: String) { prefs.edit().remove(key).apply() }
    override fun clear() { prefs.edit().clear().apply() }
}

/**
 * Per-track lyrics offset. Positive values show lyrics earlier (same convention as the global
 * `SettingsManager.lyricsOffsetMs`, which stays the default for tracks without their own value).
 */
class LyricsOffsetStore(private val store: LyricsKeyValueStore) {

    /** Offset for [trackId]: the saved per-track value, else [globalDefaultMs]. */
    fun offsetFor(trackId: String, globalDefaultMs: Long = 0L): Long =
        store.getLong(key(trackId)) ?: globalDefaultMs.coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)

    fun hasOffset(trackId: String): Boolean = store.getLong(key(trackId)) != null

    fun setOffset(trackId: String, offsetMs: Long) {
        if (trackId.isBlank()) return
        store.putLong(key(trackId), offsetMs.coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS))
    }

    /** Forget the per-track value so the track follows the global default again. */
    fun clearOffset(trackId: String) = store.remove(key(trackId))

    /** For "reset app". */
    fun clearAll() = store.clear()

    private fun key(trackId: String) = "t_$trackId"

    companion object {
        const val MAX_OFFSET_MS = 10_000L
        private const val PREFS_NAME = "echo_lyrics_offsets"

        private val sharedBacking = object : LyricsKeyValueStore {
            @Volatile
            var delegate: LyricsKeyValueStore = InMemoryLyricsKeyValueStore()
            override fun getLong(key: String): Long? = delegate.getLong(key)
            override fun putLong(key: String, value: Long) = delegate.putLong(key, value)
            override fun remove(key: String) = delegate.remove(key)
            override fun clear() = delegate.clear()
        }

        private val instance: LyricsOffsetStore = LyricsOffsetStore(sharedBacking)

        /** Process-wide store. In-memory until [init] is called, then dynamically backed by SharedPreferences. */
        fun shared(): LyricsOffsetStore = instance

        /** Call once from Application.onCreate to persist offsets. */
        fun init(context: Context) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            sharedBacking.delegate = SharedPrefsLyricsKeyValueStore(prefs)
        }
    }
}

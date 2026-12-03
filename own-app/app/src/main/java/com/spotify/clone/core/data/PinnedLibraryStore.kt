package com.spotify.clone.core.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * SharedPreferences-backed store for pinned Library items (playlists, artists, albums, podcasts).
 */
object PinnedLibraryStore {
    private const val PREFS_NAME = "echo_pinned_library"
    private const val KEY_PINNED_IDS = "pinned_ids"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _pinnedIds = MutableStateFlow<Set<String>>(emptySet())
    val pinnedIds: StateFlow<Set<String>> = _pinnedIds.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs == null) {
            val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = p
            _pinnedIds.value = p.getStringSet(KEY_PINNED_IDS, emptySet())?.toSet() ?: emptySet()
        }
    }

    @Synchronized
    fun reload(context: Context) {
        val p = prefs ?: context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).also {
            prefs = it
        }
        _pinnedIds.value = p.getStringSet(KEY_PINNED_IDS, emptySet())?.toSet() ?: emptySet()
    }

    fun isPinned(id: String): Boolean = id in _pinnedIds.value

    @Synchronized
    fun togglePin(id: String): Boolean {
        val clean = id.trim()
        if (clean.isBlank()) return false
        val current = _pinnedIds.value
        val nowPinned = clean !in current
        val next = if (nowPinned) current + clean else current - clean
        _pinnedIds.value = next
        prefs?.edit()?.putStringSet(KEY_PINNED_IDS, next)?.apply()
        return nowPinned
    }

    @Synchronized
    fun setPinned(id: String, pinned: Boolean) {
        val clean = id.trim()
        if (clean.isBlank()) return
        val current = _pinnedIds.value
        val next = if (pinned) current + clean else current - clean
        if (next != current) {
            _pinnedIds.value = next
            prefs?.edit()?.putStringSet(KEY_PINNED_IDS, next)?.apply()
        }
    }

    @Synchronized
    fun clear() {
        _pinnedIds.value = emptySet()
        prefs?.edit()?.clear()?.apply()
    }

    fun artistPinKey(artistName: String): String =
        "artist:${artistName.trim().lowercase(Locale.ROOT)}"

    fun albumPinKey(albumId: String): String =
        "album:${albumId.trim()}"

    fun podcastPinKey(showId: String): String =
        "podcast:${showId.trim()}"
}

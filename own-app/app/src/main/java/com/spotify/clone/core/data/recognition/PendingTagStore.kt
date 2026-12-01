package com.spotify.clone.core.data.recognition

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

data class PendingTag(
    val tagId: String,
    val signatureUri: String,
    val sampleMs: Long,
    val audioSource: RecognitionAudioSource,
    val createdAtMs: Long
)

/**
 * Lightweight persisted queue of unsubmitted audio signatures (mirroring Shazam's offline
 * `ys8` collector + 24h `ExpiredUnsubmittedTagsCleanupWorker`). Allows users to retry
 * identification later when connectivity returns without re-recording the song.
 */
class PendingTagStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun enqueue(tag: PendingTag) {
        val current = getAllInternal().filterNot { it.tagId == tag.tagId }.toMutableList()
        current.add(0, tag)
        saveInternal(current.take(MAX_ITEMS))
    }

    @Synchronized
    fun getAll(): List<PendingTag> = getAllInternal()

    @Synchronized
    fun count(): Int = getAllInternal().size

    @Synchronized
    fun remove(tagId: String) {
        saveInternal(getAllInternal().filterNot { it.tagId == tagId })
    }

    @Synchronized
    fun clear() {
        prefs.edit().remove(KEY_ITEMS).apply()
    }

    private fun getAllInternal(): List<PendingTag> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyList()
        val now = System.currentTimeMillis()
        val all = deserialize(raw)
        val parsed = all.filter { now - it.createdAtMs <= TTL_MS }
        if (parsed.size != all.size) {
            saveInternal(parsed)
        }
        return parsed
    }

    private fun saveInternal(items: List<PendingTag>) {
        prefs.edit().putString(KEY_ITEMS, serialize(items)).apply()
    }

    companion object {
        private const val PREFS_NAME = "echo_pending_recognition_tags"
        private const val KEY_ITEMS = "items_v1"
        private const val MAX_ITEMS = 8
        private const val TTL_MS = 24L * 60L * 60L * 1000L

        internal fun serialize(items: List<PendingTag>): String {
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("tagId", item.tagId)
                        put("signatureUri", item.signatureUri)
                        put("sampleMs", item.sampleMs)
                        put("audioSource", item.audioSource.name)
                        put("createdAtMs", item.createdAtMs)
                    }
                )
            }
            return arr.toString()
        }

        internal fun deserialize(raw: String): List<PendingTag> {
            if (raw.isBlank()) return emptyList()
            val arr = try {
                JSONArray(raw)
            } catch (_: Exception) {
                return emptyList()
            }
            val result = ArrayList<PendingTag>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val tagId = obj.optString("tagId").trim()
                val uri = obj.optString("signatureUri").trim()
                val sampleMs = obj.optLong("sampleMs", 0L)
                val createdAtMs = obj.optLong("createdAtMs", 0L)
                val srcName = obj.optString("audioSource", RecognitionAudioSource.MICROPHONE.name)
                val source = RecognitionAudioSource.entries.firstOrNull { it.name == srcName }
                    ?: RecognitionAudioSource.MICROPHONE
                if (tagId.isNotBlank() && uri.startsWith(AudioSignature.DATA_URI_PREFIX) && sampleMs > 0L) {
                    result.add(PendingTag(tagId, uri, sampleMs, source, createdAtMs))
                }
            }
            return result
        }
    }
}

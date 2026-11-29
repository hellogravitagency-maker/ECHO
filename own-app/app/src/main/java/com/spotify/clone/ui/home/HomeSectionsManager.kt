package com.spotify.clone.ui.home

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class HomeSectionConfig(
    val id: String,
    val title: String,
    val subtitle: String,
    val isEnabled: Boolean = true
)

/**
 * Persists user-customized ordering and visibility of Home feed sections.
 */
object HomeSectionsManager {
    private const val PREFS_NAME = "echo_home_sections"
    private const val KEY_SECTIONS_JSON = "sections_order_json"

    val defaultSections: List<HomeSectionConfig> = listOf(
        HomeSectionConfig("quick_picks", "Jump Back In", "Your top playlists and Liked Songs"),
        HomeSectionConfig("made_for_you", "Made For You", "Discover Weekly, Release Radar, Daylist & Daily Mixes"),
        HomeSectionConfig("ai_dj", "AI DJ", "One-tap personal radio with voice host"),
        HomeSectionConfig("recents", "Recently Played", "Jump right back into recent songs"),
        HomeSectionConfig("podcasts", "Jump Back Into Podcasts", "Resume episodes and featured shows"),
        HomeSectionConfig("new_releases", "New Releases", "Fresh albums and singles for you"),
        HomeSectionConfig("top_charts", "Top Charts", "Popular tracks trending now"),
        HomeSectionConfig("favorite_artists", "Your Artists", "Artists you listen to most")
    )

    private var prefs: SharedPreferences? = null
    private val _sections = MutableStateFlow(defaultSections)
    val sections: StateFlow<List<HomeSectionConfig>> = _sections.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = p
        val raw = p.getString(KEY_SECTIONS_JSON, null)
        if (!raw.isNullOrBlank()) {
            _sections.value = parseSections(raw)
        }
    }

    fun moveSection(fromIndex: Int, toIndex: Int) {
        val current = _sections.value.toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
        val item = current.removeAt(fromIndex)
        current.add(toIndex, item)
        save(current)
    }

    fun toggleSectionVisibility(sectionId: String) {
        val current = _sections.value.map { section ->
            if (section.id == sectionId) section.copy(isEnabled = !section.isEnabled) else section
        }
        save(current)
    }

    fun resetToDefault() {
        save(defaultSections)
    }

    private fun save(list: List<HomeSectionConfig>) {
        _sections.value = list
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("isEnabled", s.isEnabled)
                }
            )
        }
        prefs?.edit()?.putString(KEY_SECTIONS_JSON, arr.toString())?.apply()
    }

    private fun parseSections(raw: String): List<HomeSectionConfig> {
        return runCatching {
            val byId = defaultSections.associateBy { it.id }
            val arr = JSONArray(raw)
            val parsed = mutableListOf<HomeSectionConfig>()
            val seen = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val base = byId[id] ?: continue
                if (seen.add(id)) {
                    parsed.add(base.copy(isEnabled = obj.optBoolean("isEnabled", true)))
                }
            }
            // Append any newly added default sections not yet in saved JSON
            defaultSections.forEach { def ->
                if (def.id !in seen) parsed.add(def)
            }
            if (parsed.isEmpty()) defaultSections else parsed
        }.getOrDefault(defaultSections)
    }
}

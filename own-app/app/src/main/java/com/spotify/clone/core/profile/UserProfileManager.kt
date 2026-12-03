package com.spotify.clone.core.profile

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import com.spotify.clone.core.telemetry.EchoTelemetryManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PrismAvatarOption(
    val id: String,
    val label: String,
    val startColor: Color,
    val endColor: Color
) {
    PRISM("prism_aurora", "Black", Color(0xFF000000), Color(0xFF000000)),
    TWILIGHT("prism_twilight", "Obsidian", Color(0xFF1C1C1E), Color(0xFF1C1C1E)),
    LAVENDER("prism_lavender", "Charcoal", Color(0xFF3A3A3C), Color(0xFF3A3A3C)),
    SKY("prism_sky", "Slate", Color(0xFF636366), Color(0xFF636366)),
    AQUA("prism_aqua", "Silver", Color(0xFFD1D1D6), Color(0xFFD1D1D6)),
    ROSE("prism_rose", "White", Color(0xFFFFFFFF), Color(0xFFFFFFFF));

    companion object {
        fun fromId(id: String?): PrismAvatarOption =
            entries.find { it.id == id } ?: PRISM
    }
}

object UserProfileManager {
    private const val PREFS_NAME = "echo_user_profile"
    private const val KEY_USER_NAME = "profile_user_name"
    private const val KEY_AVATAR_ID = "profile_avatar_id"
    private const val KEY_ONBOARDING_DONE = "onboarding_completed"
    private const val KEY_LANGUAGES = "preferred_languages"
    private const val KEY_GENRES = "preferred_genres"
    private const val KEY_MOODS = "preferred_moods"
    private const val KEY_ARTISTS = "favorite_artists"
    private const val KEY_SONGS = "favorite_songs"
    private const val DEFAULT_FALLBACK = "Listener"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _userName = MutableStateFlow(DEFAULT_FALLBACK)
    val userName: StateFlow<String> = _userName.asStateFlow()

    private val _avatarId = MutableStateFlow(PrismAvatarOption.PRISM.id)
    val avatarId: StateFlow<String> = _avatarId.asStateFlow()

    private val _hasCompletedOnboarding = MutableStateFlow(false)
    val hasCompletedOnboarding: StateFlow<Boolean> = _hasCompletedOnboarding.asStateFlow()

    private val _preferredLanguages = MutableStateFlow<Set<String>>(emptySet())
    val preferredLanguages: StateFlow<Set<String>> = _preferredLanguages.asStateFlow()

    private val _preferredGenres = MutableStateFlow<Set<String>>(emptySet())
    val preferredGenres: StateFlow<Set<String>> = _preferredGenres.asStateFlow()

    private val _preferredMoods = MutableStateFlow<Set<String>>(emptySet())
    val preferredMoods: StateFlow<Set<String>> = _preferredMoods.asStateFlow()

    private val _favoriteArtists = MutableStateFlow<Set<String>>(emptySet())
    val favoriteArtists: StateFlow<Set<String>> = _favoriteArtists.asStateFlow()

    private val _favoriteSongIds = MutableStateFlow<Set<String>>(emptySet())
    val favoriteSongIds: StateFlow<Set<String>> = _favoriteSongIds.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            loadFromPrefs()
        }
    }

    @Synchronized
    fun reload(context: Context? = null) {
        if (prefs == null && context != null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        loadFromPrefs()
    }

    private fun loadFromPrefs() {
        val p = prefs ?: return
        val savedName = p.getString(KEY_USER_NAME, "")?.trim().orEmpty()
        _userName.value = savedName.ifBlank { DEFAULT_FALLBACK }
        _avatarId.value = p.getString(KEY_AVATAR_ID, PrismAvatarOption.PRISM.id) ?: PrismAvatarOption.PRISM.id
        _hasCompletedOnboarding.value = p.getBoolean(KEY_ONBOARDING_DONE, false)
        _preferredLanguages.value = p.getStringSet(KEY_LANGUAGES, emptySet())?.toSet() ?: emptySet()
        _preferredGenres.value = p.getStringSet(KEY_GENRES, emptySet())?.toSet() ?: emptySet()
        _preferredMoods.value = p.getStringSet(KEY_MOODS, emptySet())?.toSet() ?: emptySet()
        _favoriteArtists.value = p.getStringSet(KEY_ARTISTS, emptySet())?.toSet() ?: emptySet()
        _favoriteSongIds.value = p.getStringSet(KEY_SONGS, emptySet())?.toSet() ?: emptySet()
    }

    @Synchronized
    fun resetForAppReset() {
        _userName.value = DEFAULT_FALLBACK
        _avatarId.value = PrismAvatarOption.PRISM.id
        _hasCompletedOnboarding.value = false
        _preferredLanguages.value = emptySet()
        _preferredGenres.value = emptySet()
        _preferredMoods.value = emptySet()
        _favoriteArtists.value = emptySet()
        _favoriteSongIds.value = emptySet()
        prefs?.edit()?.clear()?.apply()
    }

    fun setUserName(name: String) {
        val finalName = name.trim().ifBlank { DEFAULT_FALLBACK }
        _userName.value = finalName
        prefs?.edit()?.putString(KEY_USER_NAME, finalName)?.apply()
        EchoTelemetryManager.getInstanceIfInitialized()?.onProfileUpdated()
    }

    fun setAvatarId(id: String) {
        _avatarId.value = id
        prefs?.edit()?.putString(KEY_AVATAR_ID, id)?.apply()
    }

    @JvmOverloads
    fun completeOnboarding(
        name: String,
        avatarId: String,
        languages: Set<String>,
        genreIds: Set<String>,
        artists: Set<String>,
        songs: Set<String> = emptySet(),
        moodIds: Set<String> = emptySet()
    ) {
        val finalName = name.trim().ifBlank { DEFAULT_FALLBACK }
        val cleanLangs = languages.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        val cleanGenres = genreIds.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        val cleanMoods = moodIds.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        val cleanArtists = artists.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        val cleanSongs = songs.map { it.trim() }.filter { it.isNotBlank() }.toSet()

        _userName.value = finalName
        _avatarId.value = avatarId
        _preferredLanguages.value = cleanLangs
        _preferredGenres.value = cleanGenres
        _preferredMoods.value = cleanMoods
        _favoriteArtists.value = cleanArtists
        _favoriteSongIds.value = cleanSongs
        _hasCompletedOnboarding.value = true

        prefs?.edit()
            ?.putString(KEY_USER_NAME, finalName)
            ?.putString(KEY_AVATAR_ID, avatarId)
            ?.putBoolean(KEY_ONBOARDING_DONE, true)
            ?.putStringSet(KEY_LANGUAGES, cleanLangs)
            ?.putStringSet(KEY_GENRES, cleanGenres)
            ?.putStringSet(KEY_MOODS, cleanMoods)
            ?.putStringSet(KEY_ARTISTS, cleanArtists)
            ?.putStringSet(KEY_SONGS, cleanSongs)
            ?.apply()
        EchoTelemetryManager.getInstanceIfInitialized()?.onProfileUpdated()
    }

    fun setPreferredMoods(moodIds: Set<String>) {
        val clean = moodIds.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        _preferredMoods.value = clean
        prefs?.edit()?.putStringSet(KEY_MOODS, clean)?.apply()
    }

    fun resetOnboarding() {
        _hasCompletedOnboarding.value = false
        prefs?.edit()?.putBoolean(KEY_ONBOARDING_DONE, false)?.apply()
    }

    fun isFavoriteArtist(artistName: String): Boolean {
        val clean = artistName.trim()
        if (clean.isBlank()) return false
        return _favoriteArtists.value.any { it.equals(clean, ignoreCase = true) }
    }

    @Synchronized
    fun toggleFavoriteArtist(artistName: String): Boolean {
        val clean = artistName.trim()
        if (clean.isBlank()) return false
        val current = _favoriteArtists.value
        val existing = current.firstOrNull { it.equals(clean, ignoreCase = true) }
        val updated = if (existing != null) current - existing else current + clean
        _favoriteArtists.value = updated
        prefs?.edit()?.putStringSet(KEY_ARTISTS, updated)?.apply()
        return existing == null
    }

    fun getDisplayName(): String = _userName.value.ifBlank { DEFAULT_FALLBACK }
}

package com.spotify.clone.core.settings

import android.content.Context
import android.content.SharedPreferences
import com.spotify.clone.core.lyrics.LyricsTranslationService
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.player.AudioCacheManager
import com.spotify.clone.core.telemetry.EchoTelemetryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class NavBarStyle(val id: String) {
    LIQUID_PILL("liquid_pill"),
    MATERIAL_DOCK("material_dock"),
    HIDDEN("hidden");

    companion object {
        fun fromId(id: String?): NavBarStyle =
            entries.find { it.id == id } ?: LIQUID_PILL
    }
}

/**
 * Persisted audio, playback, lyrics and navigation preferences for ECHO.
 *
 * Theme prefs (accent, dark mode, transparency, haptics) live in `ThemeManager`, which runs the v1 to v2
 * migration of the removed tinted-theme, AMOLED, monochrome and liquid-glass keys. The nav-bar style and
 * collapsing-nav prefs below are kept unchanged on purpose.
 */
object SettingsManager {
    private const val PREFS_NAME = "echo_app_settings"

    private const val KEY_AUDIO_NORMALIZATION = "audio_normalization"
    private const val KEY_PLAYBACK_SPEED = "playback_speed"
    private const val KEY_SMART_RADIO = "smart_radio_enabled"
    private const val KEY_GENRE_LOCK = "genre_lock_id"
    private const val KEY_AUTO_MATCH_GENRE = "auto_match_genre"
    private const val KEY_CROSSFADE_SECONDS = "crossfade_seconds"
    private const val KEY_AUTO_GENRE_EQ = "auto_genre_eq"
    private const val KEY_LYRICS_SIZE_TIER = "lyrics_size_tier"
    private const val KEY_LYRICS_OFFSET_MS = "lyrics_offset_ms"
    private const val KEY_LYRICS_USE_ROMANIZED = "lyrics_use_romanized"
    private const val KEY_NAV_BAR_STYLE = "nav_bar_style"
    private const val KEY_COLLAPSING_NAV_BAR = "collapsing_nav_bar"
    private const val KEY_LYRICS_ONLINE_TRANSLATION = "lyrics_online_translation"
    private const val KEY_AUDIO_STREAM_QUALITY = "audio_stream_quality"
    private const val KEY_NOTIFICATIONS_ENABLED = "notifications_enabled"
    private const val KEY_NOTIF_PLAYBACK = "notif_playback_enabled"
    private const val KEY_NOTIF_JAM = "notif_jam_enabled"
    private const val KEY_NOTIF_RECOGNITION = "notif_recognition_enabled"
    private const val KEY_NOTIF_DOWNLOADS = "notif_downloads_enabled"
    private const val KEY_NOTIF_DISCOVER = "notif_discover_enabled"
    private const val KEY_NOTIF_SOCIAL = "notif_social_enabled"
    private const val KEY_TELEMETRY_ENABLED = "telemetry_enabled"

    enum class AudioStreamQuality(
        val id: String,
        val label: String,
        val subtitle: String,
        val saavnBitrate: String
    ) {
        MAX_STUDIO("max_studio", "Max (320 kbps)", "Highest fidelity studio master stream", "320"),
        BALANCED("balanced", "Balanced (160 kbps)", "Good clarity, moderate data usage", "160"),
        DATA_SAVER("data_saver", "Data Saver (96 kbps)", "Lower bandwidth streaming", "96");

        companion object {
            fun fromId(id: String?): AudioStreamQuality =
                entries.firstOrNull { it.id == id } ?: MAX_STUDIO
        }
    }

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _audioNormalization = MutableStateFlow(true)
    val audioNormalization: StateFlow<Boolean> = _audioNormalization.asStateFlow()

    private val _audioStreamQuality = MutableStateFlow(AudioStreamQuality.MAX_STUDIO)
    val audioStreamQuality: StateFlow<AudioStreamQuality> = _audioStreamQuality.asStateFlow()

    val preferredSaavnBitrate: String
        get() = _audioStreamQuality.value.saavnBitrate

    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val _smartRadioEnabled = MutableStateFlow(true)
    val smartRadioEnabled: StateFlow<Boolean> = _smartRadioEnabled.asStateFlow()

    private val _selectedGenreLock = MutableStateFlow(MusicGenre.ALL)
    val selectedGenreLock: StateFlow<MusicGenre> = _selectedGenreLock.asStateFlow()

    private val _autoMatchGenre = MutableStateFlow(true)
    val autoMatchGenre: StateFlow<Boolean> = _autoMatchGenre.asStateFlow()

    private val _crossfadeSeconds = MutableStateFlow(0)
    val crossfadeSeconds: StateFlow<Int> = _crossfadeSeconds.asStateFlow()

    private val _autoGenreEq = MutableStateFlow(false)
    val autoGenreEq: StateFlow<Boolean> = _autoGenreEq.asStateFlow()

    private val _cachedSizeBytes = MutableStateFlow(0L)
    val cachedSizeBytes: StateFlow<Long> = _cachedSizeBytes.asStateFlow()

    private val _eqUpdateSignal = MutableStateFlow(0L)
    val eqUpdateSignal: StateFlow<Long> = _eqUpdateSignal.asStateFlow()

    private val _lyricsSizeTier = MutableStateFlow("STANDARD")
    val lyricsSizeTier: StateFlow<String> = _lyricsSizeTier.asStateFlow()

    private val _lyricsOffsetMs = MutableStateFlow(0L)
    val lyricsOffsetMs: StateFlow<Long> = _lyricsOffsetMs.asStateFlow()

    private val _lyricsUseRomanized = MutableStateFlow(true)
    val lyricsUseRomanized: StateFlow<Boolean> = _lyricsUseRomanized.asStateFlow()

    private val _navBarStyle = MutableStateFlow(NavBarStyle.LIQUID_PILL)
    val navBarStyle: StateFlow<NavBarStyle> = _navBarStyle.asStateFlow()

    private val _collapsingNavBar = MutableStateFlow(false)
    val collapsingNavBar: StateFlow<Boolean> = _collapsingNavBar.asStateFlow()

    private val _lyricsOnlineTranslation = MutableStateFlow(false)
    /** Consent to send lyric text to an online translator. Off until the user opts in. */
    val lyricsOnlineTranslation: StateFlow<Boolean> = _lyricsOnlineTranslation.asStateFlow()

    private val _notificationsEnabled = MutableStateFlow(true)
    val notificationsEnabled: StateFlow<Boolean> = _notificationsEnabled.asStateFlow()

    private val _notifPlaybackEnabled = MutableStateFlow(true)
    val notifPlaybackEnabled: StateFlow<Boolean> = _notifPlaybackEnabled.asStateFlow()

    private val _notifJamEnabled = MutableStateFlow(true)
    val notifJamEnabled: StateFlow<Boolean> = _notifJamEnabled.asStateFlow()

    private val _notifRecognitionEnabled = MutableStateFlow(true)
    val notifRecognitionEnabled: StateFlow<Boolean> = _notifRecognitionEnabled.asStateFlow()

    private val _notifDownloadsEnabled = MutableStateFlow(true)
    val notifDownloadsEnabled: StateFlow<Boolean> = _notifDownloadsEnabled.asStateFlow()

    private val _notifDiscoverEnabled = MutableStateFlow(true)
    val notifDiscoverEnabled: StateFlow<Boolean> = _notifDiscoverEnabled.asStateFlow()

    private val _notifSocialEnabled = MutableStateFlow(true)
    val notifSocialEnabled: StateFlow<Boolean> = _notifSocialEnabled.asStateFlow()

    private val _telemetryEnabled = MutableStateFlow(true)
    val telemetryEnabled: StateFlow<Boolean> = _telemetryEnabled.asStateFlow()

    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @Synchronized
    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            loadPreferences()
            refreshCacheSize(context)
        }
    }

    @Synchronized
    fun reload() {
        loadPreferences()
    }

    private fun loadPreferences() {
        prefs?.let { p ->
            _audioNormalization.value = p.getBoolean(KEY_AUDIO_NORMALIZATION, true)
            _playbackSpeed.value = p.getFloat(KEY_PLAYBACK_SPEED, 1.0f).coerceIn(0.5f, 2.0f)
            _smartRadioEnabled.value = p.getBoolean(KEY_SMART_RADIO, true)
            _selectedGenreLock.value = MusicGenre.fromId(p.getString(KEY_GENRE_LOCK, MusicGenre.ALL.id))
            _autoMatchGenre.value = p.getBoolean(KEY_AUTO_MATCH_GENRE, true)
            _crossfadeSeconds.value = p.getInt(KEY_CROSSFADE_SECONDS, 0).coerceIn(0, 12)
            _autoGenreEq.value = p.getBoolean(KEY_AUTO_GENRE_EQ, false)
            _lyricsSizeTier.value = p.getString(KEY_LYRICS_SIZE_TIER, "STANDARD") ?: "STANDARD"
            _lyricsOffsetMs.value = p.getLong(KEY_LYRICS_OFFSET_MS, 0L).coerceIn(-10_000L, 10_000L)
            _lyricsUseRomanized.value = p.getBoolean(KEY_LYRICS_USE_ROMANIZED, true)
            _navBarStyle.value = NavBarStyle.fromId(p.getString(KEY_NAV_BAR_STYLE, NavBarStyle.LIQUID_PILL.id))
            _collapsingNavBar.value = p.getBoolean(KEY_COLLAPSING_NAV_BAR, false)
            _lyricsOnlineTranslation.value = p.getBoolean(KEY_LYRICS_ONLINE_TRANSLATION, false)
            _audioStreamQuality.value = AudioStreamQuality.fromId(
                p.getString(KEY_AUDIO_STREAM_QUALITY, AudioStreamQuality.MAX_STUDIO.id)
            )
            _notificationsEnabled.value = p.getBoolean(KEY_NOTIFICATIONS_ENABLED, true)
            _notifPlaybackEnabled.value = p.getBoolean(KEY_NOTIF_PLAYBACK, true)
            _notifJamEnabled.value = p.getBoolean(KEY_NOTIF_JAM, true)
            _notifRecognitionEnabled.value = p.getBoolean(KEY_NOTIF_RECOGNITION, true)
            _notifDownloadsEnabled.value = p.getBoolean(KEY_NOTIF_DOWNLOADS, true)
            _notifDiscoverEnabled.value = p.getBoolean(KEY_NOTIF_DISCOVER, true)
            _notifSocialEnabled.value = p.getBoolean(KEY_NOTIF_SOCIAL, true)
            _telemetryEnabled.value = p.getBoolean(KEY_TELEMETRY_ENABLED, true)
            LyricsTranslationService.onlineTranslationEnabled = _lyricsOnlineTranslation.value
        }
    }

    fun setAudioNormalization(value: Boolean) {
        _audioNormalization.value = value
        prefs?.edit()?.putBoolean(KEY_AUDIO_NORMALIZATION, value)?.apply()
    }

    fun setAudioStreamQuality(quality: AudioStreamQuality) {
        _audioStreamQuality.value = quality
        prefs?.edit()?.putString(KEY_AUDIO_STREAM_QUALITY, quality.id)?.apply()
    }

    fun setPlaybackSpeed(value: Float) {
        val clamped = value.coerceIn(0.5f, 2.0f)
        _playbackSpeed.value = clamped
        prefs?.edit()?.putFloat(KEY_PLAYBACK_SPEED, clamped)?.apply()
    }

    fun setSmartRadioEnabled(value: Boolean) {
        _smartRadioEnabled.value = value
        prefs?.edit()?.putBoolean(KEY_SMART_RADIO, value)?.apply()
    }

    fun setGenreLock(genre: MusicGenre) {
        _selectedGenreLock.value = genre
        prefs?.edit()?.putString(KEY_GENRE_LOCK, genre.id)?.apply()
    }

    fun setAutoMatchGenre(enabled: Boolean) {
        _autoMatchGenre.value = enabled
        prefs?.edit()?.putBoolean(KEY_AUTO_MATCH_GENRE, enabled)?.apply()
    }

    fun setCrossfadeSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 12)
        _crossfadeSeconds.value = clamped
        prefs?.edit()?.putInt(KEY_CROSSFADE_SECONDS, clamped)?.apply()
    }

    fun setAutoGenreEq(enabled: Boolean) {
        _autoGenreEq.value = enabled
        prefs?.edit()?.putBoolean(KEY_AUTO_GENRE_EQ, enabled)?.apply()
        notifyEqualizerChanged()
    }

    fun setLyricsSizeTier(tierName: String) {
        _lyricsSizeTier.value = tierName
        prefs?.edit()?.putString(KEY_LYRICS_SIZE_TIER, tierName)?.apply()
    }

    fun setLyricsOffsetMs(offsetMs: Long) {
        val clamped = offsetMs.coerceIn(-10_000L, 10_000L)
        _lyricsOffsetMs.value = clamped
        prefs?.edit()?.putLong(KEY_LYRICS_OFFSET_MS, clamped)?.apply()
    }

    fun setLyricsUseRomanized(useRomanized: Boolean) {
        _lyricsUseRomanized.value = useRomanized
        prefs?.edit()?.putBoolean(KEY_LYRICS_USE_ROMANIZED, useRomanized)?.apply()
    }

    fun setNavBarStyle(style: NavBarStyle) {
        _navBarStyle.value = style
        prefs?.edit()?.putString(KEY_NAV_BAR_STYLE, style.id)?.apply()
    }

    fun setCollapsingNavBar(enabled: Boolean) {
        _collapsingNavBar.value = enabled
        prefs?.edit()?.putBoolean(KEY_COLLAPSING_NAV_BAR, enabled)?.apply()
    }

    fun setLyricsOnlineTranslation(enabled: Boolean) {
        _lyricsOnlineTranslation.value = enabled
        LyricsTranslationService.onlineTranslationEnabled = enabled
        prefs?.edit()?.putBoolean(KEY_LYRICS_ONLINE_TRANSLATION, enabled)?.apply()
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        _notificationsEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_NOTIFICATIONS_ENABLED, enabled)?.apply()
    }

    fun setNotifPlaybackEnabled(enabled: Boolean) {
        _notifPlaybackEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_NOTIF_PLAYBACK, enabled)?.apply()
    }

    fun setNotifJamEnabled(enabled: Boolean) {
        _notifJamEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_NOTIF_JAM, enabled)?.apply()
    }

    fun setNotifRecognitionEnabled(enabled: Boolean) {
        _notifRecognitionEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_NOTIF_RECOGNITION, enabled)?.apply()
    }

    fun setNotifDownloadsEnabled(enabled: Boolean) {
        _notifDownloadsEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_NOTIF_DOWNLOADS, enabled)?.apply()
    }

    fun setNotifDiscoverEnabled(enabled: Boolean) {
        _notifDiscoverEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_NOTIF_DISCOVER, enabled)?.apply()
    }

    fun setNotifSocialEnabled(enabled: Boolean) {
        _notifSocialEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_NOTIF_SOCIAL, enabled)?.apply()
    }

    fun setTelemetryEnabled(enabled: Boolean) {
        _telemetryEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_TELEMETRY_ENABLED, enabled)?.apply()
        EchoTelemetryManager.getInstanceIfInitialized()?.onOptOutToggled(enabled)
    }

    fun notifyEqualizerChanged() {
        _eqUpdateSignal.value = System.currentTimeMillis()
    }

    fun refreshCacheSize(context: Context) {
        val appContext = context.applicationContext
        ioScope.launch {
            _cachedSizeBytes.value = AudioCacheManager.getCacheSizeBytes(appContext)
        }
    }

    fun clearCache(context: Context) {
        val appContext = context.applicationContext
        ioScope.launch {
            AudioCacheManager.clearCache(appContext)
            _cachedSizeBytes.value = 0L
        }
    }

    fun resetDefaults() {
        setAudioNormalization(true)
        setAudioStreamQuality(AudioStreamQuality.MAX_STUDIO)
        setPlaybackSpeed(1.0f)
        setSmartRadioEnabled(true)
        setGenreLock(MusicGenre.ALL)
        setAutoMatchGenre(true)
        setCrossfadeSeconds(0)
        setAutoGenreEq(false)
        setLyricsSizeTier("STANDARD")
        setLyricsOffsetMs(0L)
        setLyricsUseRomanized(true)
        setNavBarStyle(NavBarStyle.LIQUID_PILL)
        setCollapsingNavBar(false)
        setLyricsOnlineTranslation(false)
        setNotificationsEnabled(true)
        setNotifPlaybackEnabled(true)
        setNotifJamEnabled(true)
        setNotifRecognitionEnabled(true)
        setNotifDownloadsEnabled(true)
        setNotifDiscoverEnabled(true)
        setNotifSocialEnabled(true)
        setTelemetryEnabled(true)
    }
}

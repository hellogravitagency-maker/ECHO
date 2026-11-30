package com.spotify.clone.ui.player

import android.content.Context
import android.content.SharedPreferences
import com.spotify.clone.core.lyrics.LyricsTargetLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SeekbarStyle(val displayName: String) {
    FLAT("Flat"),
    WAVEFORM("Waveform")
}

enum class LyricsVisualStyle(val displayName: String) {
    DEFAULT("Default"),
    FLOW("Flow"),
    HALO("Halo")
}

/**
 * Shared preferences for Player Chrome visual enhancements (Canvas, Seekbar style,
 * Living background, Lyrics visual style, Karaoke word-sync, and Translation target language).
 */
object PlayerChromePreferences {

    private const val PREFS_NAME = "echo_player_chrome_prefs"
    private const val KEY_CANVAS_ENABLED = "canvas_enabled"
    private const val KEY_CANVAS_CELLULAR = "canvas_allow_cellular"
    private const val KEY_SEEKBAR_STYLE = "seekbar_style"
    private const val KEY_LYRICS_STYLE = "lyrics_visual_style"
    private const val KEY_KARAOKE_ENABLED = "lyrics_karaoke_enabled"
    private const val KEY_TRANSLATION_LANG = "lyrics_translation_lang"
    private const val KEY_LIVING_BACKGROUND = "np_living_background"

    private var prefs: SharedPreferences? = null

    private val _canvasEnabled = MutableStateFlow(true)
    val canvasEnabled: StateFlow<Boolean> = _canvasEnabled.asStateFlow()

    private val _canvasAllowCellular = MutableStateFlow(false)
    val canvasAllowCellular: StateFlow<Boolean> = _canvasAllowCellular.asStateFlow()

    private val _seekbarStyle = MutableStateFlow(SeekbarStyle.FLAT)
    val seekbarStyle: StateFlow<SeekbarStyle> = _seekbarStyle.asStateFlow()

    private val _lyricsVisualStyle = MutableStateFlow(LyricsVisualStyle.DEFAULT)
    val lyricsVisualStyle: StateFlow<LyricsVisualStyle> = _lyricsVisualStyle.asStateFlow()

    private val _karaokeEnabled = MutableStateFlow(true)
    val karaokeEnabled: StateFlow<Boolean> = _karaokeEnabled.asStateFlow()

    private val _translationLanguage = MutableStateFlow<LyricsTargetLanguage?>(null)
    val translationLanguage: StateFlow<LyricsTargetLanguage?> = _translationLanguage.asStateFlow()

    private val _livingBackground = MutableStateFlow(false)

    /** Animated Now Playing backdrop. Off by default; the static gradient is the default look. */
    val livingBackground: StateFlow<Boolean> = _livingBackground.asStateFlow()

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs?.let { p ->
                _canvasEnabled.value = p.getBoolean(KEY_CANVAS_ENABLED, true)
                _canvasAllowCellular.value = p.getBoolean(KEY_CANVAS_CELLULAR, false)
                _seekbarStyle.value = SeekbarStyle.entries.find {
                    it.name == p.getString(KEY_SEEKBAR_STYLE, SeekbarStyle.FLAT.name)
                } ?: SeekbarStyle.FLAT
                _lyricsVisualStyle.value = LyricsVisualStyle.entries.find {
                    it.name == p.getString(KEY_LYRICS_STYLE, LyricsVisualStyle.DEFAULT.name)
                } ?: LyricsVisualStyle.DEFAULT
                _karaokeEnabled.value = p.getBoolean(KEY_KARAOKE_ENABLED, true)
                _livingBackground.value = p.getBoolean(KEY_LIVING_BACKGROUND, false)
                val langCode = p.getString(KEY_TRANSLATION_LANG, null)
                _translationLanguage.value = LyricsTargetLanguage.entries.find { it.code == langCode }
            }
        }
    }

    fun setCanvasEnabled(enabled: Boolean) {
        _canvasEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_CANVAS_ENABLED, enabled)?.apply()
    }

    fun setCanvasAllowCellular(allow: Boolean) {
        _canvasAllowCellular.value = allow
        prefs?.edit()?.putBoolean(KEY_CANVAS_CELLULAR, allow)?.apply()
    }

    fun setSeekbarStyle(style: SeekbarStyle) {
        _seekbarStyle.value = style
        prefs?.edit()?.putString(KEY_SEEKBAR_STYLE, style.name)?.apply()
    }

    fun cycleSeekbarStyle(): SeekbarStyle {
        val next = SeekbarStyle.entries[(_seekbarStyle.value.ordinal + 1) % SeekbarStyle.entries.size]
        setSeekbarStyle(next)
        return next
    }

    fun setLyricsVisualStyle(style: LyricsVisualStyle) {
        _lyricsVisualStyle.value = style
        prefs?.edit()?.putString(KEY_LYRICS_STYLE, style.name)?.apply()
    }

    fun cycleLyricsVisualStyle(): LyricsVisualStyle {
        val next = LyricsVisualStyle.entries[(_lyricsVisualStyle.value.ordinal + 1) % LyricsVisualStyle.entries.size]
        setLyricsVisualStyle(next)
        return next
    }

    fun setLivingBackground(enabled: Boolean) {
        _livingBackground.value = enabled
        prefs?.edit()?.putBoolean(KEY_LIVING_BACKGROUND, enabled)?.apply()
    }

    fun setKaraokeEnabled(enabled: Boolean) {
        _karaokeEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_KARAOKE_ENABLED, enabled)?.apply()
    }

    fun setTranslationLanguage(language: LyricsTargetLanguage?) {
        _translationLanguage.value = language
        prefs?.edit()?.putString(KEY_TRANSLATION_LANG, language?.code)?.apply()
    }
}

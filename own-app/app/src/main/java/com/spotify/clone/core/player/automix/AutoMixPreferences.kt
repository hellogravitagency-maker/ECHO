package com.spotify.clone.core.player.automix

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AutoMixMode {
    OFF,
    SMART_CROSSFADE,
    BEATMATCH_HARMONIC
}

/**
 * Persisted preferences for Echo's AutoMix DJ transition engine.
 */
object AutoMixPreferences {

    private const val PREFS_NAME = "echo_automix_prefs"
    private const val KEY_ENABLED = "automix_enabled"
    private const val KEY_MODE = "automix_mode"
    private const val KEY_MAX_DURATION_SEC = "automix_max_duration_sec"
    private const val KEY_HARMONIC_MATCH = "automix_harmonic_match"
    private const val KEY_ENERGY_MATCH = "automix_energy_match"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _mode = MutableStateFlow(AutoMixMode.BEATMATCH_HARMONIC)
    val mode: StateFlow<AutoMixMode> = _mode.asStateFlow()

    private val _maxTransitionSeconds = MutableStateFlow(10)
    val maxTransitionSeconds: StateFlow<Int> = _maxTransitionSeconds.asStateFlow()

    private val _harmonicMatchingEnabled = MutableStateFlow(true)
    val harmonicMatchingEnabled: StateFlow<Boolean> = _harmonicMatchingEnabled.asStateFlow()

    private val _energyMatchingEnabled = MutableStateFlow(true)
    val energyMatchingEnabled: StateFlow<Boolean> = _energyMatchingEnabled.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs?.let { p ->
                _enabled.value = p.getBoolean(KEY_ENABLED, false)
                val modeName = p.getString(KEY_MODE, AutoMixMode.BEATMATCH_HARMONIC.name)
                _mode.value = AutoMixMode.entries.find { it.name == modeName }
                    ?: AutoMixMode.BEATMATCH_HARMONIC
                _maxTransitionSeconds.value = p.getInt(KEY_MAX_DURATION_SEC, 10).coerceIn(4, 16)
                _harmonicMatchingEnabled.value = p.getBoolean(KEY_HARMONIC_MATCH, true)
                _energyMatchingEnabled.value = p.getBoolean(KEY_ENERGY_MATCH, true)
            }
        }
    }

    fun setEnabled(value: Boolean) {
        _enabled.value = value
        prefs?.edit()?.putBoolean(KEY_ENABLED, value)?.apply()
    }

    fun setMode(value: AutoMixMode) {
        _mode.value = value
        prefs?.edit()?.putString(KEY_MODE, value.name)?.apply()
    }

    fun setMaxTransitionSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(4, 16)
        _maxTransitionSeconds.value = clamped
        prefs?.edit()?.putInt(KEY_MAX_DURATION_SEC, clamped)?.apply()
    }

    fun setHarmonicMatchingEnabled(value: Boolean) {
        _harmonicMatchingEnabled.value = value
        prefs?.edit()?.putBoolean(KEY_HARMONIC_MATCH, value)?.apply()
    }

    fun setEnergyMatchingEnabled(value: Boolean) {
        _energyMatchingEnabled.value = value
        prefs?.edit()?.putBoolean(KEY_ENERGY_MATCH, value)?.apply()
    }
}

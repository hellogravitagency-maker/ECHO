package com.spotify.clone.core.player.dsp

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * SharedPreferences wrapper ("echo_dsp_prefs") for Echo's advanced DSP engine.
 */
object DspPreferences {
    private const val PREFS_NAME = "echo_dsp_prefs"

    private const val KEY_GRAPHIC_EQ_ENABLED = "graphic_eq_enabled"
    private const val KEY_GRAPHIC_EQ_PRESET = "graphic_eq_preset"
    private const val KEY_GRAPHIC_BAND_PREFIX = "graphic_band_"

    private const val KEY_PARAMETRIC_EQ_ENABLED = "parametric_eq_enabled"
    private const val KEY_PARAMETRIC_PREAMP_DB = "parametric_preamp_db"
    private const val KEY_PARAMETRIC_BANDS_JSON = "parametric_bands_json"

    private const val KEY_AUTO_EQ_ENABLED = "auto_eq_enabled"
    private const val KEY_AUTO_EQ_CUSTOM_PROFILES_JSON = "auto_eq_custom_profiles_json"
    private const val KEY_AUTO_EQ_DEVICE_MAP_PREFIX = "auto_eq_device_map_"

    private const val KEY_CLARITY_ENABLED = "clarity_enabled"
    private const val KEY_CLARITY_PRESET = "clarity_preset"
    private const val KEY_CLARITY_WET_DRY = "clarity_wet_dry"

    private const val KEY_LOUDNESS_MODE = "loudness_mode"
    private const val KEY_LOUDNESS_PREAMP_DB = "loudness_preamp_db"
    private const val KEY_LOUDNESS_TARGET_LUFS = "loudness_target_lufs"
    private const val KEY_KARAOKE_VOCAL_VOLUME = "karaoke_vocal_volume"

    const val GRAPHIC_BAND_COUNT = 15

    private var prefs: SharedPreferences? = null

    private val _graphicEqEnabled = MutableStateFlow(false)
    val graphicEqEnabled: StateFlow<Boolean> = _graphicEqEnabled.asStateFlow()

    private val _graphicEqPreset = MutableStateFlow("Flat")
    val graphicEqPreset: StateFlow<String> = _graphicEqPreset.asStateFlow()

    private val _graphicEqBands = MutableStateFlow(FloatArray(GRAPHIC_BAND_COUNT))
    val graphicEqBands: StateFlow<FloatArray> = _graphicEqBands.asStateFlow()

    private val _parametricEqEnabled = MutableStateFlow(false)
    val parametricEqEnabled: StateFlow<Boolean> = _parametricEqEnabled.asStateFlow()

    private val _parametricPreampDb = MutableStateFlow(0f)
    val parametricPreampDb: StateFlow<Float> = _parametricPreampDb.asStateFlow()

    private val _autoEqEnabled = MutableStateFlow(false)
    val autoEqEnabled: StateFlow<Boolean> = _autoEqEnabled.asStateFlow()

    private val _clarityEnabled = MutableStateFlow(false)
    val clarityEnabled: StateFlow<Boolean> = _clarityEnabled.asStateFlow()

    private val _clarityPreset = MutableStateFlow("REFERENCE")
    val clarityPreset: StateFlow<String> = _clarityPreset.asStateFlow()

    private val _clarityWetDry = MutableStateFlow(0.65f)
    val clarityWetDry: StateFlow<Float> = _clarityWetDry.asStateFlow()

    private val _loudnessMode = MutableStateFlow("TRACK")
    val loudnessMode: StateFlow<String> = _loudnessMode.asStateFlow()

    private val _loudnessPreampDb = MutableStateFlow(0f)
    val loudnessPreampDb: StateFlow<Float> = _loudnessPreampDb.asStateFlow()

    private val _loudnessTargetLufs = MutableStateFlow(-11f)
    val loudnessTargetLufs: StateFlow<Float> = _loudnessTargetLufs.asStateFlow()

    private val _karaokeVocalVolume = MutableStateFlow(1.0f)
    val karaokeVocalVolume: StateFlow<Float> = _karaokeVocalVolume.asStateFlow()

    private val _dspUpdateSignal = MutableStateFlow(0L)
    val dspUpdateSignal: StateFlow<Long> = _dspUpdateSignal.asStateFlow()

    fun notifyDspChanged() {
        _dspUpdateSignal.value = System.nanoTime()
    }

    @Synchronized
    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            loadAll()
        }
    }

    private fun ensurePrefs(context: Context? = null): SharedPreferences? {
        if (prefs == null && context != null) {
            init(context)
        }
        return prefs
    }

    private fun loadAll() {
        val p = prefs ?: return
        _graphicEqEnabled.value = p.getBoolean(KEY_GRAPHIC_EQ_ENABLED, false)
        _graphicEqPreset.value = p.getString(KEY_GRAPHIC_EQ_PRESET, "Flat") ?: "Flat"
        _graphicEqBands.value = FloatArray(GRAPHIC_BAND_COUNT) { idx ->
            p.getFloat("$KEY_GRAPHIC_BAND_PREFIX$idx", 0f).coerceIn(-12f, 12f)
        }

        _parametricEqEnabled.value = p.getBoolean(KEY_PARAMETRIC_EQ_ENABLED, false)
        _parametricPreampDb.value = p.getFloat(KEY_PARAMETRIC_PREAMP_DB, 0f).coerceIn(-12f, 12f)

        _autoEqEnabled.value = p.getBoolean(KEY_AUTO_EQ_ENABLED, false)

        _clarityEnabled.value = p.getBoolean(KEY_CLARITY_ENABLED, false)
        _clarityPreset.value = p.getString(KEY_CLARITY_PRESET, "REFERENCE") ?: "REFERENCE"
        _clarityWetDry.value = p.getFloat(KEY_CLARITY_WET_DRY, 0.65f).coerceIn(0f, 1f)

        _loudnessMode.value = p.getString(KEY_LOUDNESS_MODE, "TRACK") ?: "TRACK"
        _loudnessPreampDb.value = p.getFloat(KEY_LOUDNESS_PREAMP_DB, 0f).coerceIn(-12f, 12f)
        _loudnessTargetLufs.value = p.getFloat(KEY_LOUDNESS_TARGET_LUFS, -11f).coerceIn(-24f, -6f)
        _karaokeVocalVolume.value = p.getFloat(KEY_KARAOKE_VOCAL_VOLUME, 1.0f).coerceIn(0f, 1f)
    }

    fun setGraphicEqEnabled(enabled: Boolean) {
        _graphicEqEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_GRAPHIC_EQ_ENABLED, enabled)?.apply()
        notifyDspChanged()
    }

    fun setGraphicEqState(presetName: String, bands: FloatArray) {
        val clamped = FloatArray(GRAPHIC_BAND_COUNT) { idx ->
            bands.getOrElse(idx) { 0f }.coerceIn(-12f, 12f)
        }
        _graphicEqPreset.value = presetName
        _graphicEqBands.value = clamped
        prefs?.edit()?.apply {
            putString(KEY_GRAPHIC_EQ_PRESET, presetName)
            for (i in 0 until GRAPHIC_BAND_COUNT) {
                putFloat("$KEY_GRAPHIC_BAND_PREFIX$i", clamped[i])
            }
            apply()
        }
        notifyDspChanged()
    }

    fun setParametricEqEnabled(enabled: Boolean) {
        _parametricEqEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_PARAMETRIC_EQ_ENABLED, enabled)?.apply()
        notifyDspChanged()
    }

    fun setParametricPreampDb(preampDb: Float) {
        val clamped = preampDb.coerceIn(-12f, 12f)
        _parametricPreampDb.value = clamped
        prefs?.edit()?.putFloat(KEY_PARAMETRIC_PREAMP_DB, clamped)?.apply()
        notifyDspChanged()
    }

    fun getParametricBandsJson(context: Context? = null): String? {
        return ensurePrefs(context)?.getString(KEY_PARAMETRIC_BANDS_JSON, null)
    }

    fun setParametricBandsJson(json: String) {
        prefs?.edit()?.putString(KEY_PARAMETRIC_BANDS_JSON, json)?.apply()
        notifyDspChanged()
    }

    fun setAutoEqEnabled(enabled: Boolean) {
        _autoEqEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_AUTO_EQ_ENABLED, enabled)?.apply()
        notifyDspChanged()
    }

    fun getAutoEqCustomProfilesJson(): String? {
        return prefs?.getString(KEY_AUTO_EQ_CUSTOM_PROFILES_JSON, null)
    }

    fun setAutoEqCustomProfilesJson(json: String) {
        prefs?.edit()?.putString(KEY_AUTO_EQ_CUSTOM_PROFILES_JSON, json)?.apply()
        notifyDspChanged()
    }

    fun getDeviceProfileMapping(deviceKey: String): String? {
        return prefs?.getString("$KEY_AUTO_EQ_DEVICE_MAP_PREFIX$deviceKey", null)
    }

    fun setDeviceProfileMapping(deviceKey: String, profileId: String) {
        prefs?.edit()?.putString("$KEY_AUTO_EQ_DEVICE_MAP_PREFIX$deviceKey", profileId)?.apply()
        notifyDspChanged()
    }

    fun setClarityEnabled(enabled: Boolean) {
        _clarityEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_CLARITY_ENABLED, enabled)?.apply()
        notifyDspChanged()
    }

    fun setClarityPreset(presetName: String) {
        _clarityPreset.value = presetName
        prefs?.edit()?.putString(KEY_CLARITY_PRESET, presetName)?.apply()
        notifyDspChanged()
    }

    fun setClarityWetDry(wetDry: Float) {
        val clamped = wetDry.coerceIn(0f, 1f)
        _clarityWetDry.value = clamped
        prefs?.edit()?.putFloat(KEY_CLARITY_WET_DRY, clamped)?.apply()
        notifyDspChanged()
    }

    fun setLoudnessMode(mode: String) {
        _loudnessMode.value = mode
        prefs?.edit()?.putString(KEY_LOUDNESS_MODE, mode)?.apply()
        notifyDspChanged()
    }

    fun setLoudnessPreampDb(preampDb: Float) {
        val clamped = preampDb.coerceIn(-12f, 12f)
        _loudnessPreampDb.value = clamped
        prefs?.edit()?.putFloat(KEY_LOUDNESS_PREAMP_DB, clamped)?.apply()
        notifyDspChanged()
    }

    fun setLoudnessTargetLufs(targetLufs: Float) {
        val clamped = targetLufs.coerceIn(-24f, -6f)
        _loudnessTargetLufs.value = clamped
        prefs?.edit()?.putFloat(KEY_LOUDNESS_TARGET_LUFS, clamped)?.apply()
        notifyDspChanged()
    }

    fun setKaraokeVocalVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _karaokeVocalVolume.value = clamped
        prefs?.edit()?.putFloat(KEY_KARAOKE_VOCAL_VOLUME, clamped)?.apply()
        notifyDspChanged()
    }
}

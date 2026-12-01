package com.spotify.clone.core.player.dsp

import android.content.Context
import android.content.SharedPreferences
import android.media.audiofx.Equalizer
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

data class GraphicEqPreset(
    val name: String,
    val bands: List<Float>,
    val isCustom: Boolean = false
)

/**
 * 15-band ISO graphic EQ wrapping android.media.audiofx.Equalizer (±12 dB),
 * with 12 built-in presets and custom user presets persisted in "echo_eq_presets".
 */
class AdvancedEqualizer(private val context: Context) {

    companion object {
        private const val TAG = "AdvancedEqualizer"
        private const val PRESETS_PREFS = "echo_eq_presets"
        private const val KEY_CUSTOM_PRESETS_JSON = "custom_presets_json"

        const val BAND_COUNT = 15
        const val MIN_GAIN_DB = -12f
        const val MAX_GAIN_DB = 12f

        val ISO_FREQUENCIES_HZ = intArrayOf(
            25, 40, 63, 100, 160, 250, 400, 630,
            1000, 1600, 2500, 4000, 6300, 10000, 16000
        )

        val ISO_LABELS = listOf(
            "25", "40", "63", "100", "160", "250", "400", "630",
            "1K", "1.6K", "2.5K", "4K", "6.3K", "10K", "16K"
        )

        val BUILT_IN_PRESETS: List<GraphicEqPreset> = listOf(
            GraphicEqPreset("Flat", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
            GraphicEqPreset("Studio Master", listOf(1.5f, 1.0f, 0.5f, 0f, -0.5f, -0.5f, 0f, 0.5f, 1.0f, 1.5f, 2.0f, 1.5f, 1.0f, 1.5f, 1.0f)),
            GraphicEqPreset("Acoustic", listOf(2.0f, 2.5f, 2.0f, 1.0f, 0.5f, 0f, 0.5f, 1.0f, 1.5f, 2.0f, 2.5f, 3.0f, 2.5f, 2.0f, 1.0f)),
            GraphicEqPreset("Vocal Clarity", listOf(-3.0f, -2.5f, -2.0f, -1.0f, 0f, 0.5f, 1.5f, 2.5f, 3.5f, 4.0f, 3.5f, 2.5f, 1.5f, 0.5f, 0f)),
            GraphicEqPreset("Classical", listOf(3.0f, 2.5f, 2.0f, 1.5f, 0.5f, 0f, 0f, 0f, 0.5f, 1.0f, 1.5f, 2.0f, 2.5f, 3.0f, 2.5f)),
            GraphicEqPreset("Jazz", listOf(2.5f, 2.0f, 1.5f, 1.0f, 0.5f, 0f, -0.5f, 0f, 1.0f, 1.5f, 2.0f, 2.5f, 2.0f, 1.5f, 1.0f)),
            GraphicEqPreset("Rock", listOf(4.5f, 4.0f, 3.0f, 1.5f, 0f, -1.5f, -2.0f, -1.0f, 0.5f, 2.0f, 3.0f, 4.0f, 4.5f, 3.5f, 2.5f)),
            GraphicEqPreset("Pop", listOf(-1.0f, 0f, 1.5f, 3.0f, 3.5f, 2.5f, 1.0f, 0f, -0.5f, 1.0f, 2.5f, 3.0f, 2.5f, 1.5f, 0.5f)),
            GraphicEqPreset("Treble Air", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0.5f, 1.0f, 1.5f, 2.5f, 3.5f, 4.5f, 5.5f, 6.0f, 5.5f)),
            GraphicEqPreset("Deep Bass", listOf(7.0f, 6.5f, 5.5f, 4.0f, 2.5f, 1.0f, 0f, 0f, 0f, 0f, 0.5f, 0.5f, 0f, 0f, 0f)),
            GraphicEqPreset("Electronic", listOf(5.0f, 4.5f, 3.5f, 2.0f, 0.5f, -1.0f, -1.5f, 0f, 1.0f, 2.0f, 3.0f, 3.5f, 4.0f, 4.5f, 3.5f)),
            GraphicEqPreset("R&B", listOf(5.5f, 5.0f, 4.0f, 2.5f, 1.0f, -0.5f, -1.0f, 0f, 1.5f, 2.0f, 2.5f, 2.0f, 1.5f, 2.0f, 1.5f))
        )
    }

    private val presetPrefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PRESETS_PREFS, Context.MODE_PRIVATE)

    private var hardwareEqualizer: Equalizer? = null
    private var ownsHardwareEqualizer: Boolean = true

    private val _enabled = MutableStateFlow(DspPreferences.graphicEqEnabled.value)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _selectedPreset = MutableStateFlow(DspPreferences.graphicEqPreset.value)
    val selectedPreset: StateFlow<String> = _selectedPreset.asStateFlow()

    private val _bands = MutableStateFlow(DspPreferences.graphicEqBands.value.toList())
    val bands: StateFlow<List<Float>> = _bands.asStateFlow()

    private val _customPresets = MutableStateFlow(loadCustomPresets())
    val customPresets: StateFlow<List<GraphicEqPreset>> = _customPresets.asStateFlow()

    init {
        DspPreferences.init(context)
        _enabled.value = DspPreferences.graphicEqEnabled.value
        _selectedPreset.value = DspPreferences.graphicEqPreset.value
        _bands.value = DspPreferences.graphicEqBands.value.toList()
    }

    fun attachToSession(audioSessionId: Int) {
        if (audioSessionId <= 0) return
        release()
        try {
            ownsHardwareEqualizer = true
            hardwareEqualizer = Equalizer(0, audioSessionId)
            applyToHardware()
        } catch (e: Exception) {
            Log.w(TAG, "Hardware Equalizer unavailable on session $audioSessionId: ${e.message}")
        }
    }

    /**
     * Shares a single [Equalizer] managed by PlaybackService so the 5-band and 15-band
     * equalizers never create competing AudioEffect instances on the same audioSessionId.
     */
    fun attachSharedEqualizer(equalizer: Equalizer?) {
        if (ownsHardwareEqualizer) {
            release()
        }
        ownsHardwareEqualizer = false
        hardwareEqualizer = equalizer
        if (equalizer != null && isActive()) {
            applyToHardware()
        }
    }

    fun isActive(): Boolean {
        val currentBands = _bands.value
        return _enabled.value && currentBands.any { abs(it) >= 0.05f }
    }

    fun release() {
        if (ownsHardwareEqualizer) {
            try {
                hardwareEqualizer?.release()
            } catch (_: Exception) {
            }
        }
        hardwareEqualizer = null
        ownsHardwareEqualizer = true
    }

    fun setEnabled(enabled: Boolean) {
        _enabled.value = enabled
        DspPreferences.setGraphicEqEnabled(enabled)
        applyToHardware()
        SignalPathInspector.refreshStages(
            graphicEqActive = enabled,
            graphicEqDetail = _selectedPreset.value
        )
    }

    fun setBandGain(index: Int, gainDb: Float) {
        if (index !in 0 until BAND_COUNT) return
        val clamped = gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        val updated = _bands.value.toMutableList().apply {
            this[index] = clamped
        }
        _bands.value = updated
        _selectedPreset.value = "Custom"
        DspPreferences.setGraphicEqState("Custom", updated.toFloatArray())
        applyToHardware()
        SignalPathInspector.refreshStages(
            graphicEqActive = _enabled.value,
            graphicEqDetail = "Custom"
        )
    }

    fun applyPreset(presetName: String) {
        val allPresets = BUILT_IN_PRESETS + _customPresets.value
        val preset = allPresets.find { it.name == presetName } ?: return
        val normalized = List(BAND_COUNT) { idx ->
            preset.bands.getOrElse(idx) { 0f }.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        }
        _bands.value = normalized
        _selectedPreset.value = preset.name
        DspPreferences.setGraphicEqState(preset.name, normalized.toFloatArray())
        applyToHardware()
        SignalPathInspector.refreshStages(
            graphicEqActive = _enabled.value,
            graphicEqDetail = preset.name
        )
    }

    fun saveCustomPreset(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        if (BUILT_IN_PRESETS.any { it.name.equals(trimmed, ignoreCase = true) }) return false

        val currentBands = _bands.value.toList()
        val updated = _customPresets.value
            .filterNot { it.name.equals(trimmed, ignoreCase = true) } +
            GraphicEqPreset(trimmed, currentBands, isCustom = true)

        _customPresets.value = updated
        _selectedPreset.value = trimmed
        persistCustomPresets(updated)
        DspPreferences.setGraphicEqState(trimmed, currentBands.toFloatArray())
        return true
    }

    fun deleteCustomPreset(name: String) {
        val updated = _customPresets.value.filterNot { it.name == name }
        _customPresets.value = updated
        persistCustomPresets(updated)
        if (_selectedPreset.value == name) {
            applyPreset("Flat")
        }
    }

    fun reset() {
        applyPreset("Flat")
    }

    fun reloadFromPreferences() {
        _enabled.value = DspPreferences.graphicEqEnabled.value
        _selectedPreset.value = DspPreferences.graphicEqPreset.value
        _bands.value = DspPreferences.graphicEqBands.value.toList()
        _customPresets.value = loadCustomPresets()
        applyToHardware()
        SignalPathInspector.refreshStages(
            graphicEqActive = _enabled.value,
            graphicEqDetail = _selectedPreset.value
        )
    }

    private fun applyToHardware() {
        val eq = hardwareEqualizer ?: return
        val currentBands = _bands.value
        val isFlat = currentBands.all { abs(it) < 0.05f }
        val shouldEnable = _enabled.value && !isFlat

        try {
            eq.enabled = shouldEnable
            if (!shouldEnable) return

            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()
            val numHwBands = eq.numberOfBands.toInt()

            for (hwIdx in 0 until numHwBands) {
                val centerHz = (eq.getCenterFreq(hwIdx.toShort()) / 1000f).coerceAtLeast(20f)
                val interpolatedDb = interpolateIsoGainAt(centerHz, currentBands)
                val scaledMb = if (interpolatedDb >= 0f) {
                    (interpolatedDb / MAX_GAIN_DB) * maxMb
                } else {
                    (interpolatedDb / (-MIN_GAIN_DB)) * (-minMb)
                }
                val mb = scaledMb
                    .roundToInt()
                    .coerceIn(minMb, maxMb)
                    .toShort()
                eq.setBandLevel(hwIdx.toShort(), mb)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed applying 15-band EQ to hardware Equalizer: ${e.message}")
        }
    }

    private fun interpolateIsoGainAt(targetHz: Float, isoGains: List<Float>): Float {
        if (targetHz <= ISO_FREQUENCIES_HZ.first()) return isoGains.first()
        if (targetHz >= ISO_FREQUENCIES_HZ.last()) return isoGains.last()

        val logTarget = ln(targetHz.toDouble())
        for (i in 0 until ISO_FREQUENCIES_HZ.size - 1) {
            val f0 = ISO_FREQUENCIES_HZ[i].toDouble()
            val f1 = ISO_FREQUENCIES_HZ[i + 1].toDouble()
            if (targetHz >= f0 && targetHz <= f1) {
                val t = ((logTarget - ln(f0)) / (ln(f1) - ln(f0))).toFloat().coerceIn(0f, 1f)
                return isoGains[i] * (1f - t) + isoGains[i + 1] * t
            }
        }
        return 0f
    }

    private fun loadCustomPresets(): List<GraphicEqPreset> {
        val raw = presetPrefs.getString(KEY_CUSTOM_PRESETS_JSON, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val name = obj.optString("name").takeIf { it.isNotBlank() } ?: continue
                    val bandsJson = obj.optJSONArray("bands") ?: continue
                    val bands = List(BAND_COUNT) { b ->
                        bandsJson.optDouble(b, 0.0).toFloat().coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
                    }
                    add(GraphicEqPreset(name = name, bands = bands, isCustom = true))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed loading custom EQ presets: ${e.message}")
            emptyList()
        }
    }

    private fun persistCustomPresets(presets: List<GraphicEqPreset>) {
        val array = JSONArray()
        presets.forEach { preset ->
            val obj = JSONObject().apply {
                put("name", preset.name)
                put("bands", JSONArray().apply {
                    preset.bands.forEach { put(it.toDouble()) }
                })
            }
            array.put(obj)
        }
        presetPrefs.edit().putString(KEY_CUSTOM_PRESETS_JSON, array.toString()).apply()
    }
}

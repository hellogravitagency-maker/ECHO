package com.spotify.clone.core.player.dsp

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class AutoEqProfile(
    val id: String,
    val name: String,
    val category: String,
    val preampDb: Float,
    val bands: List<ParametricBand>,
    val isBuiltIn: Boolean = true
)

/**
 * Per-device headphone AutoEq profile manager using AudioDeviceCallback.
 * Stores profiles as JSON arrays of parametric bands and ships with built-in reference profiles.
 */
@UnstableApi
class AutoEqManager(
    private val context: Context,
    private val parametricEqualizer: ParametricEqualizer? = null
) {
    companion object {
        private const val TAG = "AutoEqManager"

        val BUILT_IN_PROFILES: List<AutoEqProfile> = listOf(
            AutoEqProfile(
                id = "generic_over_ear",
                name = "Generic Over-Ear (Harman)",
                category = "Over-Ear",
                preampDb = -3.2f,
                bands = listOf(
                    ParametricBand("ae_oe_1", FilterType.LOW_SHELF, 105f, 3.5f, 0.71f),
                    ParametricBand("ae_oe_2", FilterType.PEAKING, 220f, -1.8f, 1.1f),
                    ParametricBand("ae_oe_3", FilterType.PEAKING, 1800f, 1.4f, 1.4f),
                    ParametricBand("ae_oe_4", FilterType.PEAKING, 3600f, 2.6f, 1.8f),
                    ParametricBand("ae_oe_5", FilterType.PEAKING, 6200f, -1.5f, 2.2f),
                    ParametricBand("ae_oe_6", FilterType.HIGH_SHELF, 10000f, 1.2f, 0.71f)
                )
            ),
            AutoEqProfile(
                id = "generic_in_ear",
                name = "Generic In-Ear (IEM Harman)",
                category = "In-Ear",
                preampDb = -3.8f,
                bands = listOf(
                    ParametricBand("ae_ie_1", FilterType.LOW_SHELF, 90f, 4.0f, 0.70f),
                    ParametricBand("ae_ie_2", FilterType.PEAKING, 310f, -1.5f, 1.2f),
                    ParametricBand("ae_ie_3", FilterType.PEAKING, 2800f, 3.0f, 1.6f),
                    ParametricBand("ae_ie_4", FilterType.PEAKING, 5500f, -2.0f, 2.5f),
                    ParametricBand("ae_ie_5", FilterType.HIGH_SHELF, 11000f, 1.5f, 0.71f)
                )
            ),
            AutoEqProfile(
                id = "studio_monitor",
                name = "Studio Monitor (Neutral)",
                category = "Studio",
                preampDb = 0f,
                bands = listOf(
                    ParametricBand("ae_sm_1", FilterType.HIGH_PASS, 28f, 0f, 0.71f),
                    ParametricBand("ae_sm_2", FilterType.PEAKING, 120f, -0.5f, 1.0f),
                    ParametricBand("ae_sm_3", FilterType.PEAKING, 3000f, 0.5f, 1.2f)
                )
            )
        )
    }

    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val _enabled = MutableStateFlow(DspPreferences.autoEqEnabled.value)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _connectedDeviceName = MutableStateFlow("Device Speaker")
    val connectedDeviceName: StateFlow<String> = _connectedDeviceName.asStateFlow()

    private val _connectedDeviceKey = MutableStateFlow("speaker")
    val connectedDeviceKey: StateFlow<String> = _connectedDeviceKey.asStateFlow()

    private val _availableProfiles = MutableStateFlow<List<AutoEqProfile>>(emptyList())
    val availableProfiles: StateFlow<List<AutoEqProfile>> = _availableProfiles.asStateFlow()

    private val _activeProfile = MutableStateFlow<AutoEqProfile?>(null)
    val activeProfile: StateFlow<AutoEqProfile?> = _activeProfile.asStateFlow()

    private var isRegistered = false
    private var currentDeviceType: Int? = null

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            refreshConnectedDevice()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            refreshConnectedDevice()
        }
    }

    init {
        DspPreferences.init(context)
        _enabled.value = DspPreferences.autoEqEnabled.value
        reloadProfiles()
        refreshConnectedDevice()
    }

    fun startListening() {
        if (isRegistered) return
        val mgr = audioManager ?: return
        try {
            mgr.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
            isRegistered = true
            refreshConnectedDevice()
        } catch (e: Exception) {
            Log.w(TAG, "Failed registering AudioDeviceCallback: ${e.message}")
        }
    }

    fun stopListening() {
        if (!isRegistered) return
        try {
            audioManager?.unregisterAudioDeviceCallback(deviceCallback)
        } catch (_: Exception) {
        }
        isRegistered = false
    }

    fun reloadFromPreferences() {
        val wasEnabled = _enabled.value
        val prevProfileId = _activeProfile.value?.id
        _enabled.value = DspPreferences.autoEqEnabled.value
        reloadProfiles()
        val mappedProfileId = DspPreferences.getDeviceProfileMapping(_connectedDeviceKey.value)
            ?: defaultProfileIdForType(currentDeviceType)
        val matched = _availableProfiles.value.find { it.id == mappedProfileId }
            ?: _activeProfile.value
            ?: _availableProfiles.value.firstOrNull()
        _activeProfile.value = matched
        if (_enabled.value && matched != null && (!wasEnabled || prevProfileId != matched.id)) {
            applyActiveProfileToEq()
        }
        SignalPathInspector.refreshStages(
            autoEqActive = _enabled.value,
            autoEqDetail = matched?.name ?: "Bypassed"
        )
    }

    fun setEnabled(enabled: Boolean) {
        _enabled.value = enabled
        DspPreferences.setAutoEqEnabled(enabled)
        if (enabled) {
            applyActiveProfileToEq()
        }
        SignalPathInspector.refreshStages(
            autoEqActive = enabled,
            autoEqDetail = _activeProfile.value?.name ?: "None"
        )
    }

    fun selectProfileForCurrentDevice(profileId: String) {
        val profile = _availableProfiles.value.find { it.id == profileId } ?: return
        DspPreferences.setDeviceProfileMapping(_connectedDeviceKey.value, profile.id)
        _activeProfile.value = profile
        if (_enabled.value) {
            applyActiveProfileToEq()
        }
        SignalPathInspector.refreshStages(
            autoEqActive = _enabled.value,
            autoEqDetail = profile.name
        )
    }

    fun importProfileFromJson(
        name: String,
        category: String,
        preampDb: Float,
        bandsJsonArray: String
    ): AutoEqProfile? {
        return try {
            val bands = ParametricEqualizer.bandsFromJson(bandsJsonArray)
            if (bands.isEmpty()) return null
            val profile = AutoEqProfile(
                id = "custom_${System.currentTimeMillis()}",
                name = name.trim().ifEmpty { "Custom Profile" },
                category = category.trim().ifEmpty { "Custom" },
                preampDb = preampDb.coerceIn(-12f, 12f),
                bands = bands,
                isBuiltIn = false
            )
            val customList = loadCustomProfiles() + profile
            saveCustomProfiles(customList)
            reloadProfiles()
            selectProfileForCurrentDevice(profile.id)
            profile
        } catch (e: Exception) {
            Log.w(TAG, "Failed importing AutoEq JSON profile: ${e.message}")
            null
        }
    }

    fun refreshConnectedDevice() {
        val outputs = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) ?: emptyArray()
        val preferred = outputs.firstOrNull { isExternalHeadphoneOrDac(it.type) }
            ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }

        val deviceName = preferred?.productName?.toString()?.takeIf { it.isNotBlank() }
            ?: deviceTypeLabel(preferred?.type ?: AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        val deviceType = deviceTypeLabel(preferred?.type ?: AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        currentDeviceType = preferred?.type
        val deviceKey = "${preferred?.type ?: 0}_${deviceName.lowercase().replace(Regex("[^a-z0-9]"), "_")}"
        val maxRate = preferred?.sampleRates?.maxOrNull() ?: 48_000

        _connectedDeviceName.value = deviceName
        _connectedDeviceKey.value = deviceKey

        val mappedProfileId = DspPreferences.getDeviceProfileMapping(deviceKey)
            ?: defaultProfileIdForType(preferred?.type)
        val matched = _availableProfiles.value.find { it.id == mappedProfileId }
            ?: _availableProfiles.value.firstOrNull()

        _activeProfile.value = matched
        if (_enabled.value && matched != null) {
            applyActiveProfileToEq()
        }

        SignalPathInspector.updateOutputDevice(
            deviceName = deviceName,
            deviceType = deviceType,
            sampleRateHz = maxRate
        )
        SignalPathInspector.refreshStages(
            autoEqActive = _enabled.value,
            autoEqDetail = matched?.name ?: "Bypassed"
        )
    }

    private fun applyActiveProfileToEq() {
        val profile = _activeProfile.value ?: return
        parametricEqualizer?.let { eq ->
            eq.setPreampDb(profile.preampDb)
            eq.setBands(profile.bands)
            if (!eq.enabled.value) {
                eq.setEnabled(true)
            }
        }
    }

    private fun isExternalHeadphoneOrDac(type: Int): Boolean {
        return type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET)
    }

    private fun defaultProfileIdForType(type: Int?): String {
        return when {
            type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET) -> "generic_in_ear"
            type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                type == AudioDeviceInfo.TYPE_USB_DEVICE -> "generic_over_ear"
            else -> "studio_monitor"
        }
    }

    private fun deviceTypeLabel(type: Int): String {
        return when (type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired 3.5mm"
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE -> "USB DAC"
            AudioDeviceInfo.TYPE_BLE_HEADSET -> "LE Audio"
            else -> "Built-in Speaker"
        }
    }

    private fun reloadProfiles() {
        _availableProfiles.value = BUILT_IN_PROFILES + loadCustomProfiles()
    }

    private fun loadCustomProfiles(): List<AutoEqProfile> {
        val raw = DspPreferences.getAutoEqCustomProfilesJson() ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val name = obj.optString("name", "Custom")
                    val category = obj.optString("category", "Custom")
                    val preampDb = obj.optDouble("preampDb", 0.0).toFloat()
                    val bandsJson = obj.optJSONArray("bands")?.toString() ?: "[]"
                    add(
                        AutoEqProfile(
                            id = id,
                            name = name,
                            category = category,
                            preampDb = preampDb,
                            bands = ParametricEqualizer.bandsFromJson(bandsJson),
                            isBuiltIn = false
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveCustomProfiles(profiles: List<AutoEqProfile>) {
        val array = JSONArray()
        profiles.forEach { p ->
            val obj = JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("category", p.category)
                put("preampDb", p.preampDb.toDouble())
                put("bands", JSONArray(ParametricEqualizer.bandsToJson(p.bands)))
            }
            array.put(obj)
        }
        DspPreferences.setAutoEqCustomProfilesJson(array.toString())
    }
}

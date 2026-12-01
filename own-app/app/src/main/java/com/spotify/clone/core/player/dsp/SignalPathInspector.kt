package com.spotify.clone.core.player.dsp

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

data class SignalPathStage(
    val name: String,
    val detail: String,
    val isActive: Boolean,
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0
)

data class SignalPathInfo(
    val sourceCodec: String = "AAC",
    val sourceSampleRateHz: Int = 44_100,
    val sourceBitDepth: Int = 16,
    val sourceBitrateKbps: Int = 320,
    val dspSampleRateHz: Int = 48_000,
    val dspFormat: String = "32-bit Float PCM",
    val outputDeviceName: String = "Device Speaker",
    val outputDeviceType: String = "Built-in",
    val outputSampleRateHz: Int = 48_000,
    val isLosslessPath: Boolean = false,
    val headroomDb: Float = 0f,
    val measuredLufs: Float = -14.0f,
    val appliedLoudnessGainDb: Float = 0.0f,
    val stages: List<SignalPathStage> = emptyList()
)

/**
 * Tracks the live audio signal chain from source decoder through DSP processors to output HAL.
 */
object SignalPathInspector {
    private val _signalPath = MutableStateFlow(buildDefaultInfo())
    val signalPath: StateFlow<SignalPathInfo> = _signalPath.asStateFlow()

    private fun buildDefaultInfo(): SignalPathInfo {
        return SignalPathInfo(
            stages = listOf(
                SignalPathStage("Source Decoder", "AAC • 44.1 kHz • 320 kbps", true, 44_100, 16),
                SignalPathStage("15-Band Graphic EQ", "Bypassed", false),
                SignalPathStage("Parametric EQ", "Bypassed", false),
                SignalPathStage("AutoEq Profile", "Bypassed", false),
                SignalPathStage("Studio Master Clarity", "Bypassed", false),
                SignalPathStage("Loudness Normalizer", "-14.0 LUFS Track", true),
                SignalPathStage("Audio Sink", "Device Speaker • 48 kHz", true, 48_000, 24)
            )
        )
    }

    private fun isLosslessCodec(codec: String): Boolean {
        return codec.contains("FLAC", ignoreCase = true) ||
            codec.contains("ALAC", ignoreCase = true) ||
            codec.contains("PCM", ignoreCase = true) ||
            codec.contains("WAV", ignoreCase = true)
    }

    fun updateSource(
        codec: String,
        sampleRateHz: Int,
        bitDepth: Int,
        bitrateKbps: Int
    ) {
        _signalPath.update { current ->
            val anyDspActive = current.stages.drop(1).dropLast(1).any { it.isActive }
            val updated = current.copy(
                sourceCodec = codec,
                sourceSampleRateHz = sampleRateHz,
                sourceBitDepth = bitDepth,
                sourceBitrateKbps = bitrateKbps,
                isLosslessPath = isLosslessCodec(codec) && !anyDspActive
            )
            updated.copy(stages = rebuildStages(updated))
        }
    }

    fun updateOutputDevice(
        deviceName: String,
        deviceType: String,
        sampleRateHz: Int
    ) {
        _signalPath.update { current ->
            val updated = current.copy(
                outputDeviceName = deviceName,
                outputDeviceType = deviceType,
                outputSampleRateHz = sampleRateHz
            )
            updated.copy(stages = rebuildStages(updated))
        }
    }

    fun updateDspFormat(sampleRateHz: Int, formatLabel: String = "32-bit Float PCM") {
        _signalPath.update { current ->
            val updated = current.copy(
                dspSampleRateHz = sampleRateHz,
                dspFormat = formatLabel
            )
            updated.copy(stages = rebuildStages(updated))
        }
    }

    fun updateHeadroom(headroomDb: Float) {
        _signalPath.update { it.copy(headroomDb = headroomDb) }
    }

    fun updateLoudnessTelemetry(measuredLufs: Float, appliedGainDb: Float) {
        _signalPath.update {
            it.copy(measuredLufs = measuredLufs, appliedLoudnessGainDb = appliedGainDb)
        }
    }

    fun refreshStages(
        graphicEqActive: Boolean = DspPreferences.graphicEqEnabled.value,
        graphicEqDetail: String = DspPreferences.graphicEqPreset.value,
        parametricActive: Boolean = DspPreferences.parametricEqEnabled.value,
        parametricDetail: String = "Active",
        autoEqActive: Boolean = DspPreferences.autoEqEnabled.value,
        autoEqDetail: String = "Bypassed",
        clarityActive: Boolean = DspPreferences.clarityEnabled.value,
        clarityDetail: String = "${DspPreferences.clarityPreset.value} (${(DspPreferences.clarityWetDry.value * 100).toInt()}%)",
        loudnessMode: String = DspPreferences.loudnessMode.value,
        loudnessDetail: String = if (loudnessMode == "OFF") "Bypassed" else "-14.0 LUFS ($loudnessMode)"
    ) {
        _signalPath.update { current ->
            val stages = listOf(
                SignalPathStage(
                    name = "Source Decoder",
                    detail = "${current.sourceCodec} • ${formatRate(current.sourceSampleRateHz)} • ${current.sourceBitDepth}-bit",
                    isActive = true,
                    sampleRateHz = current.sourceSampleRateHz,
                    bitDepth = current.sourceBitDepth
                ),
                SignalPathStage(
                    name = "15-Band Graphic EQ",
                    detail = if (graphicEqActive) graphicEqDetail else "Bypassed",
                    isActive = graphicEqActive
                ),
                SignalPathStage(
                    name = "Parametric EQ",
                    detail = if (parametricActive) parametricDetail else "Bypassed",
                    isActive = parametricActive
                ),
                SignalPathStage(
                    name = "AutoEq Profile",
                    detail = if (autoEqActive) autoEqDetail else "Bypassed",
                    isActive = autoEqActive
                ),
                SignalPathStage(
                    name = "Studio Master Clarity",
                    detail = if (clarityActive) clarityDetail else "Bypassed",
                    isActive = clarityActive
                ),
                SignalPathStage(
                    name = "Loudness Normalizer",
                    detail = loudnessDetail,
                    isActive = loudnessMode != "OFF"
                ),
                SignalPathStage(
                    name = "Output HAL",
                    detail = "${current.outputDeviceName} (${current.outputDeviceType}) • ${formatRate(current.outputSampleRateHz)}",
                    isActive = true,
                    sampleRateHz = current.outputSampleRateHz,
                    bitDepth = 24
                )
            )
            val anyDspActive = graphicEqActive || parametricActive || autoEqActive || clarityActive || (loudnessMode != "OFF")
            current.copy(
                isLosslessPath = isLosslessCodec(current.sourceCodec) && !anyDspActive,
                stages = stages
            )
        }
    }

    private fun rebuildStages(info: SignalPathInfo): List<SignalPathStage> {
        val existing = info.stages
        if (existing.isEmpty()) return buildDefaultInfo().stages
        return existing.mapIndexed { index, stage ->
            when (index) {
                0 -> stage.copy(
                    detail = "${info.sourceCodec} • ${formatRate(info.sourceSampleRateHz)} • ${info.sourceBitDepth}-bit",
                    sampleRateHz = info.sourceSampleRateHz,
                    bitDepth = info.sourceBitDepth
                )
                existing.lastIndex -> stage.copy(
                    detail = "${info.outputDeviceName} (${info.outputDeviceType}) • ${formatRate(info.outputSampleRateHz)}",
                    sampleRateHz = info.outputSampleRateHz
                )
                else -> stage
            }
        }
    }

    private fun formatRate(hz: Int): String {
        return if (hz >= 1000) {
            val khz = hz / 1000.0
            if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else String.format(Locale.US, "%.1f kHz", khz)
        } else {
            "$hz Hz"
        }
    }
}

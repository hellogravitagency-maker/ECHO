package com.spotify.clone.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoSheet
import com.spotify.clone.core.player.dsp.SignalPathInspector

/** Read-only view of the live audio chain: summary, one row per stage, then the output device. */
@Composable
fun SignalPathDialog(
    onDismiss: () -> Unit
) {
    val info by SignalPathInspector.signalPath.collectAsState()

    EchoSheet(onDismiss = onDismiss, title = "How Audio Is Processed") {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Echo.spacing.s4)) {
            EchoGroupSection(
                footer = if (info.isLosslessPath) "Direct bit-perfect output" else "Enhanced sound active (${info.dspFormat})"
            ) {
                row(
                    title = "Source",
                    value = if (info.sourceBitrateKbps > 0) "${info.sourceCodec} ${info.sourceBitrateKbps}k" else info.sourceCodec,
                )
                row(title = "Processing", value = "${info.dspSampleRateHz / 1000f} kHz")
                row(title = "Output", value = "${info.outputSampleRateHz / 1000f} kHz")
            }

            EchoGroupSection(header = "Stages") {
                info.stages.forEach { stage ->
                    row(
                        icon = if (stage.isActive) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                        title = stage.name,
                        subtitle = stage.detail,
                        value = if (stage.isActive) "Active" else "Bypass",
                    )
                }
            }

            EchoGroupSection(header = "Output device") {
                row(
                    icon = Icons.Filled.Headphones,
                    title = info.outputDeviceName,
                    subtitle = "${info.outputDeviceType} · Headroom ${String.format(java.util.Locale.US, "%.1f", info.headroomDb)} dB",
                )
            }
        }
    }
}

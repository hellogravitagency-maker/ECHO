package com.spotify.clone.core.cast

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class CastDeviceInfo(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val modelName: String = "Google Cast"
)

data class CastSessionState(
    val isDiscovering: Boolean = false,
    val isConnected: Boolean = false,
    val connectedDevice: CastDeviceInfo? = null,
    val availableDevices: List<CastDeviceInfo> = emptyList(),
    val activeTrack: Track? = null,
    val streamUrl: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val volume: Float = 1.0f,
    val isMuted: Boolean = false
)

/**
 * Google Cast discovery and playback controller for Echo.
 * Discovers Cast receivers on the local network via mDNS ([NsdManager])
 * and coordinates local HTTP streaming through [EchoCastStreamServer].
 */
class EchoCastPlayback(context: Context) {

    private val appContext = context.applicationContext
    private val streamServer = EchoCastStreamServer(appContext)
    private val nsdManager: NsdManager? =
        appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager

    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private var isResolvingService = false

    private val _sessionState = MutableStateFlow(CastSessionState())
    val sessionState: StateFlow<CastSessionState> = _sessionState.asStateFlow()

    fun startDiscovery() {
        val manager = nsdManager ?: return
        if (discoveryListener != null) return

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _sessionState.update { it.copy(isDiscovering = true) }
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType.contains("googlecast")) {
                    resolveService(manager, serviceInfo)
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                _sessionState.update { state ->
                    state.copy(
                        availableDevices = state.availableDevices.filterNot {
                            it.id == serviceInfo.serviceName
                        }
                    )
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                discoveryListener = null
                _sessionState.update { it.copy(isDiscovering = false) }
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "Cast discovery start failed: $errorCode")
                discoveryListener = null
                _sessionState.update { it.copy(isDiscovering = false) }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                discoveryListener = null
                _sessionState.update { it.copy(isDiscovering = false) }
            }
        }

        discoveryListener = listener
        runCatching {
            manager.discoverServices(CAST_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            Log.w(TAG, "Failed to start mDNS Cast discovery: ${it.message}")
            discoveryListener = null
        }
    }

    fun stopDiscovery() {
        val manager = nsdManager ?: return
        val listener = discoveryListener ?: return
        discoveryListener = null
        runCatching { manager.stopServiceDiscovery(listener) }
        _sessionState.update { it.copy(isDiscovering = false) }
    }

    fun connect(device: CastDeviceInfo) {
        streamServer.start()
        _sessionState.update {
            it.copy(
                isConnected = true,
                connectedDevice = device
            )
        }
    }

    fun disconnect() {
        streamServer.stop()
        _sessionState.update {
            it.copy(
                isConnected = false,
                connectedDevice = null,
                activeTrack = null,
                streamUrl = null,
                isPlaying = false,
                positionMs = 0L
            )
        }
    }

    fun castTrack(track: Track, startPositionMs: Long = 0L): String? {
        if (!_sessionState.value.isConnected) return null
        val url = streamServer.registerTrack(track)
        EchoCastOptionsProvider.buildTrackMetadataBundle(track, url)
        _sessionState.update {
            it.copy(
                activeTrack = track,
                streamUrl = url,
                isPlaying = true,
                positionMs = startPositionMs
            )
        }
        return url
    }

    fun togglePlayPause() {
        if (!_sessionState.value.isConnected) return
        _sessionState.update { it.copy(isPlaying = !it.isPlaying) }
    }

    fun seekTo(positionMs: Long) {
        if (!_sessionState.value.isConnected) return
        _sessionState.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun setVolume(volume: Float) {
        _sessionState.update { it.copy(volume = volume.coerceIn(0f, 1f)) }
    }

    fun setMuted(muted: Boolean) {
        _sessionState.update { it.copy(isMuted = muted) }
    }

    fun release() {
        stopDiscovery()
        disconnect()
    }

    @Suppress("DEPRECATION")
    private fun resolveService(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        synchronized(resolveQueue) {
            resolveQueue.addLast(serviceInfo)
            if (isResolvingService) return
            isResolvingService = true
        }
        drainResolveQueue(manager)
    }

    @Suppress("DEPRECATION")
    private fun drainResolveQueue(manager: NsdManager) {
        val next = synchronized(resolveQueue) {
            if (resolveQueue.isEmpty()) {
                isResolvingService = false
                return
            }
            resolveQueue.removeFirst()
        }
        val started = runCatching {
            manager.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                    Log.d(TAG, "Cast resolve failed for ${info.serviceName}: $errorCode")
                    drainResolveQueue(manager)
                }

                override fun onServiceResolved(info: NsdServiceInfo) {
                    val host = info.host?.hostAddress
                    if (host != null) {
                        val device = CastDeviceInfo(
                            id = info.serviceName,
                            name = info.serviceName,
                            host = host,
                            port = info.port
                        )
                        _sessionState.update { state ->
                            val updated = state.availableDevices
                                .filterNot { it.id == device.id } + device
                            state.copy(availableDevices = updated)
                        }
                    }
                    drainResolveQueue(manager)
                }
            })
        }
        if (started.isFailure) {
            drainResolveQueue(manager)
        }
    }

    companion object {
        private const val TAG = "EchoCastPlayback"
        private const val CAST_SERVICE_TYPE = "_googlecast._tcp."
    }
}

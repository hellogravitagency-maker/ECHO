package com.spotify.clone.core.social.jam

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets

/**
 * Dual-layer nearby Jam discovery matching Spotify's mDNS (`_spotify-social-listening._tcp`)
 * architecture plus a UDP LAN beacon fallback for mobile hotspots:
 * 1. Android [NsdManager] advertising & discovering `_echo-jam._tcp.` with TXT metadata.
 * 2. Lightweight UDP broadcast beacon on [JamProtocol.UDP_DISCOVERY_PORT].
 */
class JamLanDiscovery(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val nsdManager: NsdManager? =
        appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager: WifiManager? =
        appContext.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private val _nearbySessions = MutableStateFlow<List<NearbyJamSession>>(emptyList())
    val nearbySessions: StateFlow<List<NearbyJamSession>> = _nearbySessions.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private val resolveQueue = Channel<Pair<NsdManager, NsdServiceInfo>>(Channel.UNLIMITED)
    private var resolveWorkerJob: Job? = null

    private var udpAdvertiserJob: Job? = null
    private var udpListenerJob: Job? = null
    @Volatile
    private var udpListenerSocket: DatagramSocket? = null

    @Volatile
    private var advertisedPayload: AdvertisePayload? = null

    private data class AdvertisePayload(
        val roomCode: String,
        val hostName: String,
        val port: Int,
        val trackTitle: String,
        val artistName: String,
        val participantCount: Int
    )

    fun startAdvertising(
        roomCode: String,
        hostName: String,
        port: Int,
        trackTitle: String = "",
        artistName: String = "",
        participantCount: Int = 1
    ) {
        if (port <= 0) return
        advertisedPayload = AdvertisePayload(
            roomCode = roomCode.uppercase(),
            hostName = hostName,
            port = port,
            trackTitle = trackTitle,
            artistName = artistName,
            participantCount = participantCount
        )
        registerNsdService(roomCode, hostName, port)
        startUdpAdvertiser()
    }

    fun updateAdvertisingMetadata(
        trackTitle: String,
        artistName: String,
        participantCount: Int
    ) {
        val current = advertisedPayload ?: return
        advertisedPayload = current.copy(
            trackTitle = trackTitle,
            artistName = artistName,
            participantCount = participantCount
        )
    }

    fun stopAdvertising() {
        advertisedPayload = null
        udpAdvertiserJob?.cancel()
        udpAdvertiserJob = null
        val manager = nsdManager
        val reg = registrationListener
        registrationListener = null
        if (manager != null && reg != null) {
            runCatching { manager.unregisterService(reg) }
        }
    }

    fun startDiscovery() {
        if (_isDiscovering.value) return
        _isDiscovering.value = true
        acquireMulticastLock()
        startNsdDiscovery()
        startUdpListener()
    }

    fun stopDiscovery() {
        _isDiscovering.value = false
        val manager = nsdManager
        val listener = discoveryListener
        discoveryListener = null
        if (manager != null && listener != null) {
            runCatching { manager.stopServiceDiscovery(listener) }
        }
        udpListenerJob?.cancel()
        udpListenerJob = null
        runCatching { udpListenerSocket?.close() }
        udpListenerSocket = null
        releaseMulticastLock()
    }

    fun findByRoomCode(roomCode: String): NearbyJamSession? {
        val clean = roomCode.trim().uppercase()
        return _nearbySessions.value.firstOrNull { it.roomCode.equals(clean, ignoreCase = true) }
    }

    private fun registerNsdService(roomCode: String, hostName: String, port: Int) {
        val manager = nsdManager ?: return
        registrationListener?.let { old -> runCatching { manager.unregisterService(old) } }

        val info = NsdServiceInfo().apply {
            serviceName = "EchoJam-${roomCode.uppercase()}"
            serviceType = JamProtocol.NSD_SERVICE_TYPE
            setPort(port)
            runCatching {
                setAttribute("code", roomCode.uppercase())
                setAttribute("host", hostName.take(24))
            }
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(nsdServiceInfo: NsdServiceInfo) {
                Log.d(TAG, "mDNS Jam service registered: ${nsdServiceInfo.serviceName}")
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "mDNS service registration failed with code $errorCode")
            }

            override fun onServiceUnregistered(arg0: NsdServiceInfo) = Unit

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "mDNS service unregistration failed with code $errorCode")
            }
        }
        registrationListener = listener
        runCatching {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    private fun startNsdDiscovery() {
        val manager = nsdManager ?: return
        if (discoveryListener != null) return

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType.contains("_echo-jam", ignoreCase = true)) {
                    resolveNsdService(manager, serviceInfo)
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val codeFromName = serviceInfo.serviceName.removePrefix("EchoJam-").uppercase()
                _nearbySessions.update { list ->
                    list.filterNot { it.roomCode.equals(codeFromName, ignoreCase = true) }
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                if (discoveryListener === this) {
                    discoveryListener = null
                }
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "mDNS discovery start failed: $errorCode")
                if (discoveryListener === this) {
                    discoveryListener = null
                }
                runCatching { manager.stopServiceDiscovery(this) }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                if (discoveryListener === this) {
                    discoveryListener = null
                }
            }
        }
        discoveryListener = listener
        ensureResolveWorkerStarted()
        runCatching {
            manager.discoverServices(JamProtocol.NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            if (discoveryListener === listener) {
                discoveryListener = null
            }
        }
    }

    private fun ensureResolveWorkerStarted() {
        if (resolveWorkerJob?.isActive == true) return
        resolveWorkerJob = scope.launch {
            for ((manager, info) in resolveQueue) {
                resolveNsdServiceSequential(manager, info)
            }
        }
    }

    private fun resolveNsdService(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        ensureResolveWorkerStarted()
        resolveQueue.trySend(manager to serviceInfo)
    }

    @Suppress("DEPRECATION")
    private suspend fun resolveNsdServiceSequential(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        val done = CompletableDeferred<Unit>()
        runCatching {
            manager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                    done.complete(Unit)
                }

                override fun onServiceResolved(info: NsdServiceInfo) {
                    try {
                        val hostAddr = resolveHostAddress(info) ?: return
                        val port = info.port
                        if (port <= 0) return
                        val attrs = info.attributes
                        val codeAttr = attrs["code"]?.toString(StandardCharsets.UTF_8)
                        val hostAttr = attrs["host"]?.toString(StandardCharsets.UTF_8)
                        val roomCode = (codeAttr ?: info.serviceName.removePrefix("EchoJam-")).uppercase()
                        if (roomCode.length < 4) return
                        if (advertisedPayload?.roomCode == roomCode) return

                        upsertSession(
                            NearbyJamSession(
                                roomCode = roomCode,
                                hostName = hostAttr?.ifBlank { "Echo Host" } ?: "Echo Host",
                                hostAddress = hostAddr,
                                port = port
                            )
                        )
                    } finally {
                        done.complete(Unit)
                    }
                }
            })
        }.onFailure {
            done.complete(Unit)
        }
        withTimeoutOrNull(4_000L) { done.await() }
    }

    @Suppress("DEPRECATION")
    private fun resolveHostAddress(info: NsdServiceInfo): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            info.hostAddresses.firstOrNull { !it.isLoopbackAddress && it.hostAddress?.contains(':') == false }
                ?.hostAddress?.let { return it }
        }
        return info.host?.hostAddress
    }

    private fun startUdpAdvertiser() {
        udpAdvertiserJob?.cancel()
        udpAdvertiserJob = scope.launch {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply { broadcast = true }
                while (isActive) {
                    val payload = advertisedPayload ?: break
                    val localIp = JamHostServer.resolveLocalIpv4Address()
                    if (!localIp.isNullOrBlank()) {
                        val json = JSONObject().apply {
                            put("app", "ECHO_JAM")
                            put("roomCode", payload.roomCode)
                            put("hostName", payload.hostName)
                            put("hostAddress", localIp)
                            put("port", payload.port)
                            put("trackTitle", payload.trackTitle)
                            put("artistName", payload.artistName)
                            put("participantCount", payload.participantCount)
                        }.toString().toByteArray(StandardCharsets.UTF_8)
                        val broadcastAddr = InetAddress.getByName("255.255.255.255")
                        val packet = DatagramPacket(json, json.size, broadcastAddr, JamProtocol.UDP_DISCOVERY_PORT)
                        runCatching { socket.send(packet) }
                    }
                    delay(2_000L)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "UDP advertiser stopped: ${e.message}")
            } finally {
                runCatching { socket?.close() }
            }
        }
    }

    private fun startUdpListener() {
        udpListenerJob?.cancel()
        udpListenerJob = scope.launch {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket(null).apply {
                    reuseAddress = true
                    soTimeout = 3_000
                    bind(InetSocketAddress(JamProtocol.UDP_DISCOVERY_PORT))
                }
                udpListenerSocket = socket
                val buf = ByteArray(2048)
                while (isActive && !socket.isClosed) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        socket.receive(packet)
                        val text = String(packet.data, 0, packet.length, StandardCharsets.UTF_8)
                        val json = JSONObject(text)
                        if (json.optString("app") != "ECHO_JAM") continue
                        val roomCode = json.optString("roomCode").trim().uppercase()
                        if (roomCode.length < 4) continue
                        if (advertisedPayload?.roomCode == roomCode) continue
                        val addr = json.optString("hostAddress").ifBlank { packet.address?.hostAddress.orEmpty() }
                        val port = json.optInt("port", 0)
                        if (addr.isBlank() || port <= 0) continue

                        upsertSession(
                            NearbyJamSession(
                                roomCode = roomCode,
                                hostName = json.optString("hostName", "Echo Host"),
                                hostAddress = addr,
                                port = port,
                                trackTitle = json.optString("trackTitle"),
                                artistName = json.optString("artistName"),
                                participantCount = json.optInt("participantCount", 1).coerceAtLeast(1)
                            )
                        )
                    } catch (_: java.net.SocketTimeoutException) {
                        pruneStaleSessions()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (!isActive || socket.isClosed) break
                        Log.d(TAG, "UDP discovery packet skipped: ${e.message}")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "UDP listener unavailable: ${e.message}")
            } finally {
                runCatching { socket?.close() }
                if (udpListenerSocket === socket) {
                    udpListenerSocket = null
                }
            }
        }
    }

    private fun upsertSession(session: NearbyJamSession) {
        val now = System.currentTimeMillis()
        _nearbySessions.update { list ->
            val fresh = list.filter {
                !it.roomCode.equals(session.roomCode, ignoreCase = true) &&
                    (now - it.discoveredAtMs) < SESSION_STALE_MS
            }
            (fresh + session.copy(discoveredAtMs = now)).sortedByDescending { it.discoveredAtMs }
        }
    }

    private fun pruneStaleSessions() {
        val now = System.currentTimeMillis()
        _nearbySessions.update { list ->
            list.filter { (now - it.discoveredAtMs) < SESSION_STALE_MS }
        }
    }

    private fun acquireMulticastLock() {
        runCatching {
            if (multicastLock == null) {
                multicastLock = wifiManager?.createMulticastLock("EchoJamDiscovery")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld == false) multicastLock?.acquire()
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
    }

    companion object {
        private const val TAG = "JamLanDiscovery"
        private const val SESSION_STALE_MS = 12_000L
    }
}

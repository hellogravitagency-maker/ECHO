package com.spotify.clone.core.social.jam

import android.content.Context
import android.util.Log
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.profile.UserProfileManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLSocketFactory
import com.spotify.clone.core.notifications.EchoNotificationManager

data class RemoteJamSyncEvent(
    val revision: Long,
    val track: Track?,
    val queue: List<JamQueueItem>,
    val queueIndex: Int,
    val positionMs: Long,
    val stateTimestampMs: Long,
    val clockOffsetMs: Long,
    val isPlaying: Boolean
)

/**
 * Spotify-style Listen-Together Jam Repository for ECHO.
 *
 * Supports two seamless modes:
 * 1. **Built-in Zero-Config Wi-Fi / Hotspot Hosting**: Host starts an embedded RFC 6455 WebSocket
 *    server ([JamHostServer]) and advertises via mDNS + UDP LAN beacon ([JamLanDiscovery]).
 *    Nearby friends see the Jam automatically and join with 1 tap, room code, or `echo://jam` link.
 * 2. **Optional Custom Relay (`ws://` / `wss://`)**: Connect to any external WebSocket relay server.
 */
class JamRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val localUserId = prefs.getString(KEY_USER_ID, null)
        ?: UUID.randomUUID().toString().also { prefs.edit().putString(KEY_USER_ID, it).apply() }

    private val initialName = prefs.getString(KEY_USER_NAME, null)
        ?.trim()?.takeIf { it.isNotBlank() }
        ?: UserProfileManager.getDisplayName().takeIf { it.isNotBlank() }
        ?: "Echo Listener"

    private val _roomState = MutableStateFlow(
        JamRoomState(localUserId = localUserId, localUserName = initialName)
    )
    val roomState: StateFlow<JamRoomState> = _roomState.asStateFlow()

    private val _hostCommands = MutableSharedFlow<JamHostServer.HostCommand>(extraBufferCapacity = 32)
    val hostCommands: SharedFlow<JamHostServer.HostCommand> = _hostCommands.asSharedFlow()

    private val _remoteSyncEvents = MutableSharedFlow<RemoteJamSyncEvent>(extraBufferCapacity = 32)
    val remoteSyncEvents: SharedFlow<RemoteJamSyncEvent> = _remoteSyncEvents.asSharedFlow()

    private val lanDiscovery = JamLanDiscovery(appContext)
    val nearbySessions: StateFlow<List<NearbyJamSession>> = lanDiscovery.nearbySessions
    val isDiscoveringNearby: StateFlow<Boolean> = lanDiscovery.isDiscovering

    private val trackAttributions = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()

    private val hostServer: JamHostServer = JamHostServer(
        logger = { Log.d(TAG, it) },
        onHostCommandReceived = { cmd -> _hostCommands.tryEmit(cmd) },
        onRelayBroadcast = { json ->
            if (_roomState.value.isHost) {
                when (json.optString("type")) {
                    "STATE_SYNC" -> {
                        cloudRelay.publishStateSnapshot(json)
                        syncHostMetadataFromJson(json)
                    }
                    "CHAT", "REACTION" -> {
                        cloudRelay.publishChatOrReaction(json)
                        if (json.optString("userId") != localUserId) {
                            handleIncomingMessage(json.toString())
                        }
                    }
                }
            }
        },
        onRelayDirectEvent = { _, json ->
            if (_roomState.value.isHost) {
                cloudRelay.publishEvent(json)
            }
        }
    )

    private val cloudRelay: JamCloudRelay = JamCloudRelay(
        logger = { Log.d(TAG, it) },
        onConnected = { broker ->
            Log.i(TAG, "Cloud relay connected via $broker")
            _roomState.update { it.copy(isCloudActive = true) }
            val cur = _roomState.value
            if (!cur.isHost && isCloudRelayClient && awaitingJoinAck) {
                startPingHeartbeat()
                scheduleCloudJoinAckTimeout(cur.roomCode, cur.localUserName)
            }
        },
        onMessageReceived = { json ->
            val cur = _roomState.value
            if (cur.isHost && cur.isLocalHosted) {
                hostServer.handleExternalRelayMessage(json)
                val t = json.optString("type")
                if (t == "CHAT" || t == "REACTION") {
                    handleIncomingMessage(json.toString())
                }
                syncHostRoomMetadataFromServer()
            } else if (!cur.isHost) {
                val targetId = json.optString("targetUserId")
                if (targetId.isBlank() || targetId == localUserId) {
                    handleIncomingMessage(json.toString())
                }
            }
        },
        onDisconnected = { reason ->
            val cur = _roomState.value
            if (!cur.isHost && isCloudRelayClient && cur.status != JamConnectionStatus.DISCONNECTED) {
                isCloudRelayClient = false
                val failedBeforeJoin = awaitingJoinAck || cur.status == JamConnectionStatus.CONNECTING
                awaitingJoinAck = false
                joinTimeoutJob?.cancel()
                pingJob?.cancel()
                _roomState.update {
                    it.copy(
                        roomCode = if (failedBeforeJoin) "" else it.roomCode,
                        isCloudActive = false,
                        status = JamConnectionStatus.ERROR,
                        errorMessage = reason ?: "Cloud relay disconnected"
                    )
                }
            } else {
                _roomState.update { it.copy(isCloudActive = false) }
            }
        }
    )

    private var socket: Socket? = null
    private var outputStream: OutputStream? = null
    private var readerJob: Job? = null
    private var pingJob: Job? = null
    private var cloudPruneJob: Job? = null
    private var joinTimeoutJob: Job? = null
    @Volatile private var isCloudRelayClient: Boolean = false
    private val roomGen = AtomicInteger(0)
    @Volatile private var awaitingJoinAck: Boolean = false
    @Volatile private var bestPingRttMs: Long = Long.MAX_VALUE
    private val writeLock = Any()

    fun setLocalUserName(name: String) {
        val clean = name.trim().ifBlank { "Echo Listener" }
        prefs.edit().putString(KEY_USER_NAME, clean).apply()
        _roomState.update { it.copy(localUserName = clean) }
    }

    fun clearError() {
        _roomState.update {
            if (it.errorMessage == null && it.status != JamConnectionStatus.ERROR) it
            else it.copy(
                status = if (it.status == JamConnectionStatus.ERROR) JamConnectionStatus.DISCONNECTED else it.status,
                errorMessage = null
            )
        }
    }

    fun startNearbyDiscovery() {
        lanDiscovery.startDiscovery()
    }

    fun stopNearbyDiscovery() {
        lanDiscovery.stopDiscovery()
    }

    fun createRoom(
        serverUrl: String = "",
        hostName: String = _roomState.value.localUserName,
        guestControlsEnabled: Boolean = false,
        requireHostApproval: Boolean = false,
        initialTrack: Track? = null,
        initialQueue: List<Track> = emptyList(),
        initialQueueIndex: Int = 0,
        initialPositionMs: Long = 0L,
        initialPlaying: Boolean = false
    ) {
        val cleanName = hostName.trim().ifBlank { "Host" }
        setLocalUserName(cleanName)
        val code = generateRoomCode()
        val cleanServer = serverUrl.trim()

        val initialJamQueue = initialQueue.map { track ->
            JamQueueItem(track = track, addedByUserId = localUserId, addedByName = cleanName)
        }

        if (cleanServer.isBlank()) {
            // Host locally on device AND bridge to Cloud Relay for cross-network / Emulator guests
            roomGen.incrementAndGet()
            readerJob?.cancel()
            pingJob?.cancel()
            joinTimeoutJob?.cancel()
            cloudPruneJob?.cancel()
            isCloudRelayClient = false
            awaitingJoinAck = false
            bestPingRttMs = Long.MAX_VALUE
            disconnectSocket()
            cloudRelay.stop(sendRoomEnded = false)

            val boundPort = runCatching {
                hostServer.start(
                    roomCode = code,
                    hostId = localUserId,
                    hostName = cleanName,
                    guestControlsEnabled = guestControlsEnabled,
                    requireHostApproval = requireHostApproval,
                    initialTrack = initialTrack,
                    initialQueue = initialJamQueue,
                    initialQueueIndex = initialQueueIndex,
                    initialPositionMs = initialPositionMs,
                    initialPlaying = initialPlaying
                )
            }.getOrElse { err ->
                Log.e(TAG, "Failed to start Jam host server", err)
                _roomState.update {
                    it.copy(status = JamConnectionStatus.ERROR, errorMessage = "Unable to start local Jam server: ${err.message}")
                }
                return
            }

            val hostIp = JamHostServer.resolveLocalIpv4Address() ?: "127.0.0.1"
            lanDiscovery.startAdvertising(
                roomCode = code,
                hostName = cleanName,
                port = boundPort,
                trackTitle = initialTrack?.title.orEmpty(),
                artistName = initialTrack?.artistName.orEmpty(),
                participantCount = 1
            )

            _roomState.value = JamRoomState(
                roomCode = code,
                hostId = localUserId,
                hostName = cleanName,
                hostAddress = hostIp,
                hostPort = boundPort,
                serverUrl = "ws://$hostIp:$boundPort/ws",
                isLocalHosted = true,
                isCloudActive = false,
                localUserId = localUserId,
                localUserName = cleanName,
                isHost = true,
                status = JamConnectionStatus.CONNECTED,
                participationMode = JamParticipationMode.LISTEN_ALONG,
                guestControlsEnabled = guestControlsEnabled,
                requireHostApproval = requireHostApproval,
                participants = listOf(JamParticipant(localUserId, cleanName, isHost = true)),
                currentTrack = initialTrack,
                queue = initialJamQueue,
                queueIndex = initialQueueIndex,
                positionMs = initialPositionMs,
                stateTimestampMs = System.currentTimeMillis(),
                isPlaying = initialPlaying,
                revision = 1L
            )

            cloudRelay.start(
                roomCode = code,
                localUserId = localUserId,
                isHost = true,
                initialStateJson = hostServer.getSnapshotForHost()
            )
            EchoNotificationManager.showJamRoomCreated(appContext, cleanName, code)
            cloudPruneJob = scope.launch {
                while (isActive) {
                    delay(15_000L)
                    hostServer.pruneStaleCloudGuests()
                    syncHostRoomMetadataFromServer()
                }
            }
        } else {
            hostServer.stop()
            lanDiscovery.stopAdvertising()
            cloudRelay.stop(sendRoomEnded = false)
            isCloudRelayClient = false
            connectAndEnterRoom(
                serverUrl = cleanServer,
                roomCode = code,
                userName = cleanName,
                isHost = true,
                initialTrack = initialTrack
            )
        }
    }

    fun joinNearbySession(
        session: NearbyJamSession,
        userName: String = _roomState.value.localUserName
    ) {
        val cleanName = userName.trim().ifBlank { "Listener" }
        setLocalUserName(cleanName)
        hostServer.stop()
        lanDiscovery.stopAdvertising()
        cloudRelay.stop(sendRoomEnded = false)
        connectAndEnterRoom(
            serverUrl = "ws://${session.hostAddress}:${session.port}/ws",
            roomCode = session.roomCode,
            userName = cleanName,
            isHost = false,
            initialTrack = null,
            hostAddress = session.hostAddress,
            hostPort = session.port,
            fallbackToCloudRelay = true
        )
    }

    fun joinRoom(
        roomCodeOrInvite: String,
        serverUrl: String = "",
        userName: String = _roomState.value.localUserName
    ) {
        val cleanName = userName.trim().ifBlank { "Listener" }
        val target = JamProtocol.parseInviteInput(roomCodeOrInvite)
        if (target == null) {
            _roomState.update {
                it.copy(
                    status = JamConnectionStatus.ERROR,
                    errorMessage = "Enter a valid room code or Jam invite link"
                )
            }
            return
        }

        setLocalUserName(cleanName)
        hostServer.stop()
        lanDiscovery.stopAdvertising()
        cloudRelay.stop(sendRoomEnded = false)

        when {
            !target.customServerUrl.isNullOrBlank() -> {
                connectAndEnterRoom(
                    serverUrl = target.customServerUrl,
                    roomCode = target.roomCode,
                    userName = cleanName,
                    isHost = false,
                    initialTrack = null,
                    hostAddress = target.host.orEmpty(),
                    hostPort = target.port ?: 0,
                    fallbackToCloudRelay = false
                )
            }
            !target.host.isNullOrBlank() && target.port != null -> {
                connectAndEnterRoom(
                    serverUrl = "ws://${target.host}:${target.port}/ws",
                    roomCode = target.roomCode,
                    userName = cleanName,
                    isHost = false,
                    initialTrack = null,
                    hostAddress = target.host,
                    hostPort = target.port,
                    fallbackToCloudRelay = true
                )
            }
            else -> {
                val nearby = lanDiscovery.findByRoomCode(target.roomCode)
                if (nearby != null) {
                    connectAndEnterRoom(
                        serverUrl = "ws://${nearby.hostAddress}:${nearby.port}/ws",
                        roomCode = target.roomCode,
                        userName = cleanName,
                        isHost = false,
                        initialTrack = null,
                        hostAddress = nearby.hostAddress,
                        hostPort = nearby.port,
                        fallbackToCloudRelay = true
                    )
                } else if (serverUrl.isNotBlank()) {
                    connectAndEnterRoom(
                        serverUrl = serverUrl.trim(),
                        roomCode = target.roomCode,
                        userName = cleanName,
                        isHost = false,
                        initialTrack = null,
                        fallbackToCloudRelay = false
                    )
                } else {
                    // Cross-network / Emulator / Mobile Data: connect via encrypted Cloud Relay using room code
                    connectViaCloudRelay(target.roomCode, cleanName)
                }
            }
        }
    }

    fun leaveRoom() {
        val leaveGen = roomGen.incrementAndGet()
        val wasLocalHosted = _roomState.value.isLocalHosted
        val wasHost = _roomState.value.isHost
        val wasCloudGuest = isCloudRelayClient
        val roomCode = _roomState.value.roomCode
        val savedName = _roomState.value.localUserName
        val oldSocket = socket
        val oldOut = outputStream

        readerJob?.cancel()
        pingJob?.cancel()
        joinTimeoutJob?.cancel()
        cloudPruneJob?.cancel()
        socket = null
        outputStream = null
        isCloudRelayClient = false
        awaitingJoinAck = false
        bestPingRttMs = Long.MAX_VALUE
        trackAttributions.clear()
        _roomState.value = JamRoomState(localUserId = localUserId, localUserName = savedName)

        scope.launch {
            if (wasCloudGuest) {
                runCatching {
                    cloudRelay.publishCommand(JSONObject().apply {
                        put("type", "LEAVE")
                        put("roomCode", roomCode)
                        put("userId", localUserId)
                    })
                }
            } else if (!wasLocalHosted && oldOut != null) {
                runCatching {
                    val payload = JSONObject().apply {
                        put("type", if (wasHost) "END_JAM" else "LEAVE")
                        put("roomCode", roomCode)
                        put("userId", localUserId)
                    }.toString().toByteArray(StandardCharsets.UTF_8)
                    JamWebSocketCodec.writeFrame(oldOut, JamWebSocketCodec.OPCODE_TEXT, payload, maskPayload = true)
                }
            }
            runCatching { oldOut?.close() }
            runCatching { oldSocket?.close() }
            if (roomGen.get() == leaveGen) {
                cloudRelay.stop(sendRoomEnded = wasHost && wasLocalHosted)
                if (wasLocalHosted) {
                    hostServer.stop()
                    lanDiscovery.stopAdvertising()
                }
            }
        }
    }

    fun rememberQueueAttribution(item: JamQueueItem) {
        trackAttributions[item.track.id] = item.addedByUserId to item.addedByName
    }

    /** Called by Host's MusicController whenever local playback or queue changes. */
    fun publishHostPlaybackState(
        track: Track?,
        queue: List<Track>,
        queueIndex: Int,
        positionMs: Long,
        isPlaying: Boolean
    ) {
        val state = _roomState.value
        if (state.status != JamConnectionStatus.CONNECTED || !state.isHost) return

        val existingById = state.queue.associateBy { it.track.id }
        val jamQueue = queue.map { t ->
            val attr = trackAttributions[t.id]
            existingById[t.id]?.copy(track = t)
                ?: JamQueueItem(
                    track = t,
                    addedByUserId = attr?.first ?: localUserId,
                    addedByName = attr?.second ?: state.localUserName
                )
        }
        val now = System.currentTimeMillis()
        val sameTrack = (track?.id ?: state.currentTrack?.id) == state.currentTrack?.id &&
            (track?.mediaUri ?: state.currentTrack?.mediaUri) == state.currentTrack?.mediaUri
        val samePlaying = isPlaying == state.isPlaying
        val sameQueue = jamQueue.size == state.queue.size &&
            jamQueue.indices.all { jamQueue[it].track.id == state.queue[it].track.id } &&
            queueIndex == state.queueIndex
        val expectedPos = JamProtocol.extrapolatePositionMs(
            state.positionMs, state.stateTimestampMs, state.isPlaying, 0L, now
        )
        if (sameTrack && samePlaying && sameQueue &&
            (now - state.stateTimestampMs) < 500L &&
            kotlin.math.abs(positionMs - expectedPos) < 300L
        ) {
            return
        }
        val nextRev = state.revision + 1L

        _roomState.update {
            it.copy(
                currentTrack = track ?: it.currentTrack,
                queue = jamQueue,
                queueIndex = queueIndex,
                positionMs = positionMs.coerceAtLeast(0L),
                stateTimestampMs = now,
                isPlaying = isPlaying,
                revision = nextRev
            )
        }

        if (state.isLocalHosted) {
            hostServer.updateHostPlaybackState(track, jamQueue, queueIndex, positionMs, isPlaying)
            lanDiscovery.updateAdvertisingMetadata(
                trackTitle = track?.title.orEmpty(),
                artistName = track?.artistName.orEmpty(),
                participantCount = state.participants.size.coerceAtLeast(1)
            )
            // Keep participant/pending request list fresh in host UI from server snapshot
            syncHostRoomMetadataFromServer()
        } else {
            scope.launch {
                sendJson(JSONObject().apply {
                    put("type", "SYNC_PLAYBACK")
                    put("roomCode", state.roomCode)
                    put("userId", localUserId)
                    put("positionMs", positionMs.coerceAtLeast(0L))
                    put("stateTimestampMs", now)
                    put("isPlaying", isPlaying)
                    put("queueIndex", queueIndex)
                    put("queue", JamProtocol.queueToJson(jamQueue))
                    if (track != null) put("track", JamProtocol.trackToJson(track))
                })
            }
        }
    }

    /** Backwards-compatible helper preserved for existing callers. */
    fun syncPlayback(track: Track?, positionMs: Long, isPlaying: Boolean) {
        val state = _roomState.value
        if (state.isHost) {
            publishHostPlaybackState(
                track = track,
                queue = state.queue.map { it.track },
                queueIndex = state.queueIndex,
                positionMs = positionMs,
                isPlaying = isPlaying
            )
        } else if (track != null) {
            requestPlayTrack(track, positionMs)
        } else {
            requestTogglePlay(isPlaying, positionMs)
        }
    }

    fun requestPlayTrack(track: Track, positionMs: Long = 0L) {
        val state = _roomState.value
        if (state.status != JamConnectionStatus.CONNECTED) return
        if (!state.canControlPlayback) {
            setTransientError("Host enabled queue-only mode")
            return
        }
        if (state.isHost) {
            _hostCommands.tryEmit(JamHostServer.HostCommand.RequestPlayTrack(track, positionMs))
        } else {
            sendPlaybackAction("PLAY_TRACK", track = track, positionMs = positionMs)
        }
    }

    fun requestTogglePlay(isPlaying: Boolean, positionMs: Long) {
        val state = _roomState.value
        if (state.status != JamConnectionStatus.CONNECTED) return
        if (!state.canControlPlayback) {
            setTransientError("Host enabled queue-only mode")
            return
        }
        if (state.isHost) {
            _hostCommands.tryEmit(JamHostServer.HostCommand.RequestTogglePlay(isPlaying, positionMs))
        } else {
            sendPlaybackAction("TOGGLE_PLAY", isPlaying = isPlaying, positionMs = positionMs)
        }
    }

    fun requestSeek(positionMs: Long) {
        val state = _roomState.value
        if (state.status != JamConnectionStatus.CONNECTED) return
        if (!state.canControlPlayback) {
            setTransientError("Host enabled queue-only mode")
            return
        }
        if (state.isHost) {
            _hostCommands.tryEmit(JamHostServer.HostCommand.RequestSeek(positionMs))
        } else {
            sendPlaybackAction("SEEK", positionMs = positionMs)
        }
    }

    fun requestSkipNext() {
        val state = _roomState.value
        if (state.status != JamConnectionStatus.CONNECTED) return
        if (!state.canControlPlayback) {
            setTransientError("Host enabled queue-only mode")
            return
        }
        if (state.isHost) {
            _hostCommands.tryEmit(JamHostServer.HostCommand.RequestSkipNext)
        } else {
            sendPlaybackAction("SKIP_NEXT")
        }
    }

    fun requestSkipPrevious() {
        val state = _roomState.value
        if (state.status != JamConnectionStatus.CONNECTED) return
        if (!state.canControlPlayback) {
            setTransientError("Host enabled queue-only mode")
            return
        }
        if (state.isHost) {
            _hostCommands.tryEmit(JamHostServer.HostCommand.RequestSkipPrevious)
        } else {
            sendPlaybackAction("SKIP_PREV")
        }
    }

    fun requestAddToQueue(track: Track, playNext: Boolean = false) {
        val state = _roomState.value
        if (state.status != JamConnectionStatus.CONNECTED) return
        val item = JamQueueItem(
            track = track,
            addedByUserId = localUserId,
            addedByName = state.localUserName
        )
        if (state.isHost) {
            _hostCommands.tryEmit(JamHostServer.HostCommand.RequestQueueAdd(item, playNext))
        } else {
            scope.launch {
                sendJson(JSONObject().apply {
                    put("type", "QUEUE_ADD")
                    put("roomCode", state.roomCode)
                    put("userId", localUserId)
                    put("userName", state.localUserName)
                    put("slotId", item.slotId)
                    put("playNext", playNext)
                    put("track", JamProtocol.trackToJson(track))
                })
            }
        }
    }

    fun requestRemoveFromQueue(index: Int) {
        val state = _roomState.value
        if (state.status != JamConnectionStatus.CONNECTED) return
        val item = state.queue.getOrNull(index)
        val allowed = state.isHost || state.guestControlsEnabled || item?.addedByUserId == localUserId
        if (!allowed) {
            setTransientError("You can only remove songs you added in queue-only mode")
            return
        }
        if (state.isHost) {
            _hostCommands.tryEmit(JamHostServer.HostCommand.RequestQueueRemove(index))
        } else {
            scope.launch {
                sendJson(JSONObject().apply {
                    put("type", "QUEUE_REMOVE")
                    put("roomCode", state.roomCode)
                    put("userId", localUserId)
                    put("index", index)
                })
            }
        }
    }

    fun requestMoveQueueItem(fromIndex: Int, toIndex: Int) {
        val state = _roomState.value
        if (state.status != JamConnectionStatus.CONNECTED || !state.canControlPlayback) return
        if (state.isHost) {
            _hostCommands.tryEmit(JamHostServer.HostCommand.RequestQueueMove(fromIndex, toIndex))
        } else {
            scope.launch {
                sendJson(JSONObject().apply {
                    put("type", "QUEUE_MOVE")
                    put("roomCode", state.roomCode)
                    put("userId", localUserId)
                    put("fromIndex", fromIndex)
                    put("toIndex", toIndex)
                })
            }
        }
    }

    fun setGuestControlsEnabled(enabled: Boolean) {
        val state = _roomState.value
        if (!state.isHost) return
        _roomState.update { it.copy(guestControlsEnabled = enabled) }
        if (state.isLocalHosted) {
            hostServer.updateHostConfig(enabled, state.requireHostApproval)
        } else if (outputStream != null) {
            scope.launch {
                sendJson(JSONObject().apply {
                    put("type", "SET_HOST_CONFIG")
                    put("roomCode", state.roomCode)
                    put("userId", localUserId)
                    put("guestControlsEnabled", enabled)
                    put("requireHostApproval", state.requireHostApproval)
                })
            }
        }
    }

    fun setRequireHostApproval(enabled: Boolean) {
        val state = _roomState.value
        if (!state.isHost) return
        _roomState.update { it.copy(requireHostApproval = enabled) }
        if (state.isLocalHosted) {
            hostServer.updateHostConfig(state.guestControlsEnabled, enabled)
        } else if (outputStream != null) {
            scope.launch {
                sendJson(JSONObject().apply {
                    put("type", "SET_HOST_CONFIG")
                    put("roomCode", state.roomCode)
                    put("userId", localUserId)
                    put("guestControlsEnabled", state.guestControlsEnabled)
                    put("requireHostApproval", enabled)
                })
            }
        }
    }

    fun approveJoinRequest(userId: String) {
        val state = _roomState.value
        if (!state.isHost || !state.isLocalHosted) return
        hostServer.approveJoinRequest(userId)
        syncHostRoomMetadataFromServer()
    }

    fun rejectJoinRequest(userId: String) {
        val state = _roomState.value
        if (!state.isHost || !state.isLocalHosted) return
        hostServer.rejectJoinRequest(userId)
        syncHostRoomMetadataFromServer()
    }

    fun rejectAllJoinRequests() {
        val state = _roomState.value
        if (!state.isHost || !state.isLocalHosted) return
        hostServer.rejectAllJoinRequests()
        syncHostRoomMetadataFromServer()
    }

    fun kickParticipant(userId: String) {
        val state = _roomState.value
        if (!state.isHost || !state.isLocalHosted) return
        hostServer.kickParticipant(userId)
        syncHostRoomMetadataFromServer()
    }

    fun setParticipationMode(mode: JamParticipationMode) {
        _roomState.update { it.copy(participationMode = mode) }
    }

    fun setVideoEnabled(enabled: Boolean) {
        val state = _roomState.value
        if (state.status != JamConnectionStatus.CONNECTED) return
        if (!state.canControlPlayback) {
            setTransientError("Host enabled queue-only mode")
            return
        }
        _roomState.update { it.copy(isVideoEnabled = enabled) }
        if (state.isHost) {
            if (state.isLocalHosted) {
                hostServer.updateVideoEnabled(enabled)
            } else if (outputStream != null) {
                scope.launch {
                    sendJson(JSONObject().apply {
                        put("type", "SET_VIDEO")
                        put("roomCode", state.roomCode)
                        put("userId", localUserId)
                        put("enabled", enabled)
                    })
                }
            }
        } else {
            scope.launch {
                sendJson(JSONObject().apply {
                    put("type", "SET_VIDEO")
                    put("roomCode", state.roomCode)
                    put("userId", localUserId)
                    put("enabled", enabled)
                })
            }
        }
    }

    fun sendChatMessage(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        val state = _roomState.value
        val sender = state.localUserName
        appendChatMessage(JamChatMessage(senderId = localUserId, senderName = sender, text = clean, isReaction = false))

        if (state.status == JamConnectionStatus.CONNECTED) {
            if (state.isLocalHosted && state.isHost) {
                hostServer.broadcastChat(localUserId, sender, clean)
            } else {
                scope.launch {
                    sendJson(JSONObject().apply {
                        put("type", "CHAT")
                        put("roomCode", state.roomCode)
                        put("userId", localUserId)
                        put("senderName", sender)
                        put("text", clean)
                    })
                }
            }
        }
    }

    fun sendReaction(emoji: String) {
        val state = _roomState.value
        val sender = state.localUserName
        appendChatMessage(JamChatMessage(senderId = localUserId, senderName = sender, text = emoji, isReaction = true))

        if (state.status == JamConnectionStatus.CONNECTED) {
            if (state.isLocalHosted && state.isHost) {
                hostServer.broadcastReaction(localUserId, sender, emoji)
            } else {
                scope.launch {
                    sendJson(JSONObject().apply {
                        put("type", "REACTION")
                        put("roomCode", state.roomCode)
                        put("userId", localUserId)
                        put("senderName", sender)
                        put("emoji", emoji)
                    })
                }
            }
        }
    }

    fun buildCurrentInviteLink(): String {
        val s = _roomState.value
        return JamProtocol.buildInviteLink(
            roomCode = s.roomCode,
            host = s.hostAddress,
            port = s.hostPort,
            serverUrl = if (s.isLocalHosted) "" else s.serverUrl
        )
    }

    private fun syncHostRoomMetadataFromServer() {
        val snap = hostServer.getSnapshotForHost() ?: return
        syncHostMetadataFromJson(snap)
    }

    private fun syncHostMetadataFromJson(snap: JSONObject) {
        val participants = parseParticipants(snap.optJSONArray("participants"))
        val pending = parsePendingRequests(snap.optJSONArray("pendingRequests"))
        val videoEnabled = snap.optBoolean("isVideoEnabled", _roomState.value.isVideoEnabled)
        _roomState.update {
            it.copy(
                participants = if (participants.isNotEmpty()) participants else it.participants,
                pendingJoinRequests = pending,
                isVideoEnabled = videoEnabled
            )
        }
        val currentTrack = _roomState.value.currentTrack
        lanDiscovery.updateAdvertisingMetadata(
            trackTitle = currentTrack?.title.orEmpty(),
            artistName = currentTrack?.artistName.orEmpty(),
            participantCount = participants.size.coerceAtLeast(1)
        )
    }

    private fun sendPlaybackAction(
        action: String,
        track: Track? = null,
        isPlaying: Boolean? = null,
        positionMs: Long? = null
    ) {
        val state = _roomState.value
        scope.launch {
            sendJson(JSONObject().apply {
                put("type", "REQUEST_PLAYBACK")
                put("roomCode", state.roomCode)
                put("userId", localUserId)
                put("action", action)
                if (track != null) put("track", JamProtocol.trackToJson(track))
                if (isPlaying != null) put("isPlaying", isPlaying)
                if (positionMs != null) put("positionMs", positionMs.coerceAtLeast(0L))
            })
        }
    }

    private fun connectAndEnterRoom(
        serverUrl: String,
        roomCode: String,
        userName: String,
        isHost: Boolean,
        initialTrack: Track?,
        hostAddress: String = "",
        hostPort: Int = 0,
        fallbackToCloudRelay: Boolean = false
    ) {
        readerJob?.cancel()
        pingJob?.cancel()
        joinTimeoutJob?.cancel()
        isCloudRelayClient = false
        awaitingJoinAck = !isHost
        bestPingRttMs = Long.MAX_VALUE
        disconnectSocket()

        _roomState.update {
            it.copy(
                roomCode = roomCode,
                hostId = if (isHost) localUserId else "",
                hostName = if (isHost) userName else "",
                hostAddress = hostAddress,
                hostPort = hostPort,
                serverUrl = serverUrl,
                isLocalHosted = false,
                isCloudActive = false,
                localUserId = localUserId,
                localUserName = userName,
                isHost = isHost,
                status = JamConnectionStatus.CONNECTING,
                isVideoEnabled = false,
                participants = listOf(JamParticipant(localUserId, userName, isHost)),
                pendingJoinRequests = emptyList(),
                currentTrack = initialTrack,
                queue = emptyList(),
                queueIndex = 0,
                positionMs = 0L,
                stateTimestampMs = 0L,
                clockOffsetMs = 0L,
                isPlaying = false,
                revision = 0L,
                chatMessages = emptyList(),
                errorMessage = null
            )
        }

        val sessionGen = roomGen.incrementAndGet()
        readerJob = scope.launch {
            var handshakeCompleted = false
            try {
                val uri = URI(serverUrl.trim())
                val isSecure = uri.scheme.equals("wss", ignoreCase = true) ||
                    uri.scheme.equals("https", ignoreCase = true)
                val host = uri.host ?: throw IllegalArgumentException("Invalid WebSocket URL")
                val port = if (uri.port > 0) uri.port else if (isSecure) 443 else 80
                val path = buildString {
                    append(uri.rawPath?.takeIf { it.isNotBlank() } ?: "/")
                    if (!uri.rawQuery.isNullOrBlank()) append("?").append(uri.rawQuery)
                }

                val connectTimeout = if (fallbackToCloudRelay) LAN_FALLBACK_TIMEOUT_MS else CONNECT_TIMEOUT_MS
                val tcp = Socket()
                val rawSocket = try {
                    tcp.connect(InetSocketAddress(host, port), connectTimeout)
                    if (isSecure) {
                        (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(tcp, host, port, true)
                    } else {
                        tcp
                    }
                } catch (e: Exception) {
                    runCatching { tcp.close() }
                    throw e
                }
                rawSocket.soTimeout = 0
                socket = rawSocket

                val out = rawSocket.getOutputStream()
                val input = BufferedInputStream(rawSocket.getInputStream())
                outputStream = out

                JamWebSocketCodec.performClientHandshake(out, input, host, port, path)
                handshakeCompleted = true

                sendJson(JSONObject().apply {
                    put("type", if (isHost) "CREATE" else "JOIN")
                    put("roomCode", roomCode)
                    put("userId", localUserId)
                    put("userName", userName)
                })

                startPingHeartbeat()

                while (isActive && rawSocket.isConnected && !rawSocket.isClosed) {
                    val frame = JamWebSocketCodec.readMessage(input) ?: break
                    when (frame.opcode) {
                        JamWebSocketCodec.OPCODE_TEXT -> handleIncomingMessage(frame.payloadText)
                        JamWebSocketCodec.OPCODE_CLOSE -> break
                        JamWebSocketCodec.OPCODE_PING -> sendFrame(JamWebSocketCodec.OPCODE_PONG, frame.payloadBytes)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (roomGen.get() != sessionGen) return@launch
                Log.w(TAG, "Jam WebSocket error: ${e.message}")
                if (!handshakeCompleted && fallbackToCloudRelay && !isHost) {
                    Log.i(TAG, "LAN unreachable, switching Jam guest to Cloud Relay for $roomCode")
                    disconnectSocket()
                    connectViaCloudRelay(roomCode, userName)
                    return@launch
                }
                val currentStatus = _roomState.value.status
                val failedBeforeJoin = awaitingJoinAck || currentStatus == JamConnectionStatus.CONNECTING
                awaitingJoinAck = false
                if (currentStatus != JamConnectionStatus.DISCONNECTED) {
                    _roomState.update {
                        it.copy(
                            roomCode = if (failedBeforeJoin) "" else it.roomCode,
                            status = JamConnectionStatus.ERROR,
                            errorMessage = if (failedBeforeJoin) {
                                "Room $roomCode not found or unreachable"
                            } else {
                                e.message ?: "Connection lost"
                            }
                        )
                    }
                }
            } finally {
                pingJob?.cancel()
                disconnectSocket()
            }
        }
    }

    private fun connectViaCloudRelay(roomCode: String, userName: String) {
        readerJob?.cancel()
        pingJob?.cancel()
        joinTimeoutJob?.cancel()
        disconnectSocket()
        isCloudRelayClient = true
        awaitingJoinAck = true
        bestPingRttMs = Long.MAX_VALUE

        val cleanCode = roomCode.trim().uppercase()
        _roomState.update {
            it.copy(
                roomCode = cleanCode,
                hostId = "",
                hostName = "",
                hostAddress = "",
                hostPort = 0,
                serverUrl = "",
                isLocalHosted = false,
                isCloudActive = false,
                localUserId = localUserId,
                localUserName = userName,
                isHost = false,
                status = JamConnectionStatus.CONNECTING,
                isVideoEnabled = false,
                participants = listOf(JamParticipant(localUserId, userName, isHost = false)),
                pendingJoinRequests = emptyList(),
                currentTrack = null,
                queue = emptyList(),
                queueIndex = 0,
                positionMs = 0L,
                stateTimestampMs = 0L,
                clockOffsetMs = 0L,
                isPlaying = false,
                revision = 0L,
                chatMessages = emptyList(),
                errorMessage = null
            )
        }

        val joinPayload = JSONObject().apply {
            put("type", "JOIN")
            put("roomCode", cleanCode)
            put("userId", localUserId)
            put("userName", userName)
        }

        cloudRelay.start(
            roomCode = cleanCode,
            localUserId = localUserId,
            isHost = false,
            initialJoinJson = joinPayload
        )

        joinTimeoutJob = scope.launch {
            delay(12_000L)
            val cur = _roomState.value
            if (isCloudRelayClient && cur.status == JamConnectionStatus.CONNECTING) {
                isCloudRelayClient = false
                awaitingJoinAck = false
                pingJob?.cancel()
                cloudRelay.stop(sendRoomEnded = false)
                _roomState.update {
                    it.copy(
                        roomCode = "",
                        isCloudActive = false,
                        status = JamConnectionStatus.ERROR,
                        errorMessage = if (it.isCloudActive) {
                            "Room $cleanCode not found. Check the code and ask the host to start a Jam first."
                        } else {
                            "Unable to reach Jam relay. Check your internet connection."
                        }
                    )
                }
            }
        }
    }

    private fun scheduleCloudJoinAckTimeout(roomCode: String, userName: String) {
        val cleanCode = roomCode.trim().uppercase()
        joinTimeoutJob?.cancel()
        joinTimeoutJob = scope.launch {
            delay(2_000L)
            if (isCloudRelayClient && awaitingJoinAck && _roomState.value.status == JamConnectionStatus.CONNECTING) {
                cloudRelay.publishCommand(JSONObject().apply {
                    put("type", "JOIN")
                    put("roomCode", cleanCode)
                    put("userId", localUserId)
                    put("userName", userName)
                })
            }
            delay(4_000L)
            val cur = _roomState.value
            if (isCloudRelayClient && cur.status == JamConnectionStatus.CONNECTING) {
                isCloudRelayClient = false
                awaitingJoinAck = false
                pingJob?.cancel()
                cloudRelay.stop(sendRoomEnded = false)
                _roomState.update {
                    it.copy(
                        roomCode = "",
                        isCloudActive = false,
                        status = JamConnectionStatus.ERROR,
                        errorMessage = "Room $cleanCode not found. Check the code and ask the host to start a Jam first."
                    )
                }
            }
        }
    }

    private fun startPingHeartbeat() {
        pingJob?.cancel()
        pingJob = scope.launch {
            while (isActive) {
                runCatching {
                    sendJson(JSONObject().apply {
                        put("type", "PING")
                        put("userId", localUserId)
                        put("t1", System.currentTimeMillis())
                    })
                }
                delay(PING_INTERVAL_MS)
            }
        }
    }

    private fun handleIncomingMessage(text: String) {
        try {
            val json = JSONObject(text)
            when (json.optString("type")) {
                "WELCOME" -> {
                    joinTimeoutJob?.cancel()
                    awaitingJoinAck = false
                    val serverNow = json.optLong("serverTimeMs", 0L)
                    val offset = if (serverNow > 0L) serverNow - System.currentTimeMillis() else _roomState.value.clockOffsetMs
                    _roomState.update {
                        it.copy(
                            status = JamConnectionStatus.CONNECTED,
                            isHost = json.optBoolean("isHost", it.isHost),
                            clockOffsetMs = offset,
                            errorMessage = null
                        )
                    }
                    // Calibrate RTT clock offset right after join
                    if (!_roomState.value.isHost) {
                        scope.launch {
                            runCatching {
                                sendJson(JSONObject().apply {
                                    put("type", "PING")
                                    put("userId", localUserId)
                                    put("t1", System.currentTimeMillis())
                                })
                            }
                        }
                        val hostName = _roomState.value.hostName.ifBlank { "Host" }
                        EchoNotificationManager.showJamEvent(appContext, "You joined $hostName's Jam session")
                    }
                }
                "JOIN_PENDING" -> {
                    joinTimeoutJob?.cancel()
                    awaitingJoinAck = false
                    val pendingHost = json.optString("hostName", _roomState.value.hostName).ifBlank { "Host" }
                    _roomState.update {
                        it.copy(
                            status = JamConnectionStatus.AWAITING_APPROVAL,
                            hostName = pendingHost,
                            errorMessage = null
                        )
                    }
                    EchoNotificationManager.showJamEvent(appContext, "Waiting for $pendingHost to approve your Jam request")
                }
                "JOIN_REJECTED", "KICKED", "ROOM_ENDED" -> {
                    val reason = json.optString("reason", "Session ended")
                    val savedName = _roomState.value.localUserName
                    val wasGuest = !_roomState.value.isHost
                    isCloudRelayClient = false
                    awaitingJoinAck = false
                    joinTimeoutJob?.cancel()
                    pingJob?.cancel()
                    disconnectSocket()
                    cloudRelay.stop(sendRoomEnded = false)
                    _roomState.value = JamRoomState(
                        localUserId = localUserId,
                        localUserName = savedName,
                        status = JamConnectionStatus.ERROR,
                        errorMessage = reason
                    )
                    if (wasGuest) {
                        EchoNotificationManager.showJamEvent(appContext, "Jam session ended: $reason")
                    }
                }
                "PONG" -> {
                    val t1 = json.optLong("t1", 0L)
                    val serverTime = json.optLong("serverTimeMs", 0L)
                    val t2 = System.currentTimeMillis()
                    if (t1 > 0L && serverTime > 0L) {
                        val rtt = (t2 - t1).coerceAtLeast(0L)
                        val sampleOffset = JamProtocol.computeClockOffsetMs(t1, serverTime, t2)
                        val prevBest = bestPingRttMs
                        if (prevBest == Long.MAX_VALUE || rtt <= prevBest * 2L) {
                            if (rtt < prevBest) bestPingRttMs = rtt
                            val prevOffset = _roomState.value.clockOffsetMs
                            val smoothed = if (prevBest == Long.MAX_VALUE || prevOffset == 0L) {
                                sampleOffset
                            } else {
                                (prevOffset + sampleOffset) / 2L
                            }
                            _roomState.update { it.copy(clockOffsetMs = smoothed) }
                        }
                    }
                }
                "STATE_SYNC" -> handleStateSync(json)
                "SYNC_PLAYBACK" -> {
                    if (json.optString("userId") == localUserId) return
                    val pos = json.optLong("positionMs", 0L)
                    val ts = json.optLong("stateTimestampMs", System.currentTimeMillis())
                    val playing = json.optBoolean("isPlaying", false)
                    val parsedTrack = JamProtocol.parseTrackJson(json.optJSONObject("track"))
                    val queue = JamProtocol.parseQueueJson(json.optJSONArray("queue"))
                    val queueIndex = json.optInt("queueIndex", 0)
                    val nextRev = _roomState.value.revision + 1L
                    _roomState.update {
                        it.copy(
                            status = JamConnectionStatus.CONNECTED,
                            currentTrack = parsedTrack ?: it.currentTrack,
                            queue = if (queue.isNotEmpty()) queue else it.queue,
                            queueIndex = queueIndex,
                            positionMs = pos,
                            stateTimestampMs = ts,
                            isPlaying = playing,
                            revision = nextRev
                        )
                    }
                    _remoteSyncEvents.tryEmit(
                        RemoteJamSyncEvent(
                            revision = nextRev,
                            track = parsedTrack ?: _roomState.value.currentTrack,
                            queue = _roomState.value.queue,
                            queueIndex = queueIndex,
                            positionMs = pos,
                            stateTimestampMs = ts,
                            clockOffsetMs = _roomState.value.clockOffsetMs,
                            isPlaying = playing
                        )
                    )
                }
                "CHAT" -> {
                    val uid = json.optString("userId")
                    if (uid == localUserId) return
                    val senderName = json.optString("senderName", "Guest")
                    val chatText = json.optString("text", "")
                    appendChatMessage(
                        JamChatMessage(
                            senderId = uid,
                            senderName = senderName,
                            text = chatText,
                            timestampMs = json.optLong("timestampMs", System.currentTimeMillis()),
                            isReaction = false
                        )
                    )
                    if (chatText.isNotBlank()) {
                        EchoNotificationManager.showJamChatMessage(appContext, senderName, chatText, isReaction = false)
                    }
                }
                "REACTION" -> {
                    val uid = json.optString("userId")
                    if (uid == localUserId) return
                    val senderName = json.optString("senderName", "Guest")
                    val emoji = json.optString("emoji", "🔥")
                    appendChatMessage(
                        JamChatMessage(
                            senderId = uid,
                            senderName = senderName,
                            text = emoji,
                            timestampMs = json.optLong("timestampMs", System.currentTimeMillis()),
                            isReaction = true
                        )
                    )
                    EchoNotificationManager.showJamChatMessage(appContext, senderName, emoji, isReaction = true)
                }
                "PARTICIPANTS" -> {
                    val list = parseParticipants(json.optJSONArray("participants"))
                    if (list.isNotEmpty()) {
                        val prevCount = _roomState.value.participants.size
                        _roomState.update { it.copy(participants = list) }
                        // Notify host when a new participant joins
                        if (_roomState.value.isHost && list.size > prevCount) {
                            val newGuest = list.lastOrNull { p -> !p.isHost }
                            if (newGuest != null) {
                                EchoNotificationManager.showJamEvent(
                                    appContext,
                                    "${newGuest.displayName} joined your Jam (${list.size} listeners)"
                                )
                            }
                        }
                    }
                }
                "ERROR" -> {
                    val msg = json.optString("message", "Jam error")
                    val cur = _roomState.value
                    if (!cur.isHost && (awaitingJoinAck || cur.status == JamConnectionStatus.CONNECTING || cur.status == JamConnectionStatus.AWAITING_APPROVAL)) {
                        isCloudRelayClient = false
                        awaitingJoinAck = false
                        joinTimeoutJob?.cancel()
                        pingJob?.cancel()
                        disconnectSocket()
                        cloudRelay.stop(sendRoomEnded = false)
                        _roomState.value = JamRoomState(
                            localUserId = localUserId,
                            localUserName = cur.localUserName,
                            status = JamConnectionStatus.ERROR,
                            errorMessage = msg
                        )
                    } else {
                        setTransientError(msg)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse Jam message: ${e.message}")
        }
    }

    private fun handleStateSync(json: JSONObject) {
        val rev = json.optLong("revision", 0L)
        val cur = _roomState.value
        val participants = parseParticipants(json.optJSONArray("participants"))
        val isApprovedMember = participants.any { it.id == localUserId }
        val justApproved = !cur.isHost && cur.status == JamConnectionStatus.AWAITING_APPROVAL && isApprovedMember
        if (!justApproved && rev > 0L && rev < cur.revision) return

        val pending = parsePendingRequests(json.optJSONArray("pendingRequests"))
        val track = JamProtocol.parseTrackJson(json.optJSONObject("track"))
        val queue = JamProtocol.parseQueueJson(json.optJSONArray("queue"))
        val queueIndex = json.optInt("queueIndex", 0)
        val pos = json.optLong("positionMs", 0L)
        val ts = json.optLong("stateTimestampMs", System.currentTimeMillis())
        val playing = json.optBoolean("isPlaying", false)
        val guestControls = json.optBoolean("guestControlsEnabled", true)
        val requireApproval = json.optBoolean("requireHostApproval", false)
        val videoEnabled = json.optBoolean("isVideoEnabled", false)
        val hostId = json.optString("hostId", cur.hostId)
        val hostName = json.optString("hostName", cur.hostName)

        if (!cur.isHost && hostId != localUserId) {
            if (awaitingJoinAck && !isApprovedMember) {
                // Ignore retained MQTT state snapshots until the host responds with WELCOME / JOIN_PENDING
                return
            }
            if (requireApproval && !isApprovedMember) {
                if (pending.any { it.userId == localUserId }) {
                    joinTimeoutJob?.cancel()
                    awaitingJoinAck = false
                    _roomState.update {
                        it.copy(status = JamConnectionStatus.AWAITING_APPROVAL, hostName = hostName, errorMessage = null)
                    }
                }
                return
            }
            awaitingJoinAck = false
            if (cur.status != JamConnectionStatus.CONNECTED) {
                EchoNotificationManager.showJamEvent(
                    appContext,
                    "You joined ${hostName.ifBlank { "Host" }}'s Jam session"
                )
            }
        }
        joinTimeoutJob?.cancel()

        val serverTime = json.optLong("serverTimeMs", 0L)
        val offset = if (serverTime > 0L && cur.clockOffsetMs == 0L) {
            serverTime - System.currentTimeMillis()
        } else cur.clockOffsetMs

        _roomState.update {
            it.copy(
                status = JamConnectionStatus.CONNECTED,
                hostId = hostId,
                hostName = hostName,
                isHost = hostId == localUserId,
                guestControlsEnabled = guestControls,
                requireHostApproval = requireApproval,
                isVideoEnabled = videoEnabled,
                participants = if (participants.isNotEmpty()) participants else it.participants,
                pendingJoinRequests = pending,
                currentTrack = track ?: it.currentTrack,
                queue = queue,
                queueIndex = queueIndex,
                positionMs = pos,
                stateTimestampMs = ts,
                clockOffsetMs = offset,
                isPlaying = playing,
                revision = rev,
                errorMessage = null
            )
        }

        if (!cur.isHost) {
            _remoteSyncEvents.tryEmit(
                RemoteJamSyncEvent(
                    revision = rev,
                    track = track,
                    queue = queue,
                    queueIndex = queueIndex,
                    positionMs = pos,
                    stateTimestampMs = ts,
                    clockOffsetMs = offset,
                    isPlaying = playing
                )
            )
        }
    }

    private fun parseParticipants(arr: JSONArray?): List<JamParticipant> {
        if (arr == null) return emptyList()
        val list = ArrayList<JamParticipant>(arr.length())
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            list.add(
                JamParticipant(
                    id = p.optString("id"),
                    displayName = p.optString("displayName", "Listener"),
                    isHost = p.optBoolean("isHost", false)
                )
            )
        }
        return list
    }

    private fun parsePendingRequests(arr: JSONArray?): List<JamJoinRequest> {
        if (arr == null) return emptyList()
        val list = ArrayList<JamJoinRequest>(arr.length())
        for (i in 0 until arr.length()) {
            val r = arr.optJSONObject(i) ?: continue
            val uid = r.optString("userId")
            if (uid.isBlank()) continue
            list.add(
                JamJoinRequest(
                    userId = uid,
                    displayName = r.optString("displayName", "Listener"),
                    requestedAtMs = r.optLong("requestedAtMs", System.currentTimeMillis())
                )
            )
        }
        return list
    }

    private fun setTransientError(msg: String) {
        _roomState.update { it.copy(errorMessage = msg) }
    }

    private fun appendChatMessage(msg: JamChatMessage) {
        _roomState.update { state ->
            state.copy(chatMessages = (state.chatMessages + msg).takeLast(100))
        }
    }

    private fun sendJson(json: JSONObject) {
        if (isCloudRelayClient) {
            when (json.optString("type")) {
                "CHAT", "REACTION" -> cloudRelay.publishChatOrReaction(json)
                else -> cloudRelay.publishCommand(json)
            }
            return
        }
        val bytes = json.toString().toByteArray(StandardCharsets.UTF_8)
        sendFrame(JamWebSocketCodec.OPCODE_TEXT, bytes)
    }

    private fun sendFrame(opcode: Int, payload: ByteArray) {
        val out = outputStream ?: return
        synchronized(writeLock) {
            runCatching {
                JamWebSocketCodec.writeFrame(out, opcode, payload, maskPayload = true)
            }
        }
    }

    private fun disconnectSocket() {
        runCatching { outputStream?.close() }
        runCatching { socket?.close() }
        outputStream = null
        socket = null
    }

    private fun generateRoomCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val rnd = SecureRandom()
        return (1..6).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
    }

    companion object {
        private const val TAG = "JamRepository"
        private const val PREFS_NAME = "echo_jam_prefs"
        private const val KEY_USER_ID = "jam_user_id"
        private const val KEY_USER_NAME = "jam_user_name"
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val LAN_FALLBACK_TIMEOUT_MS = 1_500
        private const val PING_INTERVAL_MS = 8_000L
        const val DEFAULT_JAM_SERVER = ""

        @Volatile
        private var instance: JamRepository? = null

        fun getInstance(context: Context): JamRepository {
            return instance ?: synchronized(this) {
                instance ?: JamRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}

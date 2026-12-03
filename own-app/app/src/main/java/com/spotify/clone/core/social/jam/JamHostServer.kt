package com.spotify.clone.core.social.jam

import com.spotify.clone.core.model.Track
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.BlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Embedded RFC 6455 WebSocket server hosted directly on the Jam creator's device.
 * Eliminates reliance on an external cloud relay when friends listen on the same Wi-Fi/hotspot,
 * while implementing the full Spotify-style Jam state machine:
 * - Room validation, host approval queue, member kick & clean room teardown
 * - Guest playback permission control (Full Controls vs Queue-Only Mode)
 * - Authoritative shared queue & monotonic revision + timestamped position sync
 * - RTT clock-offset ping/pong for sub-second sync across devices
 */
class JamHostServer(
    private val logger: (String) -> Unit = {},
    private val onHostCommandReceived: (HostCommand) -> Unit = {},
    private val onRelayBroadcast: (JSONObject) -> Unit = {},
    private val onRelayDirectEvent: (targetUserId: String, JSONObject) -> Unit = { _, _ -> }
) {

    sealed class HostCommand {
        data class RequestPlayTrack(val track: Track, val positionMs: Long = 0L) : HostCommand()
        data class RequestTogglePlay(val isPlaying: Boolean, val positionMs: Long) : HostCommand()
        data class RequestSeek(val positionMs: Long) : HostCommand()
        data object RequestSkipNext : HostCommand()
        data object RequestSkipPrevious : HostCommand()
        data class RequestQueueAdd(val item: JamQueueItem, val playNext: Boolean) : HostCommand()
        data class RequestQueueRemove(val index: Int) : HostCommand()
        data class RequestQueueMove(val fromIndex: Int, val toIndex: Int) : HostCommand()
    }

    private data class ClientConn(
        val connId: String,
        val socket: Socket,
        val out: OutputStream,
        val writeLock: Any = Any(),
        val outgoingQueue: BlockingQueue<Pair<JSONObject, Boolean>> = LinkedBlockingQueue(256),
        @Volatile var writerThread: Thread? = null,
        @Volatile var userId: String = "",
        @Volatile var userName: String = "Listener",
        @Volatile var isApproved: Boolean = false
    )

    private data class Room(
        val roomCode: String,
        val hostId: String,
        var hostName: String,
        var guestControlsEnabled: Boolean = true,
        var requireHostApproval: Boolean = false,
        var isVideoEnabled: Boolean = false,
        var currentTrack: Track? = null,
        val queue: MutableList<JamQueueItem> = mutableListOf(),
        var queueIndex: Int = 0,
        var positionMs: Long = 0L,
        var stateTimestampMs: Long = System.currentTimeMillis(),
        var isPlaying: Boolean = false,
        var revision: Long = 1L,
        val participants: LinkedHashMap<String, JamParticipant> = linkedMapOf(),
        val pendingRequests: LinkedHashMap<String, JamJoinRequest> = linkedMapOf(),
        val clients: CopyOnWriteArrayList<ClientConn> = CopyOnWriteArrayList()
    )

    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val running = AtomicBoolean(false)
    private var executor: ExecutorService? = null
    private val sendExecutor: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "EchoJamHostSender").apply { isDaemon = true }
    }
    private val roomLock = Any()
    private var activeRoom: Room? = null
    private val connections = ConcurrentHashMap<String, ClientConn>()
    private val cloudGuestLastSeen = ConcurrentHashMap<String, Long>()

    @Volatile
    var port: Int = 0
        private set

    fun start(
        roomCode: String,
        hostId: String,
        hostName: String,
        guestControlsEnabled: Boolean,
        requireHostApproval: Boolean,
        initialTrack: Track?,
        initialQueue: List<JamQueueItem>,
        initialQueueIndex: Int,
        initialPositionMs: Long,
        initialPlaying: Boolean,
        preferredPort: Int = 0
    ): Int {
        stop()
        val socket = ServerSocket(preferredPort)
        serverSocket = socket
        port = socket.localPort
        running.set(true)
        executor = Executors.newCachedThreadPool()

        synchronized(roomLock) {
            val room = Room(
                roomCode = roomCode.uppercase(),
                hostId = hostId,
                hostName = hostName,
                guestControlsEnabled = guestControlsEnabled,
                requireHostApproval = requireHostApproval,
                currentTrack = initialTrack,
                queue = initialQueue.toMutableList(),
                queueIndex = initialQueueIndex,
                positionMs = initialPositionMs.coerceAtLeast(0L),
                stateTimestampMs = System.currentTimeMillis(),
                isPlaying = initialPlaying,
                revision = 1L
            )
            room.participants[hostId] = JamParticipant(id = hostId, displayName = hostName, isHost = true)
            activeRoom = room
        }

        acceptThread = Thread({
            while (running.get() && !socket.isClosed) {
                try {
                    val clientSocket = socket.accept()
                    executor?.submit { handleClient(clientSocket) }
                } catch (e: Exception) {
                    if (!running.get() || socket.isClosed) break
                    logger("JamHostServer accept error: ${e.message}")
                    try {
                        Thread.sleep(50L)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        }, "EchoJamHostServer").apply {
            isDaemon = true
            start()
        }
        return port
    }

    fun stop() {
        running.set(false)
        val endMsg = JSONObject().apply {
            put("type", "ROOM_ENDED")
            put("reason", "Host ended the Jam")
        }
        val activeConns = buildList { for (conn in connections.values) add(conn) }
        connections.clear()
        cloudGuestLastSeen.clear()
        synchronized(roomLock) { activeRoom = null }
        runCatching { serverSocket?.close() }
        serverSocket = null
        port = 0
        runCatching { acceptThread?.join(500) }
        acceptThread = null
        executor?.shutdownNow()
        runCatching { executor?.awaitTermination(500, TimeUnit.MILLISECONDS) }
        executor = null
        if (activeConns.isNotEmpty()) {
            sendExecutor.execute {
                activeConns.forEach { conn ->
                    runCatching { sendToClientBlocking(conn, endMsg) }
                    runCatching { conn.socket.close() }
                    conn.writerThread?.interrupt()
                }
            }
        }
    }

    fun updateHostPlaybackState(
        track: Track?,
        queue: List<JamQueueItem>,
        queueIndex: Int,
        positionMs: Long,
        isPlaying: Boolean
    ) {
        val snapshot: JSONObject?
        val targets: List<ClientConn>
        synchronized(roomLock) {
            val room = activeRoom ?: return
            room.currentTrack = track ?: room.currentTrack
            room.queue.clear()
            room.queue.addAll(queue)
            room.queueIndex = queueIndex.coerceIn(0, (room.queue.size - 1).coerceAtLeast(0))
            room.positionMs = positionMs.coerceAtLeast(0L)
            room.stateTimestampMs = System.currentTimeMillis()
            room.isPlaying = isPlaying
            room.revision++
            snapshot = buildStateSyncLocked(room)
            targets = room.clients.filter { it.isApproved }
        }
        if (snapshot != null) {
            snapshot?.let { broadcast(targets, it) }
        }
    }

    fun updateHostConfig(guestControlsEnabled: Boolean, requireHostApproval: Boolean) {
        val snapshot: JSONObject?
        val targets: List<ClientConn>
        synchronized(roomLock) {
            val room = activeRoom ?: return
            room.guestControlsEnabled = guestControlsEnabled
            room.requireHostApproval = requireHostApproval
            room.revision++
            snapshot = buildStateSyncLocked(room)
            targets = room.clients.filter { it.isApproved }
        }
        if (snapshot != null) broadcast(targets, snapshot)
    }

    fun updateVideoEnabled(enabled: Boolean) {
        val snapshot: JSONObject?
        val targets: List<ClientConn>
        synchronized(roomLock) {
            val room = activeRoom ?: return
            if (room.isVideoEnabled == enabled) return
            room.isVideoEnabled = enabled
            room.revision++
            snapshot = buildStateSyncLocked(room)
            targets = room.clients.filter { it.isApproved }
        }
        if (snapshot != null) broadcast(targets, snapshot)
    }

    fun approveJoinRequest(userId: String) {
        val approvedConns = mutableListOf<ClientConn>()
        val snapshot: JSONObject?
        val targets: List<ClientConn>
        synchronized(roomLock) {
            val room = activeRoom ?: return
            val req = room.pendingRequests.remove(userId) ?: return
            room.participants[userId] = JamParticipant(id = userId, displayName = req.displayName, isHost = false)
            room.clients.filter { it.userId == userId }.forEach {
                it.isApproved = true
                approvedConns.add(it)
            }
            room.revision++
            snapshot = buildStateSyncLocked(room)
            targets = room.clients.filter { it.isApproved }
        }
        if (snapshot != null) {
            val welcome = JSONObject().apply {
                put("type", "WELCOME")
                put("isHost", false)
                put("targetUserId", userId)
                put("serverTimeMs", System.currentTimeMillis())
            }
            approvedConns.forEach { conn -> sendToClient(conn, welcome) }
            if (cloudGuestLastSeen.containsKey(userId)) {
                cloudGuestLastSeen[userId] = System.currentTimeMillis()
                onRelayDirectEvent(userId, welcome)
            }
            snapshot?.let { broadcast(targets, it) }
        }
    }

    fun rejectJoinRequest(userId: String) {
        val rejected = mutableListOf<ClientConn>()
        val snapshot: JSONObject?
        val targets: List<ClientConn>
        synchronized(roomLock) {
            val room = activeRoom ?: return
            room.pendingRequests.remove(userId) ?: return
            room.clients.filter { it.userId == userId && !it.isApproved }.forEach { rejected.add(it) }
            room.clients.removeAll(rejected.toSet())
            room.revision++
            snapshot = buildStateSyncLocked(room)
            targets = room.clients.filter { it.isApproved }
        }
        val msg = JSONObject().apply {
            put("type", "JOIN_REJECTED")
            put("targetUserId", userId)
            put("reason", "Host declined the join request")
        }
        rejected.forEach {
            sendAndCloseClient(it, msg)
        }
        if (cloudGuestLastSeen.remove(userId) != null) {
            onRelayDirectEvent(userId, msg)
        }
        if (snapshot != null) broadcast(targets, snapshot)
    }

    fun rejectAllJoinRequests() {
        val rejected = mutableListOf<ClientConn>()
        val rejectedUserIds: Set<String>
        val snapshot: JSONObject?
        val targets: List<ClientConn>
        synchronized(roomLock) {
            val room = activeRoom ?: return
            if (room.pendingRequests.isEmpty()) return
            rejectedUserIds = room.pendingRequests.keys.toSet()
            room.pendingRequests.clear()
            room.clients.filter { it.userId in rejectedUserIds && !it.isApproved }.forEach { rejected.add(it) }
            room.clients.removeAll(rejected.toSet())
            room.revision++
            snapshot = buildStateSyncLocked(room)
            targets = room.clients.filter { it.isApproved }
        }
        rejected.forEach {
            val msg = JSONObject().apply {
                put("type", "JOIN_REJECTED")
                put("targetUserId", it.userId)
                put("reason", "Host declined pending requests")
            }
            sendAndCloseClient(it, msg)
        }
        rejectedUserIds.forEach { uid ->
            if (cloudGuestLastSeen.remove(uid) != null) {
                onRelayDirectEvent(uid, JSONObject().apply {
                    put("type", "JOIN_REJECTED")
                    put("targetUserId", uid)
                    put("reason", "Host declined pending requests")
                })
            }
        }
        if (snapshot != null) broadcast(targets, snapshot)
    }

    fun kickParticipant(userId: String) {
        val kickedConns = mutableListOf<ClientConn>()
        val snapshot: JSONObject?
        val targets: List<ClientConn>
        synchronized(roomLock) {
            val room = activeRoom ?: return
            if (userId == room.hostId) return
            room.participants.remove(userId)
            room.clients.filter { it.userId == userId }.forEach { kickedConns.add(it) }
            room.clients.removeAll(kickedConns.toSet())
            room.revision++
            snapshot = buildStateSyncLocked(room)
            targets = room.clients.filter { it.isApproved }
        }
        val msg = JSONObject().apply {
            put("type", "KICKED")
            put("targetUserId", userId)
            put("reason", "Removed from Jam by host")
        }
        kickedConns.forEach {
            sendAndCloseClient(it, msg)
        }
        if (cloudGuestLastSeen.remove(userId) != null) {
            onRelayDirectEvent(userId, msg)
        }
        if (snapshot != null) broadcast(targets, snapshot)
    }

    fun broadcastChat(userId: String, senderName: String, text: String) {
        val msg = JSONObject().apply {
            put("type", "CHAT")
            put("userId", userId)
            put("senderName", senderName)
            put("text", text)
            put("timestampMs", System.currentTimeMillis())
        }
        val targets = synchronized(roomLock) { activeRoom?.clients?.filter { it.isApproved }.orEmpty() }
        broadcast(targets, msg)
    }

    fun broadcastReaction(userId: String, senderName: String, emoji: String) {
        val msg = JSONObject().apply {
            put("type", "REACTION")
            put("userId", userId)
            put("senderName", senderName)
            put("emoji", emoji)
            put("timestampMs", System.currentTimeMillis())
        }
        val targets = synchronized(roomLock) { activeRoom?.clients?.filter { it.isApproved }.orEmpty() }
        broadcast(targets, msg)
    }

    fun getSnapshotForHost(): JSONObject? = synchronized(roomLock) {
        activeRoom?.let { buildStateSyncLocked(it) }
    }

    fun getDiscoverySummary(): Triple<String, String, Int>? = synchronized(roomLock) {
        val room = activeRoom ?: return@synchronized null
        Triple(room.roomCode, room.hostName, room.participants.size)
    }

    private fun handleClient(socket: Socket) {
        val connId = UUID.randomUUID().toString()
        var conn: ClientConn? = null
        try {
            socket.soTimeout = 0
            val input = BufferedInputStream(socket.getInputStream())
            val out = socket.getOutputStream()
            if (!JamWebSocketCodec.performServerHandshake(out, input)) {
                socket.close()
                return
            }
            conn = ClientConn(connId = connId, socket = socket, out = out)
            connections[connId] = conn
            startClientWriter(conn)

            while (running.get() && !socket.isClosed) {
                val frame = JamWebSocketCodec.readMessage(input) ?: break
                when (frame.opcode) {
                    JamWebSocketCodec.OPCODE_TEXT -> handleClientMessage(conn, frame.payloadText)
                    JamWebSocketCodec.OPCODE_PING -> synchronized(conn.writeLock) {
                        JamWebSocketCodec.writeFrame(conn.out, JamWebSocketCodec.OPCODE_PONG, frame.payloadBytes, maskPayload = false)
                    }
                    JamWebSocketCodec.OPCODE_CLOSE -> {
                        runCatching {
                            synchronized(conn.writeLock) {
                                JamWebSocketCodec.writeFrame(conn.out, JamWebSocketCodec.OPCODE_CLOSE, ByteArray(0), maskPayload = false)
                            }
                        }
                        break
                    }
                }
            }
        } catch (e: Exception) {
            if (running.get()) {
                logger("JamHostServer client $connId closed: ${e.message}")
            }
        } finally {
            connections.remove(connId)
            conn?.writerThread?.interrupt()
            if (conn != null) {
                removeDisconnectedClient(conn)
            }
            runCatching { socket.close() }
        }
    }

    private fun handleClientMessage(conn: ClientConn, text: String) {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return
        val type = json.optString("type")

        when (type) {
            "JOIN", "CREATE" -> handleJoin(conn, json)
            "PING" -> {
                sendToClient(conn, JSONObject().apply {
                    put("type", "PONG")
                    put("t1", json.optLong("t1", System.currentTimeMillis()))
                    put("serverTimeMs", System.currentTimeMillis())
                })
            }
            "LEAVE" -> {
                removeDisconnectedClient(conn)
                runCatching { conn.socket.close() }
            }
            "CHAT" -> {
                if (!conn.isApproved) return
                val msgText = json.optString("text").trim()
                if (msgText.isBlank()) return
                broadcastChat(conn.userId, conn.userName, msgText)
            }
            "REACTION" -> {
                if (!conn.isApproved) return
                val emoji = json.optString("emoji", "🔥")
                broadcastReaction(conn.userId, conn.userName, emoji)
            }
            "REQUEST_PLAYBACK" -> handlePlaybackRequest(conn, json)
            "QUEUE_ADD" -> handleQueueAdd(conn, json)
            "QUEUE_REMOVE" -> handleQueueRemove(conn, json)
            "QUEUE_MOVE" -> handleQueueMove(conn, json)
            "SYNC_PLAYBACK" -> handleLegacySync(conn, json)
            "SET_VIDEO" -> {
                if (!conn.isApproved) return
                processSetVideo(conn.userId, json) { err -> sendToClient(conn, err) }
            }
        }
    }

    private fun handleJoin(conn: ClientConn, json: JSONObject) {
        val code = json.optString("roomCode").trim().uppercase()
        val userId = json.optString("userId").trim().ifBlank { conn.connId }
        val userName = json.optString("userName").trim().ifBlank { "Listener" }

        var directReply: JSONObject? = null
        var syncReply: JSONObject? = null
        var broadcastTargets: List<ClientConn> = emptyList()

        synchronized(roomLock) {
            val room = activeRoom
            if (room == null || (code.isNotBlank() && code != room.roomCode)) {
                directReply = JSONObject().apply {
                    put("type", "ERROR")
                    put("message", "Room $code not found on this host")
                }
            } else if (userId == room.hostId) {
                directReply = JSONObject().apply {
                    put("type", "ERROR")
                    put("message", "Host ID is reserved")
                }
            } else {
                conn.userId = userId
                conn.userName = userName
                if (!room.clients.any { it.connId == conn.connId }) {
                    room.clients.add(conn)
                }

                if (!room.requireHostApproval || room.participants.containsKey(userId)) {
                    conn.isApproved = true
                    room.participants[userId] = JamParticipant(id = userId, displayName = userName, isHost = false)
                    room.pendingRequests.remove(userId)
                    room.revision++
                    directReply = JSONObject().apply {
                        put("type", "WELCOME")
                        put("isHost", false)
                        put("serverTimeMs", System.currentTimeMillis())
                    }
                    syncReply = buildStateSyncLocked(room)
                    broadcastTargets = room.clients.filter { it.isApproved }
                } else {
                    conn.isApproved = false
                    room.pendingRequests[userId] = JamJoinRequest(userId = userId, displayName = userName)
                    room.revision++
                    directReply = JSONObject().apply {
                        put("type", "JOIN_PENDING")
                        put("roomCode", room.roomCode)
                        put("hostName", room.hostName)
                    }
                    syncReply = buildStateSyncLocked(room)
                    broadcastTargets = room.clients.filter { it.isApproved }
                }
            }
        }

        directReply?.let { sendToClient(conn, it) }
        syncReply?.let { sync ->
            if (broadcastTargets.isNotEmpty()) {
                broadcast(broadcastTargets, sync)
            }
        }
    }

    private fun handlePlaybackRequest(conn: ClientConn, json: JSONObject) {
        if (!conn.isApproved) return
        val allowed = synchronized(roomLock) {
            val room = activeRoom ?: return@synchronized false
            conn.userId == room.hostId || room.guestControlsEnabled
        }
        if (!allowed) {
            sendToClient(conn, JSONObject().apply {
                put("type", "ERROR")
                put("message", "Host enabled queue-only mode")
            })
            return
        }

        when (json.optString("action")) {
            "PLAY_TRACK" -> {
                val track = JamProtocol.parseTrackJson(json.optJSONObject("track")) ?: return
                val pos = json.optLong("positionMs", 0L).coerceAtLeast(0L)
                onHostCommandReceived(HostCommand.RequestPlayTrack(track, pos))
            }
            "TOGGLE_PLAY" -> {
                val playing = json.optBoolean("isPlaying", true)
                val pos = json.optLong("positionMs", 0L).coerceAtLeast(0L)
                onHostCommandReceived(HostCommand.RequestTogglePlay(playing, pos))
            }
            "SEEK" -> {
                val pos = json.optLong("positionMs", 0L).coerceAtLeast(0L)
                onHostCommandReceived(HostCommand.RequestSeek(pos))
            }
            "SKIP_NEXT" -> onHostCommandReceived(HostCommand.RequestSkipNext)
            "SKIP_PREV" -> onHostCommandReceived(HostCommand.RequestSkipPrevious)
        }
    }

    private fun handleQueueAdd(conn: ClientConn, json: JSONObject) {
        if (!conn.isApproved) return
        val track = JamProtocol.parseTrackJson(json.optJSONObject("track")) ?: return
        val playNext = json.optBoolean("playNext", false)
        val item = JamQueueItem(
            slotId = json.optString("slotId").ifBlank { UUID.randomUUID().toString() },
            track = track,
            addedByUserId = conn.userId,
            addedByName = conn.userName
        )
        onHostCommandReceived(HostCommand.RequestQueueAdd(item, playNext))
    }

    private fun handleQueueRemove(conn: ClientConn, json: JSONObject) {
        if (!conn.isApproved) return
        val index = json.optInt("index", -1)
        if (index < 0) return
        val allowed = synchronized(roomLock) {
            val room = activeRoom ?: return@synchronized false
            val target = room.queue.getOrNull(index)
            conn.userId == room.hostId || room.guestControlsEnabled || target?.addedByUserId == conn.userId
        }
        if (allowed) {
            onHostCommandReceived(HostCommand.RequestQueueRemove(index))
        }
    }

    private fun handleQueueMove(conn: ClientConn, json: JSONObject) {
        if (!conn.isApproved) return
        val from = json.optInt("fromIndex", -1)
        val to = json.optInt("toIndex", -1)
        if (from < 0 || to < 0) return
        val allowed = synchronized(roomLock) {
            val room = activeRoom ?: return@synchronized false
            conn.userId == room.hostId || room.guestControlsEnabled
        }
        if (allowed) {
            onHostCommandReceived(HostCommand.RequestQueueMove(from, to))
        }
    }

    private fun handleLegacySync(conn: ClientConn, json: JSONObject) {
        if (!conn.isApproved) return
        val allowed = synchronized(roomLock) {
            val room = activeRoom ?: return@synchronized false
            conn.userId == room.hostId || room.guestControlsEnabled
        }
        if (!allowed) return
        val track = JamProtocol.parseTrackJson(json.optJSONObject("track"))
        val pos = json.optLong("positionMs", 0L).coerceAtLeast(0L)
        val playing = json.optBoolean("isPlaying", false)
        if (track != null) {
            onHostCommandReceived(HostCommand.RequestPlayTrack(track, pos))
        } else {
            onHostCommandReceived(HostCommand.RequestTogglePlay(playing, pos))
        }
    }

    private fun removeDisconnectedClient(conn: ClientConn) {
        val snapshot: JSONObject?
        val targets: List<ClientConn>
        synchronized(roomLock) {
            val room = activeRoom ?: return
            room.clients.remove(conn)
            val stillConnected = room.clients.any { it.userId == conn.userId && it.isApproved }
            if (!stillConnected && conn.userId.isNotBlank() && conn.userId != room.hostId) {
                room.participants.remove(conn.userId)
                room.pendingRequests.remove(conn.userId)
                room.revision++
                snapshot = buildStateSyncLocked(room)
                targets = room.clients.filter { it.isApproved }
            } else {
                snapshot = null
                targets = emptyList()
            }
        }
        if (snapshot != null && targets.isNotEmpty()) {
            snapshot?.let { broadcast(targets, it) }
        }
    }

    private fun buildStateSyncLocked(room: Room): JSONObject = JSONObject().apply {
        put("type", "STATE_SYNC")
        put("roomCode", room.roomCode)
        put("hostId", room.hostId)
        put("hostName", room.hostName)
        put("revision", room.revision)
        put("guestControlsEnabled", room.guestControlsEnabled)
        put("requireHostApproval", room.requireHostApproval)
        put("isVideoEnabled", room.isVideoEnabled)
        put("isPlaying", room.isPlaying)
        put("positionMs", room.positionMs)
        put("stateTimestampMs", room.stateTimestampMs)
        put("serverTimeMs", System.currentTimeMillis())
        put("queueIndex", room.queueIndex)
        room.currentTrack?.let { put("track", JamProtocol.trackToJson(it)) }
        put("queue", JamProtocol.queueToJson(room.queue))
        put("participants", JSONArray().apply {
            room.participants.values.forEach { p ->
                put(JSONObject().apply {
                    put("id", p.id)
                    put("displayName", p.displayName)
                    put("isHost", p.isHost)
                })
            }
        })
        put("pendingRequests", JSONArray().apply {
            room.pendingRequests.values.forEach { req ->
                put(JSONObject().apply {
                    put("userId", req.userId)
                    put("displayName", req.displayName)
                    put("requestedAtMs", req.requestedAtMs)
                })
            }
        })
    }

    private fun broadcast(targets: List<ClientConn>, json: JSONObject) {
        for (client in targets) {
            sendToClient(client, json)
        }
        onRelayBroadcast(json)
    }

    /** Processes an inbound message arriving from the Cloud Relay for a remote guest. */
    fun handleExternalRelayMessage(json: JSONObject) {
        val type = json.optString("type")
        val userId = json.optString("userId").trim()
        val userName = json.optString("userName").trim().ifBlank {
            json.optString("senderName").trim().ifBlank { "Listener" }
        }
        if (userId.isBlank()) return

        when (type) {
            "JOIN" -> handleCloudJoin(userId, userName, json.optString("roomCode").trim().uppercase())
            "HEARTBEAT" -> {
                if (cloudGuestLastSeen.containsKey(userId)) {
                    cloudGuestLastSeen[userId] = System.currentTimeMillis()
                }
            }
            "PING" -> {
                cloudGuestLastSeen[userId] = System.currentTimeMillis()
                onRelayDirectEvent(userId, JSONObject().apply {
                    put("type", "PONG")
                    put("targetUserId", userId)
                    put("t1", json.optLong("t1", System.currentTimeMillis()))
                    put("serverTimeMs", System.currentTimeMillis())
                })
            }
            "LEAVE" -> removeCloudGuest(userId)
            "CHAT" -> {
                val approved = synchronized(roomLock) { activeRoom?.participants?.containsKey(userId) == true }
                if (!approved) return
                val text = json.optString("text").trim()
                if (text.isNotBlank()) {
                    broadcastChatLocalOnly(userId, userName, text)
                }
            }
            "REACTION" -> {
                val approved = synchronized(roomLock) { activeRoom?.participants?.containsKey(userId) == true }
                if (!approved) return
                val emoji = json.optString("emoji", "🔥")
                broadcastReactionLocalOnly(userId, userName, emoji)
            }
            "REQUEST_PLAYBACK", "QUEUE_ADD", "QUEUE_REMOVE", "QUEUE_MOVE", "SYNC_PLAYBACK", "SET_VIDEO" -> {
                val participantName = synchronized(roomLock) {
                    activeRoom?.participants?.get(userId)?.displayName
                } ?: return
                val resolvedName = json.optString("userName").trim().ifBlank { participantName }
                cloudGuestLastSeen[userId] = System.currentTimeMillis()
                when (type) {
                    "REQUEST_PLAYBACK" -> processPlaybackAction(userId, json) { err -> onRelayDirectEvent(userId, err) }
                    "QUEUE_ADD" -> processQueueAdd(userId, resolvedName, json)
                    "QUEUE_REMOVE" -> processQueueRemove(userId, json)
                    "QUEUE_MOVE" -> processQueueMove(userId, json)
                    "SYNC_PLAYBACK" -> processLegacySync(userId, json)
                    "SET_VIDEO" -> processSetVideo(userId, json) { err -> onRelayDirectEvent(userId, err) }
                }
            }
        }
    }

    fun pruneStaleCloudGuests(maxAgeMs: Long = 45_000L) {
        val now = System.currentTimeMillis()
        val pendingIds = synchronized(roomLock) { activeRoom?.pendingRequests?.keys?.toSet().orEmpty() }
        val stale = cloudGuestLastSeen.entries.filter { (uid, lastSeen) ->
            val limit = if (uid in pendingIds) 300_000L else maxAgeMs
            (now - lastSeen) > limit
        }.map { it.key }
        stale.forEach { removeCloudGuest(it) }
    }

    private fun handleCloudJoin(userId: String, userName: String, code: String) {
        var directReply: JSONObject? = null
        var syncReply: JSONObject? = null
        var broadcastTargets: List<ClientConn> = emptyList()

        synchronized(roomLock) {
            val room = activeRoom
            if (room == null || (code.isNotBlank() && code != room.roomCode)) {
                directReply = JSONObject().apply {
                    put("type", "ERROR")
                    put("targetUserId", userId)
                    put("message", "Room $code not found")
                }
            } else if (userId == room.hostId) {
                return
            } else {
                cloudGuestLastSeen[userId] = System.currentTimeMillis()
                if (!room.requireHostApproval || room.participants.containsKey(userId)) {
                    room.participants[userId] = JamParticipant(id = userId, displayName = userName, isHost = false)
                    room.pendingRequests.remove(userId)
                    room.revision++
                    directReply = JSONObject().apply {
                        put("type", "WELCOME")
                        put("targetUserId", userId)
                        put("isHost", false)
                        put("serverTimeMs", System.currentTimeMillis())
                    }
                    syncReply = buildStateSyncLocked(room)
                    broadcastTargets = room.clients.filter { it.isApproved }
                } else {
                    room.pendingRequests[userId] = JamJoinRequest(userId = userId, displayName = userName)
                    room.revision++
                    directReply = JSONObject().apply {
                        put("type", "JOIN_PENDING")
                        put("targetUserId", userId)
                        put("roomCode", room.roomCode)
                        put("hostName", room.hostName)
                    }
                    syncReply = buildStateSyncLocked(room)
                    broadcastTargets = room.clients.filter { it.isApproved }
                }
            }
        }
        directReply?.let { onRelayDirectEvent(userId, it) }
        syncReply?.let { broadcast(broadcastTargets, it) }
    }

    private fun removeCloudGuest(userId: String) {
        cloudGuestLastSeen.remove(userId)
        val snapshot: JSONObject?
        val targets: List<ClientConn>
        synchronized(roomLock) {
            val room = activeRoom ?: return
            if (userId == room.hostId) return
            val removedParticipant = room.participants.remove(userId) != null
            val removedPending = room.pendingRequests.remove(userId) != null
            if (!removedParticipant && !removedPending) return
            room.revision++
            snapshot = buildStateSyncLocked(room)
            targets = room.clients.filter { it.isApproved }
        }
        snapshot?.let { broadcast(targets, it) }
    }

    private fun broadcastChatLocalOnly(userId: String, senderName: String, text: String) {
        val msg = JSONObject().apply {
            put("type", "CHAT")
            put("userId", userId)
            put("senderName", senderName)
            put("text", text)
            put("timestampMs", System.currentTimeMillis())
        }
        val targets = synchronized(roomLock) { activeRoom?.clients?.filter { it.isApproved }.orEmpty() }
        targets.forEach { sendToClient(it, msg) }
    }

    private fun broadcastReactionLocalOnly(userId: String, senderName: String, emoji: String) {
        val msg = JSONObject().apply {
            put("type", "REACTION")
            put("userId", userId)
            put("senderName", senderName)
            put("emoji", emoji)
            put("timestampMs", System.currentTimeMillis())
        }
        val targets = synchronized(roomLock) { activeRoom?.clients?.filter { it.isApproved }.orEmpty() }
        targets.forEach { sendToClient(it, msg) }
    }

    private fun processPlaybackAction(userId: String, json: JSONObject, onError: (JSONObject) -> Unit) {
        val allowed = synchronized(roomLock) {
            val room = activeRoom ?: return@synchronized false
            userId == room.hostId || room.guestControlsEnabled
        }
        if (!allowed) {
            onError(JSONObject().apply {
                put("type", "ERROR")
                put("targetUserId", userId)
                put("message", "Host enabled queue-only mode")
            })
            return
        }
        when (json.optString("action")) {
            "PLAY_TRACK" -> {
                val track = JamProtocol.parseTrackJson(json.optJSONObject("track")) ?: return
                val pos = json.optLong("positionMs", 0L).coerceAtLeast(0L)
                onHostCommandReceived(HostCommand.RequestPlayTrack(track, pos))
            }
            "TOGGLE_PLAY" -> {
                val playing = json.optBoolean("isPlaying", true)
                val pos = json.optLong("positionMs", 0L).coerceAtLeast(0L)
                onHostCommandReceived(HostCommand.RequestTogglePlay(playing, pos))
            }
            "SEEK" -> {
                val pos = json.optLong("positionMs", 0L).coerceAtLeast(0L)
                onHostCommandReceived(HostCommand.RequestSeek(pos))
            }
            "SKIP_NEXT" -> onHostCommandReceived(HostCommand.RequestSkipNext)
            "SKIP_PREV" -> onHostCommandReceived(HostCommand.RequestSkipPrevious)
        }
    }

    private fun processSetVideo(userId: String, json: JSONObject, onError: (JSONObject) -> Unit) {
        val allowed = synchronized(roomLock) {
            val room = activeRoom ?: return@synchronized false
            userId == room.hostId || room.guestControlsEnabled
        }
        if (!allowed) {
            onError(JSONObject().apply {
                put("type", "ERROR")
                put("targetUserId", userId)
                put("message", "Host enabled queue-only mode")
            })
            return
        }
        updateVideoEnabled(json.optBoolean("enabled", false))
    }

    private fun processQueueAdd(userId: String, userName: String, json: JSONObject) {
        val track = JamProtocol.parseTrackJson(json.optJSONObject("track")) ?: return
        val playNext = json.optBoolean("playNext", false)
        val item = JamQueueItem(
            slotId = json.optString("slotId").ifBlank { UUID.randomUUID().toString() },
            track = track,
            addedByUserId = userId,
            addedByName = userName
        )
        onHostCommandReceived(HostCommand.RequestQueueAdd(item, playNext))
    }

    private fun processQueueRemove(userId: String, json: JSONObject) {
        val index = json.optInt("index", -1)
        if (index < 0) return
        val allowed = synchronized(roomLock) {
            val room = activeRoom ?: return@synchronized false
            val target = room.queue.getOrNull(index)
            userId == room.hostId || room.guestControlsEnabled || target?.addedByUserId == userId
        }
        if (allowed) onHostCommandReceived(HostCommand.RequestQueueRemove(index))
    }

    private fun processQueueMove(userId: String, json: JSONObject) {
        val from = json.optInt("fromIndex", -1)
        val to = json.optInt("toIndex", -1)
        if (from < 0 || to < 0) return
        val allowed = synchronized(roomLock) {
            val room = activeRoom ?: return@synchronized false
            userId == room.hostId || room.guestControlsEnabled
        }
        if (allowed) onHostCommandReceived(HostCommand.RequestQueueMove(from, to))
    }

    private fun processLegacySync(userId: String, json: JSONObject) {
        val allowed = synchronized(roomLock) {
            val room = activeRoom ?: return@synchronized false
            userId == room.hostId || room.guestControlsEnabled
        }
        if (!allowed) return
        val track = JamProtocol.parseTrackJson(json.optJSONObject("track"))
        val pos = json.optLong("positionMs", 0L).coerceAtLeast(0L)
        val playing = json.optBoolean("isPlaying", false)
        if (track != null) {
            onHostCommandReceived(HostCommand.RequestPlayTrack(track, pos))
        } else {
            onHostCommandReceived(HostCommand.RequestTogglePlay(playing, pos))
        }
    }

    private fun startClientWriter(conn: ClientConn) {
        sendExecutor.execute {
            conn.writerThread = Thread.currentThread()
            try {
                while (!conn.socket.isClosed && running.get()) {
                    val (msg, closeAfter) = conn.outgoingQueue.take()
                    val ok = sendToClientBlocking(conn, msg)
                    if (closeAfter || !ok) {
                        runCatching { conn.socket.close() }
                        break
                    }
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                conn.writerThread = null
                runCatching { conn.socket.close() }
            }
        }
    }

    private fun sendToClient(conn: ClientConn, json: JSONObject) {
        if (conn.socket.isClosed) return
        if (!conn.outgoingQueue.offer(json to false)) {
            conn.outgoingQueue.poll()
            conn.outgoingQueue.offer(json to false)
        }
    }

    private fun sendAndCloseClient(conn: ClientConn, json: JSONObject) {
        if (!conn.outgoingQueue.offer(json to true)) {
            conn.outgoingQueue.poll()
            if (!conn.outgoingQueue.offer(json to true)) {
                runCatching { conn.socket.close() }
            }
        }
    }

    private fun sendToClientBlocking(conn: ClientConn, json: JSONObject): Boolean {
        val bytes = json.toString().toByteArray(StandardCharsets.UTF_8)
        return runCatching {
            synchronized(conn.writeLock) {
                JamWebSocketCodec.writeFrame(
                    out = conn.out,
                    opcode = JamWebSocketCodec.OPCODE_TEXT,
                    payload = bytes,
                    maskPayload = false
                )
            }
        }.isSuccess
    }

    companion object {
        fun resolveLocalIpv4Address(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList()
                ?.filter { it.isUp && !it.isLoopback }
                ?.flatMap { it.inetAddresses.toList() }
                ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress
        }.getOrNull()
    }
}

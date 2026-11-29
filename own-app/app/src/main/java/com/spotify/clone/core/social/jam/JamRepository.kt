package com.spotify.clone.core.social.jam

import android.content.Context
import android.util.Log
import com.spotify.clone.core.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.net.ssl.SSLSocketFactory

data class JamParticipant(
    val id: String,
    val displayName: String,
    val isHost: Boolean = false
)

data class JamChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val senderName: String,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val isReaction: Boolean = false
)

enum class JamConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class JamRoomState(
    val roomCode: String = "",
    val hostName: String = "",
    val localUserName: String = "Listener",
    val isHost: Boolean = false,
    val status: JamConnectionStatus = JamConnectionStatus.DISCONNECTED,
    val participants: List<JamParticipant> = emptyList(),
    val currentTrack: Track? = null,
    val positionMs: Long = 0L,
    val isPlaying: Boolean = false,
    val chatMessages: List<JamChatMessage> = emptyList(),
    val errorMessage: String? = null
)

/**
 * WebSocket-powered Listen-Together Jam Repository for ECHO.
 * Implements a lightweight RFC 6455 WebSocket client over TCP/TLS sockets
 * with room creation/joining, synchronized playback state, chat, and reactions.
 */
class JamRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val localUserId = prefs.getString(KEY_USER_ID, null)
        ?: UUID.randomUUID().toString().also { prefs.edit().putString(KEY_USER_ID, it).apply() }

    private val _roomState = MutableStateFlow(
        JamRoomState(localUserName = prefs.getString(KEY_USER_NAME, "Echo Listener") ?: "Echo Listener")
    )
    val roomState: StateFlow<JamRoomState> = _roomState.asStateFlow()

    private var socket: Socket? = null
    private var outputStream: OutputStream? = null
    private var readerJob: Job? = null
    private val writeLock = Any()

    fun setLocalUserName(name: String) {
        val clean = name.trim().ifBlank { "Echo Listener" }
        prefs.edit().putString(KEY_USER_NAME, clean).apply()
        _roomState.update { it.copy(localUserName = clean) }
    }

    fun createRoom(
        serverUrl: String = DEFAULT_JAM_SERVER,
        hostName: String = _roomState.value.localUserName,
        initialTrack: Track? = null
    ) {
        val code = generateRoomCode()
        setLocalUserName(hostName)
        connectAndEnterRoom(
            serverUrl = serverUrl,
            roomCode = code,
            userName = hostName.trim().ifBlank { "Host" },
            isHost = true,
            initialTrack = initialTrack
        )
    }

    fun joinRoom(
        roomCode: String,
        serverUrl: String = DEFAULT_JAM_SERVER,
        userName: String = _roomState.value.localUserName
    ) {
        val cleanCode = roomCode.trim().uppercase()
        if (cleanCode.length < 4) {
            _roomState.update { it.copy(status = JamConnectionStatus.ERROR, errorMessage = "Enter a valid room code") }
            return
        }
        setLocalUserName(userName)
        connectAndEnterRoom(
            serverUrl = serverUrl,
            roomCode = cleanCode,
            userName = userName.trim().ifBlank { "Listener" },
            isHost = false,
            initialTrack = null
        )
    }

    fun leaveRoom() {
        scope.launch {
            sendJson(JSONObject().apply {
                put("type", "LEAVE")
                put("roomCode", _roomState.value.roomCode)
                put("userId", localUserId)
            })
            disconnectSocket()
            _roomState.update {
                JamRoomState(localUserName = it.localUserName)
            }
        }
    }

    fun syncPlayback(track: Track?, positionMs: Long, isPlaying: Boolean) {
        _roomState.update {
            it.copy(
                currentTrack = track ?: it.currentTrack,
                positionMs = positionMs,
                isPlaying = isPlaying
            )
        }
        if (_roomState.value.status != JamConnectionStatus.CONNECTED) return

        scope.launch {
            val payload = JSONObject().apply {
                put("type", "SYNC_PLAYBACK")
                put("roomCode", _roomState.value.roomCode)
                put("userId", localUserId)
                put("positionMs", positionMs)
                put("isPlaying", isPlaying)
                if (track != null) {
                    put("track", JSONObject().apply {
                        put("id", track.id)
                        put("title", track.title)
                        put("artistName", track.artistName)
                        put("albumName", track.albumName)
                        put("coverArtUrl", track.coverArtUrl)
                        put("durationMs", track.durationMs)
                        put("mediaUri", track.mediaUri)
                    })
                }
            }
            sendJson(payload)
        }
    }

    fun sendChatMessage(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        val sender = _roomState.value.localUserName
        appendChatMessage(JamChatMessage(senderName = sender, text = clean, isReaction = false))

        if (_roomState.value.status == JamConnectionStatus.CONNECTED) {
            scope.launch {
                sendJson(JSONObject().apply {
                    put("type", "CHAT")
                    put("roomCode", _roomState.value.roomCode)
                    put("userId", localUserId)
                    put("senderName", sender)
                    put("text", clean)
                })
            }
        }
    }

    fun sendReaction(emoji: String) {
        val sender = _roomState.value.localUserName
        appendChatMessage(JamChatMessage(senderName = sender, text = emoji, isReaction = true))

        if (_roomState.value.status == JamConnectionStatus.CONNECTED) {
            scope.launch {
                sendJson(JSONObject().apply {
                    put("type", "REACTION")
                    put("roomCode", _roomState.value.roomCode)
                    put("userId", localUserId)
                    put("senderName", sender)
                    put("emoji", emoji)
                })
            }
        }
    }

    private fun connectAndEnterRoom(
        serverUrl: String,
        roomCode: String,
        userName: String,
        isHost: Boolean,
        initialTrack: Track?
    ) {
        readerJob?.cancel()
        disconnectSocket()

        _roomState.update {
            it.copy(
                roomCode = roomCode,
                hostName = if (isHost) userName else it.hostName,
                localUserName = userName,
                isHost = isHost,
                status = JamConnectionStatus.CONNECTING,
                participants = listOf(JamParticipant(localUserId, userName, isHost)),
                currentTrack = initialTrack ?: it.currentTrack,
                errorMessage = null
            )
        }

        readerJob = scope.launch {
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

                val rawSocket = if (isSecure) {
                    SSLSocketFactory.getDefault().createSocket(host, port)
                } else {
                    Socket(host, port)
                }
                rawSocket.soTimeout = 0
                socket = rawSocket

                val out = rawSocket.getOutputStream()
                val input = BufferedInputStream(rawSocket.getInputStream())
                outputStream = out

                performWebSocketHandshake(out, input, host, port, path)

                _roomState.update {
                    it.copy(status = JamConnectionStatus.CONNECTED, errorMessage = null)
                }

                sendJson(JSONObject().apply {
                    put("type", if (isHost) "CREATE" else "JOIN")
                    put("roomCode", roomCode)
                    put("userId", localUserId)
                    put("userName", userName)
                })

                while (isActive && rawSocket.isConnected && !rawSocket.isClosed) {
                    val frame = readWebSocketFrame(input) ?: break
                    when (frame.opcode) {
                        0x1 -> handleIncomingMessage(frame.payloadText) // Text
                        0x8 -> break // Close
                        0x9 -> sendWebSocketFrame(0xA, frame.payloadBytes) // Pong
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Jam WebSocket error: ${e.message}")
                _roomState.update {
                    it.copy(
                        status = JamConnectionStatus.ERROR,
                        errorMessage = e.message ?: "Connection lost"
                    )
                }
            } finally {
                disconnectSocket()
            }
        }
    }

    private fun handleIncomingMessage(text: String) {
        try {
            val json = JSONObject(text)
            when (json.optString("type")) {
                "SYNC_PLAYBACK" -> {
                    val senderId = json.optString("userId")
                    if (senderId == localUserId) return
                    val pos = json.optLong("positionMs", 0L)
                    val playing = json.optBoolean("isPlaying", false)
                    val trackObj = json.optJSONObject("track")
                    val parsedTrack = trackObj?.let {
                        Track(
                            id = it.optString("id"),
                            title = it.optString("title", "Unknown"),
                            artistName = it.optString("artistName", "Unknown Artist"),
                            albumName = it.optString("albumName", ""),
                            coverArtUrl = it.optString("coverArtUrl", ""),
                            durationMs = it.optLong("durationMs", 0L),
                            mediaUri = it.optString("mediaUri", "")
                        )
                    }
                    _roomState.update {
                        it.copy(
                            currentTrack = parsedTrack ?: it.currentTrack,
                            positionMs = pos,
                            isPlaying = playing
                        )
                    }
                }
                "CHAT" -> {
                    if (json.optString("userId") == localUserId) return
                    appendChatMessage(
                        JamChatMessage(
                            senderName = json.optString("senderName", "Guest"),
                            text = json.optString("text", ""),
                            isReaction = false
                        )
                    )
                }
                "REACTION" -> {
                    if (json.optString("userId") == localUserId) return
                    appendChatMessage(
                        JamChatMessage(
                            senderName = json.optString("senderName", "Guest"),
                            text = json.optString("emoji", "🔥"),
                            isReaction = true
                        )
                    )
                }
                "PARTICIPANTS" -> {
                    val arr = json.optJSONArray("participants") ?: JSONArray()
                    val list = mutableListOf<JamParticipant>()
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
                    if (list.isNotEmpty()) {
                        _roomState.update { it.copy(participants = list) }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse Jam message: ${e.message}")
        }
    }

    private fun appendChatMessage(msg: JamChatMessage) {
        _roomState.update { state ->
            state.copy(chatMessages = (state.chatMessages + msg).takeLast(100))
        }
    }

    private fun sendJson(json: JSONObject) {
        val bytes = json.toString().toByteArray(StandardCharsets.UTF_8)
        sendWebSocketFrame(0x1, bytes)
    }

    private fun performWebSocketHandshake(
        out: OutputStream,
        input: InputStream,
        host: String,
        port: Int,
        path: String
    ) {
        val keyBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val wsKey = Base64.getEncoder().encodeToString(keyBytes)
        val req = buildString {
            append("GET $path HTTP/1.1\r\n")
            append("Host: $host:$port\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Key: $wsKey\r\n")
            append("Sec-WebSocket-Version: 13\r\n\r\n")
        }
        out.write(req.toByteArray(StandardCharsets.US_ASCII))
        out.flush()

        val headerLines = mutableListOf<String>()
        val lineBuf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) break
            if (b == '\n'.code) {
                val line = lineBuf.toString("UTF-8").trimEnd('\r')
                lineBuf.reset()
                if (line.isEmpty()) break
                headerLines.add(line)
            } else {
                lineBuf.write(b)
            }
        }
        val statusLine = headerLines.firstOrNull().orEmpty()
        if (!statusLine.contains("101")) {
            throw IllegalStateException("WebSocket handshake failed: $statusLine")
        }
    }

    private fun sendWebSocketFrame(opcode: Int, payload: ByteArray) {
        val out = outputStream ?: return
        synchronized(writeLock) {
            val mask = ByteArray(4).also { SecureRandom().nextBytes(it) }
            val frame = ByteArrayOutputStream()
            frame.write(0x80 or (opcode and 0x0F))

            val len = payload.size
            when {
                len <= 125 -> frame.write(0x80 or len)
                len <= 65535 -> {
                    frame.write(0x80 or 126)
                    frame.write((len ushr 8) and 0xFF)
                    frame.write(len and 0xFF)
                }
                else -> {
                    frame.write(0x80 or 127)
                    val len64 = len.toLong()
                    for (shift in 56 downTo 0 step 8) {
                        frame.write(((len64 ushr shift) and 0xFF).toInt())
                    }
                }
            }
            frame.write(mask)
            for (i in payload.indices) {
                frame.write(payload[i].toInt() xor mask[i % 4].toInt())
            }
            out.write(frame.toByteArray())
            out.flush()
        }
    }

    private data class WsFrame(val opcode: Int, val payloadBytes: ByteArray) {
        val payloadText: String get() = String(payloadBytes, StandardCharsets.UTF_8)
    }

    private fun readWebSocketFrame(input: InputStream): WsFrame? {
        val b1 = input.read()
        val b2 = input.read()
        if (b1 == -1 || b2 == -1) return null

        val opcode = b1 and 0x0F
        val masked = (b2 and 0x80) != 0
        var length = (b2 and 0x7F).toLong()
        if (length == 126L) {
            length = ((input.read() shl 8) or input.read()).toLong()
        } else if (length == 127L) {
            length = 0L
            repeat(8) { length = (length shl 8) or (input.read().toLong() and 0xFF) }
        }

        val maskKey = if (masked) ByteArray(4).also { readExact(input, it) } else null
        val payload = ByteArray(length.toInt().coerceIn(0, 2_097_152))
        readExact(input, payload)
        if (maskKey != null) {
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
            }
        }
        return WsFrame(opcode, payload)
    }

    private fun readExact(input: InputStream, dest: ByteArray) {
        var offset = 0
        while (offset < dest.size) {
            val read = input.read(dest, offset, dest.size - offset)
            if (read <= 0) break
            offset += read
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
        const val DEFAULT_JAM_SERVER = "wss://jam.echo.music/ws"

        @Volatile
        private var instance: JamRepository? = null

        fun getInstance(context: Context): JamRepository {
            return instance ?: synchronized(this) {
                instance ?: JamRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}

package com.spotify.clone.core.social.discord

import android.content.Context
import android.content.SharedPreferences
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.util.Log
import com.spotify.clone.core.download.DownloadQuality
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.notifications.EchoNotificationManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.UUID

data class DiscordPresenceState(
    val isEnabled: Boolean = false,
    val isConnected: Boolean = false,
    val showQualityBadge: Boolean = true,
    val showCoverArt: Boolean = true,
    val activeTrackTitle: String? = null,
    val activeStatusLine: String? = null,
    val transportMode: String = "IPC",
    val lastError: String? = null
)

/**
 * Discord Rich Presence IPC manager for ECHO.
 * Connects via local Discord IPC Unix socket (discord-ipc-0..9) when available,
 * or optional RPC bridge endpoint, broadcasting track title, artist, album,
 * audio quality badge, cover art URL, and playback timestamps.
 */
class DiscordPresenceManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val _state = MutableStateFlow(
        DiscordPresenceState(
            isEnabled = prefs.getBoolean(KEY_ENABLED, false),
            showQualityBadge = prefs.getBoolean(KEY_SHOW_QUALITY, true),
            showCoverArt = prefs.getBoolean(KEY_SHOW_ART, true)
        )
    )
    val state: StateFlow<DiscordPresenceState> = _state.asStateFlow()

    var applicationId: String
        get() = prefs.getString(KEY_APP_ID, DEFAULT_DISCORD_APP_ID) ?: DEFAULT_DISCORD_APP_ID
        set(value) = prefs.edit().putString(KEY_APP_ID, value.trim()).apply()

    var rpcBridgeUrl: String
        get() = prefs.getString(KEY_RPC_BRIDGE_URL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_RPC_BRIDGE_URL, value.trim()).apply()

    private var ipcSocket: LocalSocket? = null
    private var ipcOut: OutputStream? = null
    private var ipcIn: InputStream? = null
    private val presenceMutex = Mutex()
    private val presenceGen = java.util.concurrent.atomic.AtomicInteger(0)

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        presenceGen.incrementAndGet()
        _state.value = _state.value.copy(isEnabled = enabled, lastError = null)
        if (!enabled) {
            clearPresence()
        }
    }

    fun setShowQualityBadge(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_QUALITY, show).apply()
        _state.value = _state.value.copy(showQualityBadge = show)
    }

    fun setShowCoverArt(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_ART, show).apply()
        _state.value = _state.value.copy(showCoverArt = show)
    }

    fun updatePresence(
        track: Track,
        quality: DownloadQuality = DownloadQuality.HIGH_320K,
        isPlaying: Boolean = true,
        positionMs: Long = 0L
    ) {
        if (!_state.value.isEnabled) return
        val opGen = presenceGen.incrementAndGet()

        scope.launch {
            presenceMutex.withLock {
                if (!_state.value.isEnabled || presenceGen.get() != opGen) return@withLock
                val payload = buildActivityPayload(track, quality, isPlaying, positionMs)
                val statusLine = buildStateLine(track, quality)

                val wasConnected = _state.value.isConnected
                val ipcOk = sendViaLocalIpc(payload)
                if (presenceGen.get() != opGen || !_state.value.isEnabled) return@withLock
                if (ipcOk) {
                    _state.value = _state.value.copy(
                        isConnected = true,
                        activeTrackTitle = track.title,
                        activeStatusLine = statusLine,
                        transportMode = "Local IPC",
                        lastError = null
                    )
                    if (!wasConnected) {
                        EchoNotificationManager.showSocialEvent(
                            appContext,
                            title = "Discord Rich Presence Connected",
                            body = "Sharing ${track.title} · ${track.artistName} via Local IPC",
                            deepLink = "settings"
                        )
                    }
                    return@withLock
                }

                val bridgeUrl = rpcBridgeUrl
                if (bridgeUrl.isNotBlank()) {
                    val bridgeOk = sendViaRpcBridge(bridgeUrl, payload)
                    if (presenceGen.get() != opGen || !_state.value.isEnabled) return@withLock
                    if (bridgeOk) {
                        _state.value = _state.value.copy(
                            isConnected = true,
                            activeTrackTitle = track.title,
                            activeStatusLine = statusLine,
                            transportMode = "RPC Bridge",
                            lastError = null
                        )
                        if (!wasConnected) {
                            EchoNotificationManager.showSocialEvent(
                                appContext,
                                title = "Discord Rich Presence Connected",
                                body = "Sharing ${track.title} · ${track.artistName} via RPC Bridge",
                                deepLink = "settings"
                            )
                        }
                        return@withLock
                    }
                }

                _state.value = _state.value.copy(
                    isConnected = false,
                    activeTrackTitle = track.title,
                    activeStatusLine = statusLine,
                    lastError = "Discord IPC socket unavailable on device"
                )
            }
        }
    }

    fun clearPresence() {
        presenceGen.incrementAndGet()
        scope.launch {
            presenceMutex.withLock {
                val clearPayload = JSONObject().apply {
                    put("cmd", "SET_ACTIVITY")
                    put("nonce", UUID.randomUUID().toString())
                    put("args", JSONObject().apply {
                        put("pid", android.os.Process.myPid())
                        put("activity", JSONObject.NULL)
                    })
                }
                sendViaLocalIpc(clearPayload)
                val bridgeUrl = rpcBridgeUrl
                if (bridgeUrl.isNotBlank()) {
                    sendViaRpcBridge(bridgeUrl, clearPayload)
                }
                closeIpc()
                _state.value = _state.value.copy(
                    isConnected = false,
                    activeTrackTitle = null,
                    activeStatusLine = null
                )
            }
        }
    }

    private fun buildStateLine(track: Track, quality: DownloadQuality): String {
        val base = "by ${track.artistName}"
        return if (_state.value.showQualityBadge) {
            "$base • ${quality.badge}"
        } else {
            base
        }
    }

    fun buildActivityPayload(
        track: Track,
        quality: DownloadQuality,
        isPlaying: Boolean,
        positionMs: Long
    ): JSONObject {
        val nowMs = System.currentTimeMillis()
        val activity = JSONObject().apply {
            put("type", 2) // LISTENING
            put("details", track.title.take(128))
            put("state", buildStateLine(track, quality).take(128))

            if (isPlaying && track.durationMs > 0L) {
                val startMs = (nowMs - positionMs.coerceAtLeast(0L))
                val endMs = startMs + track.durationMs
                put("timestamps", JSONObject().apply {
                    put("start", startMs / 1000L)
                    put("end", endMs / 1000L)
                })
            }

            val assets = JSONObject().apply {
                if (_state.value.showCoverArt && track.coverArtUrl.isNotBlank()) {
                    put("large_image", track.coverArtUrl)
                } else {
                    put("large_image", "echo_logo")
                }
                put("large_text", track.albumName.ifBlank { "ECHO Music" }.take(128))
                if (_state.value.showQualityBadge) {
                    put("small_image", "echo_hires")
                    put("small_text", quality.label)
                }
            }
            put("assets", assets)
        }

        return JSONObject().apply {
            put("cmd", "SET_ACTIVITY")
            put("nonce", UUID.randomUUID().toString())
            put("args", JSONObject().apply {
                put("pid", android.os.Process.myPid())
                put("activity", activity)
            })
        }
    }

    private fun ensureIpcConnected(): Boolean {
        if (ipcSocket?.isConnected == true && ipcOut != null) return true
        closeIpc()

        for (i in 0..9) {
            val socketName = "discord-ipc-$i"
            var socket: LocalSocket? = null
            try {
                socket = LocalSocket()
                socket.connect(LocalSocketAddress(socketName, LocalSocketAddress.Namespace.ABSTRACT))
                socket.soTimeout = 3_000
                val out = socket.outputStream
                val input = socket.inputStream

                // Op 0: Handshake
                val handshake = JSONObject().apply {
                    put("v", 1)
                    put("client_id", applicationId)
                }
                writeIpcFrame(out, OP_HANDSHAKE, handshake.toString())
                val ack = readIpcFrame(input) ?: throw IllegalStateException("Discord IPC closed during handshake")
                if (ack.first < 0) throw IllegalStateException("Invalid Discord IPC handshake frame")

                ipcSocket = socket
                ipcOut = out
                ipcIn = input
                return true
            } catch (e: CancellationException) {
                runCatching { socket?.close() }
                throw e
            } catch (_: Exception) {
                runCatching { socket?.close() }
            }
        }
        return false
    }

    private fun sendViaLocalIpc(payload: JSONObject): Boolean {
        return try {
            if (!ensureIpcConnected()) return false
            val out = ipcOut ?: return false
            writeIpcFrame(out, OP_FRAME, payload.toString())
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Discord IPC write failed: ${e.message}")
            closeIpc()
            false
        }
    }

    private fun sendViaRpcBridge(bridgeUrl: String, payload: JSONObject): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            val parsed = URL(bridgeUrl)
            if (parsed.protocol != "http" && parsed.protocol != "https") return false
            conn = (parsed.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 5_000
                readTimeout = 5_000
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(StandardCharsets.UTF_8)) }
            conn.responseCode in 200..299
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Discord RPC bridge failed: ${e.message}")
            false
        } finally {
            conn?.disconnect()
        }
    }

    private fun writeIpcFrame(out: OutputStream, opCode: Int, json: String) {
        val bytes = json.toByteArray(StandardCharsets.UTF_8)
        val header = ByteBuffer.allocate(8)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(opCode)
            .putInt(bytes.size)
            .array()
        out.write(header)
        out.write(bytes)
        out.flush()
    }

    private fun readIpcFrame(input: InputStream): Pair<Int, String>? {
        val header = ByteArray(8)
        var hdrRead = 0
        while (hdrRead < 8) {
            val n = input.read(header, hdrRead, 8 - hdrRead)
            if (n <= 0) return null
            hdrRead += n
        }
        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val op = buf.int
        val len = buf.int.coerceIn(0, 1_048_576)
        val body = ByteArray(len)
        var read = 0
        while (read < len) {
            val n = input.read(body, read, len - read)
            if (n <= 0) return null
            read += n
        }
        return op to String(body, 0, read, StandardCharsets.UTF_8)
    }

    private fun closeIpc() {
        runCatching { ipcOut?.close() }
        runCatching { ipcIn?.close() }
        runCatching { ipcSocket?.close() }
        ipcOut = null
        ipcIn = null
        ipcSocket = null
    }

    companion object {
        private const val TAG = "DiscordPresenceManager"
        private const val PREFS_NAME = "echo_discord_prefs"
        private const val KEY_ENABLED = "discord_enabled"
        private const val KEY_SHOW_QUALITY = "discord_show_quality"
        private const val KEY_SHOW_ART = "discord_show_art"
        private const val KEY_APP_ID = "discord_app_id"
        private const val KEY_RPC_BRIDGE_URL = "discord_rpc_bridge_url"
        private const val DEFAULT_DISCORD_APP_ID = "1200000000000000000"
        private const val OP_HANDSHAKE = 0
        private const val OP_FRAME = 1

        @Volatile
        private var instance: DiscordPresenceManager? = null

        fun getInstance(context: Context): DiscordPresenceManager {
            return instance ?: synchronized(this) {
                instance ?: DiscordPresenceManager(context.applicationContext).also { instance = it }
            }
        }
    }
}

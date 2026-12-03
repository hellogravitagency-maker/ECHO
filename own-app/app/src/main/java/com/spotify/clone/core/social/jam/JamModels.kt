package com.spotify.clone.core.social.jam

import com.spotify.clone.core.model.Track
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID
import kotlin.math.abs

data class JamParticipant(
    val id: String,
    val displayName: String,
    val isHost: Boolean = false
)

data class JamJoinRequest(
    val userId: String,
    val displayName: String,
    val requestedAtMs: Long = System.currentTimeMillis()
)

data class JamQueueItem(
    val slotId: String = UUID.randomUUID().toString(),
    val track: Track,
    val addedByUserId: String,
    val addedByName: String
)

data class JamChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val senderId: String = "",
    val senderName: String,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val isReaction: Boolean = false
)

enum class JamConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    AWAITING_APPROVAL,
    CONNECTED,
    ERROR
}

/**
 * Mirrors Spotify Jam's Listen Along vs In-Person Shared Speaker model:
 * - [LISTEN_ALONG]: every participant plays synced audio on their own device.
 * - [REMOTE_CONTROL]: host speaker plays audio; guests control queue/playback remotely.
 */
enum class JamParticipationMode {
    LISTEN_ALONG,
    REMOTE_CONTROL
}

data class NearbyJamSession(
    val roomCode: String,
    val hostName: String,
    val hostAddress: String,
    val port: Int,
    val trackTitle: String = "",
    val artistName: String = "",
    val participantCount: Int = 1,
    val discoveredAtMs: Long = System.currentTimeMillis()
)

data class JamInviteTarget(
    val roomCode: String,
    val host: String? = null,
    val port: Int? = null,
    val customServerUrl: String? = null
)

data class JamRoomState(
    val roomCode: String = "",
    val hostId: String = "",
    val hostName: String = "",
    val hostAddress: String = "",
    val hostPort: Int = 0,
    val serverUrl: String = "",
    val isLocalHosted: Boolean = false,
    val isCloudActive: Boolean = false,
    val localUserId: String = "",
    val localUserName: String = "Listener",
    val isHost: Boolean = false,
    val status: JamConnectionStatus = JamConnectionStatus.DISCONNECTED,
    val participationMode: JamParticipationMode = JamParticipationMode.LISTEN_ALONG,
    val guestControlsEnabled: Boolean = false,
    val requireHostApproval: Boolean = false,
    val isVideoEnabled: Boolean = false,
    val participants: List<JamParticipant> = emptyList(),
    val pendingJoinRequests: List<JamJoinRequest> = emptyList(),
    val currentTrack: Track? = null,
    val queue: List<JamQueueItem> = emptyList(),
    val queueIndex: Int = 0,
    val positionMs: Long = 0L,
    val stateTimestampMs: Long = 0L,
    val clockOffsetMs: Long = 0L,
    val isPlaying: Boolean = false,
    val revision: Long = 0L,
    val chatMessages: List<JamChatMessage> = emptyList(),
    val errorMessage: String? = null
) {
    val canControlPlayback: Boolean
        get() = isHost || guestControlsEnabled
}

/**
 * Pure-JVM protocol helpers for Spotify-style Jam sync, drift correction,
 * clock calibration, deep-link parsing, and JSON serialization.
 */
object JamProtocol {

    const val NSD_SERVICE_TYPE = "_echo-jam._tcp."
    const val UDP_DISCOVERY_PORT = 45791
    const val DRIFT_THRESHOLD_MS = 1_500L

    fun extrapolatePositionMs(
        positionMs: Long,
        stateTimestampMs: Long,
        isPlaying: Boolean,
        clockOffsetMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
        durationMs: Long = 0L
    ): Long {
        val base = positionMs.coerceAtLeast(0L)
        if (!isPlaying || stateTimestampMs <= 0L) return base
        val estimatedHostNow = nowMs + clockOffsetMs
        val elapsed = (estimatedHostNow - stateTimestampMs).coerceAtLeast(0L)
        val raw = base + elapsed
        return if (durationMs > 0L) raw.coerceAtMost(durationMs) else raw
    }

    fun shouldCorrectDriftMs(
        localPositionMs: Long,
        targetPositionMs: Long,
        thresholdMs: Long = DRIFT_THRESHOLD_MS
    ): Boolean = abs(localPositionMs - targetPositionMs) > thresholdMs

    fun computeClockOffsetMs(
        t1ClientMs: Long,
        serverTimeMs: Long,
        t2ClientMs: Long
    ): Long {
        val rtt = (t2ClientMs - t1ClientMs).coerceAtLeast(0L)
        val clientMidpoint = t1ClientMs + rtt / 2L
        return serverTimeMs - clientMidpoint
    }

    fun buildInviteLink(
        roomCode: String,
        host: String = "",
        port: Int = 0,
        serverUrl: String = ""
    ): String {
        val code = URLEncoder.encode(roomCode.trim().uppercase(), "UTF-8")
        return when {
            host.isNotBlank() && port > 0 ->
                "echo://jam?code=$code&host=${URLEncoder.encode(host.trim(), "UTF-8")}&port=$port"
            serverUrl.isNotBlank() ->
                "echo://jam?code=$code&server=${URLEncoder.encode(serverUrl.trim(), "UTF-8")}"
            else -> "echo://jam?code=$code"
        }
    }

    fun buildShareCodeToken(roomCode: String, host: String, port: Int): String {
        val code = roomCode.trim().uppercase()
        return if (host.isNotBlank() && port > 0) "$code@$host:$port" else code
    }

    fun parseInviteInput(rawInput: String): JamInviteTarget? {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return null

        // 1. echo://jam?code=X9K2M4&host=192.168.1.5&port=54321 or echo://jam/X9K2M4
        if (trimmed.startsWith("echo://", ignoreCase = true)) {
            return runCatching {
                val uri = URI(trimmed)
                val queryParams = parseQuery(uri.rawQuery)
                val pathSeg = uri.path?.trim('/')?.takeIf { it.isNotBlank() }
                val code = (queryParams["code"] ?: pathSeg).orEmpty().trim().uppercase()
                if (code.length < 4) return null
                val host = queryParams["host"]?.trim()?.takeIf { it.isNotBlank() }
                val port = queryParams["port"]?.toIntOrNull()?.takeIf { it in 1..65535 }
                val server = queryParams["server"]?.trim()?.takeIf { it.isNotBlank() }
                JamInviteTarget(
                    roomCode = code,
                    host = host,
                    port = port,
                    customServerUrl = server
                )
            }.getOrNull()
        }

        // 2. ws://... or wss://...
        if (trimmed.startsWith("ws://", ignoreCase = true) ||
            trimmed.startsWith("wss://", ignoreCase = true)
        ) {
            return runCatching {
                val uri = URI(trimmed)
                val queryParams = parseQuery(uri.rawQuery)
                val code = (queryParams["code"] ?: "ROOM01").trim().uppercase()
                val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
                val port = if (uri.port > 0) uri.port else if (uri.scheme.equals("wss", true)) 443 else 80
                JamInviteTarget(
                    roomCode = code,
                    host = host,
                    port = port,
                    customServerUrl = trimmed
                )
            }.getOrNull()
        }

        // 3. CODE@HOST:PORT
        if (trimmed.contains("@")) {
            val codePart = trimmed.substringBefore("@").trim().uppercase()
            val addrPart = trimmed.substringAfter("@").trim()
            val host = addrPart.substringBeforeLast(":").trim().removeSurrounding("[", "]")
            val port = addrPart.substringAfterLast(":", "").toIntOrNull()
            if (codePart.length >= 4 && host.isNotBlank() && port != null && port in 1..65535) {
                return JamInviteTarget(roomCode = codePart, host = host, port = port)
            }
        }

        // 4. Plain room code
        val codeOnly = trimmed.uppercase().filter { it.isLetterOrDigit() }
        if (codeOnly.length in 4..10) {
            return JamInviteTarget(roomCode = codeOnly)
        }
        return null
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (pair in rawQuery.split("&")) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
            val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            out[k] = v
        }
        return out
    }

    fun trackToJson(track: Track): JSONObject = JSONObject().apply {
        put("id", track.id)
        put("title", track.title)
        put("artistName", track.artistName)
        put("albumName", track.albumName)
        put("coverArtUrl", track.coverArtUrl)
        put("durationMs", track.durationMs)
        // Do not leak private local file paths over network; keep http(s) URLs and exact JioSaavn tokens.
        val safeUri = if (
            track.mediaUri.startsWith("http://", true) ||
            track.mediaUri.startsWith("https://", true) ||
            track.mediaUri.startsWith("saavn_enc:", true)
        ) {
            track.mediaUri
        } else {
            ""
        }
        put("mediaUri", safeUri)
        put("genre", track.genre)
        put("releaseYear", track.releaseYear)
        track.badgeLabel?.let { put("badgeLabel", it) }
    }

    fun parseTrackJson(obj: JSONObject?): Track? {
        if (obj == null) return null
        val title = obj.optString("title").trim()
        val id = obj.optString("id").trim()
        if (id.isBlank() && title.isBlank()) return null
        return Track(
            id = id.ifBlank { "${title}_${obj.optString("artistName")}".hashCode().toString() },
            title = title.ifBlank { "Unknown Track" },
            artistName = obj.optString("artistName", "Unknown Artist"),
            albumName = obj.optString("albumName", ""),
            coverArtUrl = obj.optString("coverArtUrl", ""),
            durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L),
            mediaUri = obj.optString("mediaUri", ""),
            genre = obj.optString("genre", "All"),
            releaseYear = obj.optString("releaseYear", ""),
            badgeLabel = obj.optString("badgeLabel", "").ifBlank { null }
        )
    }

    fun queueToJson(queue: List<JamQueueItem>): JSONArray = JSONArray().apply {
        queue.forEach { item ->
            put(JSONObject().apply {
                put("slotId", item.slotId)
                put("addedByUserId", item.addedByUserId)
                put("addedByName", item.addedByName)
                put("track", trackToJson(item.track))
            })
        }
    }

    fun parseQueueJson(arr: JSONArray?): List<JamQueueItem> {
        if (arr == null) return emptyList()
        val out = ArrayList<JamQueueItem>(arr.length())
        for (i in 0 until arr.length()) {
            val itemObj = arr.optJSONObject(i) ?: continue
            val track = parseTrackJson(itemObj.optJSONObject("track")) ?: continue
            out.add(
                JamQueueItem(
                    slotId = itemObj.optString("slotId").ifBlank { UUID.randomUUID().toString() },
                    track = track,
                    addedByUserId = itemObj.optString("addedByUserId"),
                    addedByName = itemObj.optString("addedByName", "Listener")
                )
            )
        }
        return out
    }
}

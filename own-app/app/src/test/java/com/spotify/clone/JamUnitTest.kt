package com.spotify.clone

import com.spotify.clone.core.model.Track
import com.spotify.clone.core.social.jam.JamHostServer
import com.spotify.clone.core.social.jam.JamProtocol
import com.spotify.clone.core.social.jam.JamQueueItem
import com.spotify.clone.core.social.jam.JamRoomCrypto
import com.spotify.clone.core.social.jam.JamRoomState
import com.spotify.clone.core.social.jam.JamWebSocketCodec
import com.spotify.clone.core.social.jam.MqttCodec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class JamUnitTest {

    private fun sampleTrack(id: String = "t_1", uri: String = "https://cdn.example.com/song.m4a") = Track(
        id = id,
        title = "Blinding Lights",
        artistName = "The Weeknd",
        albumName = "After Hours",
        coverArtUrl = "https://cdn.example.com/cover.jpg",
        durationMs = 200_000L,
        mediaUri = uri
    )

    @Test
    fun webSocketCodec_acceptKeyMatchesRfc6455Vector() {
        assertEquals(
            "s3pPLMBiTxaQ9kYGzzhZRbK+xOo=",
            JamWebSocketCodec.computeAcceptKey("dGhlIHNhbXBsZSBub25jZQ==")
        )
    }

    @Test
    fun webSocketCodec_roundTripsMaskedAndMediumFrames() {
        val out = ByteArrayOutputStream()
        val largeText = "ECHO_JAM_" + "x".repeat(400)
        JamWebSocketCodec.writeFrame(
            out = out,
            opcode = JamWebSocketCodec.OPCODE_TEXT,
            payload = largeText.toByteArray(StandardCharsets.UTF_8),
            maskPayload = true
        )
        val frame = JamWebSocketCodec.readMessage(ByteArrayInputStream(out.toByteArray()))
        assertNotNull(frame)
        assertEquals(JamWebSocketCodec.OPCODE_TEXT, frame!!.opcode)
        assertEquals(largeText, frame.payloadText)
    }

    @Test
    fun protocol_parsesAllInviteFormatsAndBuildsDeepLink() {
        val deepLink = JamProtocol.buildInviteLink("x9k2m4", "192.168.1.42", 51234)
        assertEquals("echo://jam?code=X9K2M4&host=192.168.1.42&port=51234", deepLink)

        val parsedLink = JamProtocol.parseInviteInput(deepLink)
        assertNotNull(parsedLink)
        assertEquals("X9K2M4", parsedLink!!.roomCode)
        assertEquals("192.168.1.42", parsedLink.host)
        assertEquals(51234, parsedLink.port)

        val parsedToken = JamProtocol.parseInviteInput("ab12cd@10.0.0.5:44000")
        assertNotNull(parsedToken)
        assertEquals("AB12CD", parsedToken!!.roomCode)
        assertEquals("10.0.0.5", parsedToken.host)
        assertEquals(44000, parsedToken.port)

        val parsedCode = JamProtocol.parseInviteInput("x9-k2m4")
        assertNotNull(parsedCode)
        assertEquals("X9K2M4", parsedCode!!.roomCode)
        assertNull(parsedCode.host)

        val parsedWs = JamProtocol.parseInviteInput("ws://192.168.1.9:9000/ws?code=Q7W8E9")
        assertNotNull(parsedWs)
        assertEquals("Q7W8E9", parsedWs!!.roomCode)
        assertEquals("192.168.1.9", parsedWs.host)
        assertEquals(9000, parsedWs.port)
    }

    @Test
    fun protocol_extrapolatesPositionAndDriftAndStripsLocalFileUris() {
        val extrapolated = JamProtocol.extrapolatePositionMs(
            positionMs = 10_000L,
            stateTimestampMs = 1_000_000L,
            isPlaying = true,
            clockOffsetMs = 500L,
            nowMs = 1_002_000L,
            durationMs = 200_000L
        )
        assertEquals(12_500L, extrapolated)

        val paused = JamProtocol.extrapolatePositionMs(
            positionMs = 10_000L,
            stateTimestampMs = 1_000_000L,
            isPlaying = false,
            clockOffsetMs = 500L,
            nowMs = 1_010_000L,
            durationMs = 200_000L
        )
        assertEquals(10_000L, paused)

        assertFalse(JamProtocol.shouldCorrectDriftMs(10_000L, 10_900L))
        assertTrue(JamProtocol.shouldCorrectDriftMs(10_000L, 12_500L))

        val offset = JamProtocol.computeClockOffsetMs(t1ClientMs = 1_000L, serverTimeMs = 2_550L, t2ClientMs = 1_100L)
        assertEquals(1_500L, offset)

        val localTrack = sampleTrack(uri = "file:///storage/emulated/0/Music/song.mp3")
        val json = JamProtocol.trackToJson(localTrack)
        assertEquals("", json.optString("mediaUri"))

        val remoteTrack = sampleTrack(uri = "https://aac.saavncdn.com/song.mp4")
        val parsed = JamProtocol.parseTrackJson(JamProtocol.trackToJson(remoteTrack))
        assertEquals("https://aac.saavncdn.com/song.mp4", parsed?.mediaUri)

        val saavnEncTrack = sampleTrack(uri = "saavn_enc:abc123XYZ=").copy(genre = "Telugu", badgeLabel = "Telugu")
        val parsedEnc = JamProtocol.parseTrackJson(JamProtocol.trackToJson(saavnEncTrack))
        assertEquals("saavn_enc:abc123XYZ=", parsedEnc?.mediaUri)
        assertEquals("Telugu", parsedEnc?.genre)
        assertEquals("Telugu", parsedEnc?.badgeLabel)
    }

    @Test
    fun hostServer_handlesJoinStateSyncQueueOnlyModeAndApproval() {
        val commands = CopyOnWriteArrayList<JamHostServer.HostCommand>()
        val commandLatch = CountDownLatch(1)
        val server = JamHostServer(
            onHostCommandReceived = { cmd ->
                commands.add(cmd)
                if (cmd is JamHostServer.HostCommand.RequestQueueAdd) {
                    commandLatch.countDown()
                }
            }
        )

        val track = sampleTrack()
        val port = server.start(
            roomCode = "JAM999",
            hostId = "host_1",
            hostName = "HostUser",
            guestControlsEnabled = false, // Queue-only mode
            requireHostApproval = true,
            initialTrack = track,
            initialQueue = listOf(JamQueueItem(slotId = "s1", track = track, addedByUserId = "host_1", addedByName = "HostUser")),
            initialQueueIndex = 0,
            initialPositionMs = 4_200L,
            initialPlaying = true
        )
        assertTrue(port > 0)

        try {
            Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 5_000
                val out = sock.getOutputStream()
                val input = BufferedInputStream(sock.getInputStream())
                JamWebSocketCodec.performClientHandshake(out, input, "127.0.0.1", port, "/ws")

                fun sendObj(obj: JSONObject) {
                    JamWebSocketCodec.writeFrame(
                        out,
                        JamWebSocketCodec.OPCODE_TEXT,
                        obj.toString().toByteArray(StandardCharsets.UTF_8),
                        maskPayload = true
                    )
                }

                // 1. Guest requests to join while requireHostApproval = true
                sendObj(JSONObject().apply {
                    put("type", "JOIN")
                    put("roomCode", "JAM999")
                    put("userId", "guest_1")
                    put("userName", "GuestUser")
                })

                val pendingResp = JSONObject(JamWebSocketCodec.readMessage(input)!!.payloadText)
                assertEquals("JOIN_PENDING", pendingResp.optString("type"))

                // 2. Host approves guest_1
                server.approveJoinRequest("guest_1")

                val welcome = JSONObject(JamWebSocketCodec.readMessage(input)!!.payloadText)
                assertEquals("WELCOME", welcome.optString("type"))
                assertFalse(welcome.optBoolean("isHost"))

                val sync = JSONObject(JamWebSocketCodec.readMessage(input)!!.payloadText)
                assertEquals("STATE_SYNC", sync.optString("type"))
                assertEquals("JAM999", sync.optString("roomCode"))
                assertEquals(false, sync.optBoolean("guestControlsEnabled"))
                assertEquals(2, sync.getJSONArray("participants").length())
                assertEquals("Blinding Lights", sync.getJSONObject("track").optString("title"))

                // 3. In Queue-Only mode, playback control is rejected
                sendObj(JSONObject().apply {
                    put("type", "REQUEST_PLAYBACK")
                    put("action", "TOGGLE_PLAY")
                    put("isPlaying", false)
                    put("positionMs", 5_000L)
                })
                val errResp = JSONObject(JamWebSocketCodec.readMessage(input)!!.payloadText)
                assertEquals("ERROR", errResp.optString("type"))
                assertTrue(errResp.optString("message").contains("queue-only", ignoreCase = true))

                // 4. In Queue-Only mode, QUEUE_ADD still succeeds!
                sendObj(JSONObject().apply {
                    put("type", "QUEUE_ADD")
                    put("playNext", true)
                    put("track", JamProtocol.trackToJson(sampleTrack(id = "t_2")))
                })
                assertTrue(commandLatch.await(3, TimeUnit.SECONDS))
                val added = commands.filterIsInstance<JamHostServer.HostCommand.RequestQueueAdd>().first()
                assertEquals("t_2", added.item.track.id)
                assertEquals("GuestUser", added.item.addedByName)
                assertTrue(added.playNext)

                // 5. PING/PONG clock sync
                sendObj(JSONObject().apply {
                    put("type", "PING")
                    put("t1", 123456L)
                })
                val pong = JSONObject(JamWebSocketCodec.readMessage(input)!!.payloadText)
                assertEquals("PONG", pong.optString("type"))
                assertEquals(123456L, pong.optLong("t1"))
                assertTrue(pong.optLong("serverTimeMs") > 0L)
            }
        } finally {
            server.stop()
        }
    }

    @Test
    fun cloudCryptoAndMqttCodec_roundTripSafely() {
        val room = "K7M9P2"
        val secretMsg = """{"type":"STATE_SYNC","track":"Starboy"}"""
        val encrypted = JamRoomCrypto.encrypt(room, secretMsg)
        assertFalse(String(encrypted, StandardCharsets.UTF_8).contains("Starboy"))
        assertEquals(secretMsg, JamRoomCrypto.decrypt("k7m9p2", encrypted))
        assertNull(JamRoomCrypto.decrypt("WRONG1", encrypted))
        assertEquals(JamRoomCrypto.topicBase("K7M9P2"), JamRoomCrypto.topicBase("k7m9p2"))

        val connectBytes = MqttCodec.encodeConnect(
            clientId = "echo_1",
            keepAliveSeconds = 25,
            willTopic = "ej2/test/events",
            willPayload = byteArrayOf(1, 2, 3)
        )
        val connPkt = MqttCodec.readPacket(ByteArrayInputStream(connectBytes))
        assertNotNull(connPkt)
        assertEquals(MqttCodec.TYPE_CONNECT, connPkt!!.type)

        val pubBytes = MqttCodec.encodePublish("ej2/test/state", encrypted, retain = true)
        val pubPkt = MqttCodec.readPacket(ByteArrayInputStream(pubBytes))
        assertNotNull(pubPkt)
        assertEquals(MqttCodec.TYPE_PUBLISH, pubPkt!!.type)
        assertEquals(0x01, pubPkt.flags and 0x01)
        val parsed = MqttCodec.parsePublish(pubPkt.flags, pubPkt.payload)
        assertNotNull(parsed)
        assertEquals("ej2/test/state", parsed!!.first)
        assertEquals(secretMsg, JamRoomCrypto.decrypt(room, parsed.second))
    }

    @Test
    fun hostServer_bridgesExternalCloudRelayGuestsWithLanRoom() {
        val relayBroadcasts = CopyOnWriteArrayList<JSONObject>()
        val relayDirects = CopyOnWriteArrayList<Pair<String, JSONObject>>()
        val commands = CopyOnWriteArrayList<JamHostServer.HostCommand>()

        val server = JamHostServer(
            onHostCommandReceived = { commands.add(it) },
            onRelayBroadcast = { relayBroadcasts.add(it) },
            onRelayDirectEvent = { uid, json -> relayDirects.add(uid to json) }
        )

        val track = sampleTrack()
        server.start(
            roomCode = "CLD123",
            hostId = "host_1",
            hostName = "Host",
            guestControlsEnabled = true,
            requireHostApproval = false,
            initialTrack = track,
            initialQueue = emptyList(),
            initialQueueIndex = 0,
            initialPositionMs = 0L,
            initialPlaying = true
        )

        try {
            server.handleExternalRelayMessage(JSONObject().apply {
                put("type", "JOIN")
                put("roomCode", "CLD123")
                put("userId", "cloud_guest_1")
                put("userName", "RemoteFriend")
            })

            assertTrue(relayDirects.any { it.first == "cloud_guest_1" && it.second.optString("type") == "WELCOME" })
            val lastSync = relayBroadcasts.lastOrNull { it.optString("type") == "STATE_SYNC" }
            assertNotNull(lastSync)
            assertEquals(2, lastSync!!.getJSONArray("participants").length())

            server.handleExternalRelayMessage(JSONObject().apply {
                put("type", "QUEUE_ADD")
                put("userId", "cloud_guest_1")
                put("userName", "RemoteFriend")
                put("playNext", false)
                put("track", JamProtocol.trackToJson(sampleTrack(id = "t_cloud")))
            })

            val added = commands.filterIsInstance<JamHostServer.HostCommand.RequestQueueAdd>().firstOrNull()
            assertNotNull(added)
            assertEquals("t_cloud", added!!.item.track.id)
            assertEquals("RemoteFriend", added.item.addedByName)

            server.handleExternalRelayMessage(JSONObject().apply {
                put("type", "SET_VIDEO")
                put("userId", "cloud_guest_1")
                put("enabled", true)
            })
            val videoSync = relayBroadcasts.lastOrNull { it.optString("type") == "STATE_SYNC" }
            assertNotNull(videoSync)
            assertTrue(videoSync!!.optBoolean("isVideoEnabled"))

            server.handleExternalRelayMessage(JSONObject().apply {
                put("type", "LEAVE")
                put("userId", "cloud_guest_1")
            })
            val afterLeave = relayBroadcasts.lastOrNull { it.optString("type") == "STATE_SYNC" }
            assertEquals(1, afterLeave!!.getJSONArray("participants").length())
        } finally {
            server.stop()
        }
    }

    @Test
    fun roomState_defaultsToHostOnlyPlaybackControls() {
        val guestState = JamRoomState(roomCode = "ABC123", isHost = false)
        assertFalse(guestState.guestControlsEnabled)
        assertFalse(guestState.canControlPlayback)

        val hostState = JamRoomState(roomCode = "ABC123", isHost = true)
        assertFalse(hostState.guestControlsEnabled)
        assertTrue(hostState.canControlPlayback)

        val sharedControlsGuest = guestState.copy(guestControlsEnabled = true)
        assertTrue(sharedControlsGuest.canControlPlayback)
    }

    @Test
    fun hostServer_returnsNotFoundErrorForWrongRoomCodeOnLanAndCloud() {
        val relayDirects = CopyOnWriteArrayList<Pair<String, JSONObject>>()
        val server = JamHostServer(
            onRelayDirectEvent = { uid, json -> relayDirects.add(uid to json) }
        )
        val port = server.start(
            roomCode = "RIGHT1",
            hostId = "host_1",
            hostName = "Host",
            guestControlsEnabled = false,
            requireHostApproval = false,
            initialTrack = sampleTrack(),
            initialQueue = emptyList(),
            initialQueueIndex = 0,
            initialPositionMs = 0L,
            initialPlaying = false
        )
        try {
            // 1. LAN wrong room code -> ERROR "Room WRONG9 not found..."
            Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 5_000
                val out = sock.getOutputStream()
                val input = BufferedInputStream(sock.getInputStream())
                JamWebSocketCodec.performClientHandshake(out, input, "127.0.0.1", port, "/ws")
                JamWebSocketCodec.writeFrame(
                    out,
                    JamWebSocketCodec.OPCODE_TEXT,
                    JSONObject().apply {
                        put("type", "JOIN")
                        put("roomCode", "WRONG9")
                        put("userId", "guest_wrong")
                        put("userName", "Guest")
                    }.toString().toByteArray(StandardCharsets.UTF_8),
                    maskPayload = true
                )
                val errResp = JSONObject(JamWebSocketCodec.readMessage(input)!!.payloadText)
                assertEquals("ERROR", errResp.optString("type"))
                assertTrue(errResp.optString("message").contains("not found", ignoreCase = true))
            }

            // 2. Cloud relay wrong room code -> ERROR "Room BAD999 not found"
            server.handleExternalRelayMessage(JSONObject().apply {
                put("type", "JOIN")
                put("roomCode", "BAD999")
                put("userId", "cloud_wrong")
                put("userName", "RemoteGuest")
            })
            val cloudErr = relayDirects.firstOrNull { it.first == "cloud_wrong" }?.second
            assertNotNull(cloudErr)
            assertEquals("ERROR", cloudErr!!.optString("type"))
            assertTrue(cloudErr.optString("message").contains("not found", ignoreCase = true))
        } finally {
            server.stop()
        }
    }

    @Test
    fun hostServer_keepsPendingCloudGuestAcrossShortPruneAndDeliversWelcomeOnApprove() {
        val relayDirects = CopyOnWriteArrayList<Pair<String, JSONObject>>()
        val relayBroadcasts = CopyOnWriteArrayList<JSONObject>()
        val server = JamHostServer(
            onRelayBroadcast = { relayBroadcasts.add(it) },
            onRelayDirectEvent = { uid, json -> relayDirects.add(uid to json) }
        )
        server.start(
            roomCode = "APPRV1",
            hostId = "host_1",
            hostName = "Host",
            guestControlsEnabled = true,
            requireHostApproval = true,
            initialTrack = sampleTrack(),
            initialQueue = emptyList(),
            initialQueueIndex = 0,
            initialPositionMs = 1_500L,
            initialPlaying = true
        )
        try {
            server.handleExternalRelayMessage(JSONObject().apply {
                put("type", "JOIN")
                put("roomCode", "APPRV1")
                put("userId", "cloud_waiter")
                put("userName", "Waiter")
            })
            assertTrue(relayDirects.any { it.first == "cloud_waiter" && it.second.optString("type") == "JOIN_PENDING" })

            // Short prune window should not drop a guest waiting for host approval
            server.pruneStaleCloudGuests(maxAgeMs = 0L)

            server.approveJoinRequest("cloud_waiter")
            assertTrue(relayDirects.any { it.first == "cloud_waiter" && it.second.optString("type") == "WELCOME" })
            val sync = relayBroadcasts.lastOrNull { it.optString("type") == "STATE_SYNC" }
            assertNotNull(sync)
            val participants = sync!!.getJSONArray("participants")
            assertEquals(2, participants.length())
        } finally {
            server.stop()
        }
    }
}

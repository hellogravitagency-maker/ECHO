package com.spotify.clone.core.social.jam

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * End-to-end encrypted (AES-256-GCM) topic & payload crypto derived from the Jam room code.
 * Ensures public MQTT relay brokers never see track titles, usernames, or chat text.
 */
object JamRoomCrypto {

    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private val random = SecureRandom()

    fun topicBase(roomCode: String): String {
        val digest = sha256("ECHO_JAM_TOPIC_V2:${roomCode.trim().uppercase()}")
        return "ej2/" + digest.take(12).joinToString("") { "%02x".format(it) }
    }

    fun encrypt(roomCode: String, plaintext: String): ByteArray {
        val key = deriveKey(roomCode)
        val iv = ByteArray(GCM_IV_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        return ByteArray(iv.size + ciphertext.size).apply {
            System.arraycopy(iv, 0, this, 0, iv.size)
            System.arraycopy(ciphertext, 0, this, iv.size, ciphertext.size)
        }
    }

    fun decrypt(roomCode: String, encrypted: ByteArray): String? {
        if (encrypted.size <= GCM_IV_BYTES + 16) return null
        return runCatching {
            val iv = encrypted.copyOfRange(0, GCM_IV_BYTES)
            val body = encrypted.copyOfRange(GCM_IV_BYTES, encrypted.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, deriveKey(roomCode), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(body), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    private fun deriveKey(roomCode: String): SecretKeySpec {
        val hash = sha256("ECHO_JAM_KEY_V2:${roomCode.trim().uppercase()}")
        return SecretKeySpec(hash, "AES")
    }

    private fun sha256(input: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(input.toByteArray(StandardCharsets.UTF_8))
}

/**
 * Minimal pure-Kotlin MQTT 3.1.1 binary packet codec (QoS 0 pub/sub + LWT + keepalive).
 */
object MqttCodec {

    const val TYPE_CONNECT = 1
    const val TYPE_CONNACK = 2
    const val TYPE_PUBLISH = 3
    const val TYPE_SUBSCRIBE = 8
    const val TYPE_SUBACK = 9
    const val TYPE_PINGREQ = 12
    const val TYPE_PINGRESP = 13
    const val TYPE_DISCONNECT = 14

    data class Packet(val type: Int, val flags: Int, val payload: ByteArray)

    fun encodeConnect(
        clientId: String,
        keepAliveSeconds: Int = 25,
        willTopic: String? = null,
        willPayload: ByteArray? = null
    ): ByteArray {
        val vhAndPayload = ByteArrayOutputStream()
        // Protocol Name "MQTT", Level 4 (3.1.1)
        writeUtf8(vhAndPayload, "MQTT")
        vhAndPayload.write(4)
        val hasWill = !willTopic.isNullOrBlank() && willPayload != null
        var connectFlags = 0x02 // Clean Session
        if (hasWill) connectFlags = connectFlags or 0x04
        vhAndPayload.write(connectFlags)
        writeU16(vhAndPayload, keepAliveSeconds)

        writeUtf8(vhAndPayload, clientId)
        if (hasWill) {
            writeUtf8(vhAndPayload, willTopic!!)
            writeU16(vhAndPayload, willPayload!!.size)
            vhAndPayload.write(willPayload)
        }
        return wrapPacket(TYPE_CONNECT, 0, vhAndPayload.toByteArray())
    }

    fun encodeSubscribe(packetId: Int, topics: List<String>): ByteArray {
        val body = ByteArrayOutputStream()
        writeU16(body, packetId)
        topics.forEach { t ->
            writeUtf8(body, t)
            body.write(0) // QoS 0
        }
        return wrapPacket(TYPE_SUBSCRIBE, 0x02, body.toByteArray())
    }

    fun encodePublish(topic: String, payload: ByteArray, retain: Boolean): ByteArray {
        val body = ByteArrayOutputStream(topic.length + payload.size + 4)
        writeUtf8(body, topic)
        body.write(payload)
        val flags = if (retain) 0x01 else 0x00
        return wrapPacket(TYPE_PUBLISH, flags, body.toByteArray())
    }

    fun encodePingReq(): ByteArray = byteArrayOf((TYPE_PINGREQ shl 4).toByte(), 0)

    fun encodeDisconnect(): ByteArray = byteArrayOf((TYPE_DISCONNECT shl 4).toByte(), 0)

    fun readPacket(input: InputStream): Packet? {
        val first = input.read()
        if (first == -1) return null
        val type = (first ushr 4) and 0x0F
        val flags = first and 0x0F
        val remainingLen = readRemainingLength(input)
        if (remainingLen < 0 || remainingLen > 2 * 1024 * 1024) {
            throw IOException("MQTT packet length out of bounds: $remainingLen")
        }
        val payload = ByteArray(remainingLen)
        if (remainingLen > 0) readExact(input, payload)
        return Packet(type, flags, payload)
    }

    fun parsePublish(flags: Int, payload: ByteArray): Pair<String, ByteArray>? {
        if (payload.size < 2) return null
        val topicLen = ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF)
        var offset = 2 + topicLen
        if (offset > payload.size) return null
        val topic = String(payload, 2, topicLen, StandardCharsets.UTF_8)
        val qos = (flags ushr 1) and 0x03
        if (qos > 0) offset += 2 // skip packetId if QoS > 0
        if (offset > payload.size) return null
        return topic to payload.copyOfRange(offset, payload.size)
    }

    private fun wrapPacket(type: Int, flags: Int, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(body.size + 5)
        out.write((type shl 4) or (flags and 0x0F))
        var x = body.size
        do {
            var digit = x and 0x7F
            x = x ushr 7
            if (x > 0) digit = digit or 0x80
            out.write(digit)
        } while (x > 0)
        out.write(body)
        return out.toByteArray()
    }

    private fun writeUtf8(out: ByteArrayOutputStream, text: String) {
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        writeU16(out, bytes.size)
        out.write(bytes)
    }

    private fun writeU16(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun readRemainingLength(input: InputStream): Int {
        var multiplier = 1
        var value = 0
        var count = 0
        while (count < 4) {
            val encoded = input.read()
            if (encoded == -1) throw EOFException("EOF reading MQTT remaining length")
            value += (encoded and 0x7F) * multiplier
            if ((encoded and 0x80) == 0) return value
            multiplier *= 128
            count++
        }
        throw IOException("Malformed MQTT remaining length")
    }

    private fun readExact(input: InputStream, dest: ByteArray) {
        var off = 0
        while (off < dest.size) {
            val n = input.read(dest, off, dest.size - off)
            if (n == -1) throw EOFException("Unexpected EOF in MQTT packet")
            off += n
        }
    }
}

/**
 * Cross-network Jam relay over TLS (MQTT 3.1.1 on port 8883 with AES-256-GCM encrypted payloads).
 * Enables Emulator <-> Physical Device, Wi-Fi <-> Mobile Data, and remote friends to Jam
 * using only the 6-character room code or `echo://jam` deep link.
 */
class JamCloudRelay(
    private val logger: (String) -> Unit = {},
    private val onConnected: (brokerHost: String) -> Unit = {},
    private val onMessageReceived: (JSONObject) -> Unit = {},
    private val onDisconnected: (reason: String?) -> Unit = {}
) {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    @OptIn(ExperimentalCoroutinesApi::class)
    private val publishDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val active = AtomicBoolean(false)
    private val packetIdGen = AtomicInteger(1)
    private val connectionGen = AtomicInteger(0)
    private val writeLock = Any()

    @Volatile
    private var socket: Socket? = null
    @Volatile
    private var outputStream: OutputStream? = null
    private var readerJob: Job? = null
    private var keepAliveJob: Job? = null

    @Volatile
    private var currentRoomCode: String = ""
    @Volatile
    private var currentTopicBase: String = ""
    @Volatile
    private var currentIsHost: Boolean = false
    @Volatile
    var connectedBrokerHost: String = ""
        private set

    fun start(
        roomCode: String,
        localUserId: String,
        isHost: Boolean,
        initialStateJson: JSONObject? = null,
        initialJoinJson: JSONObject? = null
    ) {
        stop(sendRoomEnded = false)
        val sessionGen = connectionGen.incrementAndGet()
        currentRoomCode = roomCode.trim().uppercase()
        currentTopicBase = JamRoomCrypto.topicBase(currentRoomCode)
        currentIsHost = isHost
        active.set(true)

        readerJob = scope.launch {
            var connectedOnce = false
            for ((brokerHost, brokerPort) in BROKERS) {
                if (!active.get() || connectedOnce || connectionGen.get() != sessionGen) break
                try {
                    val tcp = Socket()
                    val ssl = try {
                        tcp.connect(InetSocketAddress(brokerHost, brokerPort), CONNECT_TIMEOUT_MS)
                        val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
                        (sslFactory.createSocket(tcp, brokerHost, brokerPort, true) as SSLSocket).apply {
                            soTimeout = 35_000
                            startHandshake()
                        }
                    } catch (e: Exception) {
                        runCatching { tcp.close() }
                        throw e
                    }
                    if (!active.get() || connectionGen.get() != sessionGen) {
                        runCatching { ssl.close() }
                        break
                    }
                    socket = ssl
                    val input = BufferedInputStream(ssl.getInputStream())
                    val out = ssl.getOutputStream()
                    outputStream = out

                    val willTopic = if (isHost) "$currentTopicBase/events" else null
                    val willPayload = if (isHost) {
                        val endJson = JSONObject().apply {
                            put("type", "ROOM_ENDED")
                            put("roomCode", currentRoomCode)
                            put("reason", "Host disconnected")
                        }.toString()
                        JamRoomCrypto.encrypt(currentRoomCode, endJson)
                    } else null

                    val clientId = "ej_${localUserId.take(10)}_${UUID.randomUUID().toString().take(6)}"
                    writePacket(
                        MqttCodec.encodeConnect(
                            clientId = clientId,
                            keepAliveSeconds = KEEP_ALIVE_SEC,
                            willTopic = willTopic,
                            willPayload = willPayload
                        ),
                        targetOut = out
                    )

                    val connack = MqttCodec.readPacket(input)
                    if (connack == null || connack.type != MqttCodec.TYPE_CONNACK || connack.payload.size < 2 || connack.payload[1].toInt() != 0) {
                        throw IOException("Broker $brokerHost rejected MQTT CONNECT")
                    }

                    val topics = if (isHost) {
                        listOf("$currentTopicBase/cmd", "$currentTopicBase/chat")
                    } else {
                        listOf("$currentTopicBase/state", "$currentTopicBase/events", "$currentTopicBase/chat")
                    }
                    writePacket(MqttCodec.encodeSubscribe(packetIdGen.getAndIncrement(), topics), targetOut = out)

                    // Wait briefly for SUBACK so broker registers subscriptions before we publish JOIN/STATE.
                    val prevTimeout = ssl.soTimeout
                    ssl.soTimeout = 2_500
                    try {
                        val subDeadline = System.currentTimeMillis() + 2_500L
                        while (isActive && active.get() && !ssl.isClosed && System.currentTimeMillis() < subDeadline) {
                            val pkt = try {
                                MqttCodec.readPacket(input)
                            } catch (_: java.net.SocketTimeoutException) {
                                break
                            } ?: throw IOException("Broker closed before SUBACK")
                            if (pkt.type == MqttCodec.TYPE_SUBACK) break
                            if (pkt.type == MqttCodec.TYPE_PUBLISH) {
                                dispatchPublishedPacket(pkt)
                            }
                        }
                    } finally {
                        runCatching { ssl.soTimeout = prevTimeout }
                    }

                    connectedBrokerHost = brokerHost
                    connectedOnce = true
                    onConnected(brokerHost)

                    if (isHost && initialStateJson != null) {
                        publishStateSnapshot(initialStateJson)
                    } else if (!isHost && initialJoinJson != null) {
                        publishCommand(initialJoinJson)
                    }

                    startKeepAliveLoop(sessionGen, ssl, out)

                    while (isActive && active.get() && !ssl.isClosed && connectionGen.get() == sessionGen) {
                        val pkt = MqttCodec.readPacket(input) ?: break
                        if (pkt.type == MqttCodec.TYPE_PUBLISH) {
                            dispatchPublishedPacket(pkt)
                        }
                    }
                    break
                } catch (e: CancellationException) {
                    closeSessionSockets(sessionGen, sslToClose = socket)
                    throw e
                } catch (e: Exception) {
                    logger("Cloud relay $brokerHost error: ${e.message}")
                    closeSessionSockets(sessionGen)
                    if (!active.get() || connectedOnce || connectionGen.get() != sessionGen) break
                }
            }

            if (connectionGen.get() == sessionGen && active.compareAndSet(true, false)) {
                keepAliveJob?.cancel()
                closeSessionSockets(sessionGen)
                onDisconnected(if (connectedOnce) "Cloud relay connection lost" else "Unable to reach Jam cloud relay")
            }
        }
    }

    private fun dispatchPublishedPacket(pkt: MqttCodec.Packet) {
        val parsed = MqttCodec.parsePublish(pkt.flags, pkt.payload) ?: return
        val (_, rawBytes) = parsed
        if (rawBytes.isEmpty()) return
        val plaintext = JamRoomCrypto.decrypt(currentRoomCode, rawBytes) ?: return
        val json = runCatching { JSONObject(plaintext) }.getOrNull() ?: return
        onMessageReceived(json)
    }

    fun publishStateSnapshot(stateSyncJson: JSONObject) {
        if (!active.get() || !currentIsHost) return
        val expectedGen = connectionGen.get()
        val encrypted = JamRoomCrypto.encrypt(currentRoomCode, stateSyncJson.toString())
        val topicBase = currentTopicBase
        scope.launch(publishDispatcher) {
            if (!active.get() || connectionGen.get() != expectedGen) return@launch
            try {
                writePacket(MqttCodec.encodePublish("$topicBase/events", encrypted, retain = false))
                writePacket(MqttCodec.encodePublish("$topicBase/state", encrypted, retain = true))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleWriteFailure(expectedGen, e)
            }
        }
    }

    fun publishEvent(json: JSONObject) {
        if (!active.get()) return
        val expectedGen = connectionGen.get()
        val encrypted = JamRoomCrypto.encrypt(currentRoomCode, json.toString())
        val topicBase = currentTopicBase
        scope.launch(publishDispatcher) {
            if (!active.get() || connectionGen.get() != expectedGen) return@launch
            try {
                writePacket(MqttCodec.encodePublish("$topicBase/events", encrypted, retain = false))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleWriteFailure(expectedGen, e)
            }
        }
    }

    fun publishCommand(json: JSONObject) {
        if (!active.get()) return
        val expectedGen = connectionGen.get()
        val encrypted = JamRoomCrypto.encrypt(currentRoomCode, json.toString())
        val topicBase = currentTopicBase
        scope.launch(publishDispatcher) {
            if (!active.get() || connectionGen.get() != expectedGen) return@launch
            try {
                writePacket(MqttCodec.encodePublish("$topicBase/cmd", encrypted, retain = false))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleWriteFailure(expectedGen, e)
            }
        }
    }

    fun publishChatOrReaction(json: JSONObject) {
        if (!active.get()) return
        val expectedGen = connectionGen.get()
        val encrypted = JamRoomCrypto.encrypt(currentRoomCode, json.toString())
        val topicBase = currentTopicBase
        scope.launch(publishDispatcher) {
            if (!active.get() || connectionGen.get() != expectedGen) return@launch
            try {
                writePacket(MqttCodec.encodePublish("$topicBase/chat", encrypted, retain = false))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleWriteFailure(expectedGen, e)
            }
        }
    }

    fun stop(sendRoomEnded: Boolean = false) {
        connectionGen.incrementAndGet()
        val wasActive = active.getAndSet(false)
        val wasHost = currentIsHost
        val topicBase = currentTopicBase
        val roomCode = currentRoomCode
        val oldSocket = socket
        val oldOut = outputStream
        socket = null
        outputStream = null
        keepAliveJob?.cancel()
        keepAliveJob = null
        readerJob?.cancel()
        readerJob = null

        if (wasActive && oldOut != null) {
            scope.launch(publishDispatcher) {
                runCatching {
                    if (sendRoomEnded && wasHost && topicBase.isNotBlank()) {
                        val endBytes = JamRoomCrypto.encrypt(
                            roomCode,
                            JSONObject().apply {
                                put("type", "ROOM_ENDED")
                                put("roomCode", roomCode)
                                put("reason", "Host ended the Jam")
                            }.toString()
                        )
                        writePacket(MqttCodec.encodePublish("$topicBase/events", endBytes, retain = false), targetOut = oldOut)
                        writePacket(MqttCodec.encodePublish("$topicBase/state", ByteArray(0), retain = true), targetOut = oldOut)
                    }
                    writePacket(MqttCodec.encodeDisconnect(), targetOut = oldOut)
                }
                runCatching { oldOut.close() }
                runCatching { oldSocket?.close() }
            }
        } else {
            runCatching { oldOut?.close() }
            runCatching { oldSocket?.close() }
        }
    }

    private fun startKeepAliveLoop(sessionGen: Int, sessionSocket: Socket, sessionOut: OutputStream) {
        keepAliveJob?.cancel()
        keepAliveJob = scope.launch {
            while (isActive && active.get() && connectionGen.get() == sessionGen && !sessionSocket.isClosed) {
                delay(PING_INTERVAL_MS)
                if (!active.get() || connectionGen.get() != sessionGen || sessionSocket.isClosed) break
                try {
                    writePacket(MqttCodec.encodePingReq(), targetOut = sessionOut)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleWriteFailure(sessionGen, e)
                    break
                }
            }
        }
    }

    private fun handleWriteFailure(expectedGen: Int, error: Exception) {
        logger("Cloud relay write error: ${error.message}")
        if (connectionGen.get() == expectedGen && active.compareAndSet(true, false)) {
            keepAliveJob?.cancel()
            closeSessionSockets(expectedGen)
            onDisconnected("Cloud relay connection lost")
        }
    }

    private fun writePacket(bytes: ByteArray, targetOut: OutputStream? = outputStream) {
        val out = targetOut ?: return
        synchronized(writeLock) {
            out.write(bytes)
            out.flush()
        }
    }

    private fun closeSessionSockets(expectedGen: Int, sslToClose: Socket? = null) {
        if (connectionGen.get() == expectedGen) {
            runCatching { outputStream?.close() }
            runCatching { (sslToClose ?: socket)?.close() }
            outputStream = null
            socket = null
        } else if (sslToClose != null) {
            runCatching { sslToClose.close() }
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 4_000
        private const val KEEP_ALIVE_SEC = 25
        private const val PING_INTERVAL_MS = 18_000L

        val BROKERS = listOf(
            "broker.emqx.io" to 8883,
            "broker.hivemq.com" to 8883
        )
    }
}

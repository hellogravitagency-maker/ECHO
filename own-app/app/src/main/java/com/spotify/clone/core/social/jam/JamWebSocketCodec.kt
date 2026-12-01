package com.spotify.clone.core.social.jam

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Spec-compliant RFC 6455 WebSocket handshake & framing helper shared by
 * both [JamHostServer] (server-side unmasked frames) and [JamRepository]
 * (client-side masked frames).
 */
object JamWebSocketCodec {

    private const val WS_MAGIC_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
    private const val MAX_FRAME_BYTES = 2 * 1024 * 1024 // 2 MB cap
    private val random = SecureRandom()

    const val OPCODE_CONTINUATION = 0x0
    const val OPCODE_TEXT = 0x1
    const val OPCODE_BINARY = 0x2
    const val OPCODE_CLOSE = 0x8
    const val OPCODE_PING = 0x9
    const val OPCODE_PONG = 0xA

    data class Frame(
        val fin: Boolean,
        val opcode: Int,
        val payloadBytes: ByteArray
    ) {
        val payloadText: String
            get() = String(payloadBytes, StandardCharsets.UTF_8)
    }

    fun computeAcceptKey(secWebSocketKey: String): String {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest((secWebSocketKey.trim() + WS_MAGIC_GUID).toByteArray(StandardCharsets.US_ASCII))
        return Base64.getEncoder().encodeToString(digest)
    }

    fun performClientHandshake(
        out: OutputStream,
        input: InputStream,
        host: String,
        port: Int,
        path: String
    ) {
        val keyBytes = ByteArray(16).also { random.nextBytes(it) }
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

        val headerLines = readHttpHeaderLines(input)
        val statusLine = headerLines.firstOrNull().orEmpty()
        if (!statusLine.contains("101")) {
            throw IOException("WebSocket handshake failed: $statusLine")
        }
        val expectedAccept = computeAcceptKey(wsKey)
        val acceptHeader = headerLines
            .firstOrNull { it.startsWith("Sec-WebSocket-Accept:", ignoreCase = true) }
            ?.substringAfter(":")?.trim()
        if (acceptHeader != expectedAccept) {
            throw IOException("Invalid Sec-WebSocket-Accept header")
        }
    }

    fun performServerHandshake(
        out: OutputStream,
        input: InputStream
    ): Boolean {
        val headers = readHttpHeaderLines(input)
        if (headers.isEmpty()) return false
        val wsKey = headers
            .firstOrNull { it.startsWith("Sec-WebSocket-Key:", ignoreCase = true) }
            ?.substringAfter(":")?.trim()
            ?: return false

        val accept = computeAcceptKey(wsKey)
        val resp = buildString {
            append("HTTP/1.1 101 Switching Protocols\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Accept: $accept\r\n\r\n")
        }
        out.write(resp.toByteArray(StandardCharsets.US_ASCII))
        out.flush()
        return true
    }

    fun writeFrame(
        out: OutputStream,
        opcode: Int,
        payload: ByteArray,
        maskPayload: Boolean
    ) {
        val frame = ByteArrayOutputStream(payload.size + 14)
        frame.write(0x80 or (opcode and 0x0F))

        val maskBit = if (maskPayload) 0x80 else 0x00
        val len = payload.size
        when {
            len <= 125 -> frame.write(maskBit or len)
            len <= 65_535 -> {
                frame.write(maskBit or 126)
                frame.write((len ushr 8) and 0xFF)
                frame.write(len and 0xFF)
            }
            else -> {
                frame.write(maskBit or 127)
                val len64 = len.toLong()
                for (shift in 56 downTo 0 step 8) {
                    frame.write(((len64 ushr shift) and 0xFF).toInt())
                }
            }
        }

        if (maskPayload) {
            val mask = ByteArray(4).also { random.nextBytes(it) }
            frame.write(mask)
            for (i in payload.indices) {
                frame.write(payload[i].toInt() xor mask[i % 4].toInt())
            }
        } else {
            frame.write(payload)
        }
        out.write(frame.toByteArray())
        out.flush()
    }

    /**
     * Reads one complete logical WebSocket message (handling fragmented continuation frames).
     * Control frames (PING/PONG/CLOSE) are returned directly even if interleaved.
     */
    fun readMessage(input: InputStream, onControlFrame: ((Frame) -> Unit)? = null): Frame? {
        var assembledOpcode = -1
        val assembled = ByteArrayOutputStream()

        while (true) {
            val frame = readRawFrame(input) ?: return null
            val isControl = (frame.opcode and 0x08) != 0
            if (isControl) {
                if (onControlFrame != null && frame.opcode != OPCODE_CLOSE) {
                    onControlFrame(frame)
                    continue
                }
                return frame
            }

            if (frame.opcode != OPCODE_CONTINUATION) {
                if (frame.fin) return frame
                assembledOpcode = frame.opcode
                assembled.reset()
                assembled.write(frame.payloadBytes)
            } else {
                if (assembledOpcode == -1) {
                    throw IOException("Unexpected WebSocket continuation frame")
                }
                if (assembled.size() + frame.payloadBytes.size > MAX_FRAME_BYTES) {
                    throw IOException("Fragmented WebSocket message exceeds limit")
                }
                assembled.write(frame.payloadBytes)
                if (frame.fin) {
                    return Frame(fin = true, opcode = assembledOpcode, payloadBytes = assembled.toByteArray())
                }
            }
        }
    }

    private fun readRawFrame(input: InputStream): Frame? {
        val b1 = input.read()
        if (b1 == -1) return null
        val b2 = input.read()
        if (b2 == -1) return null

        val fin = (b1 and 0x80) != 0
        val opcode = b1 and 0x0F
        val masked = (b2 and 0x80) != 0
        var length = (b2 and 0x7F).toLong()

        if (length == 126L) {
            val hi = input.read()
            val lo = input.read()
            if (hi == -1 || lo == -1) return null
            length = ((hi shl 8) or lo).toLong()
        } else if (length == 127L) {
            length = 0L
            for (i in 0 until 8) {
                val b = input.read()
                if (b == -1) return null
                length = (length shl 8) or (b.toLong() and 0xFF)
            }
        }

        if (length < 0 || length > MAX_FRAME_BYTES) {
            throw IOException("WebSocket frame length out of bounds: $length")
        }

        val maskKey = if (masked) ByteArray(4).also { readExact(input, it) } else null
        val payload = ByteArray(length.toInt())
        if (payload.isNotEmpty()) {
            readExact(input, payload)
        }
        if (maskKey != null) {
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
            }
        }
        return Frame(fin = fin, opcode = opcode, payloadBytes = payload)
    }

    private fun readExact(input: InputStream, dest: ByteArray) {
        var offset = 0
        while (offset < dest.size) {
            val read = input.read(dest, offset, dest.size - offset)
            if (read == -1) throw EOFException("Unexpected EOF in WebSocket frame")
            offset += read
        }
    }

    private fun readHttpHeaderLines(input: InputStream): List<String> {
        val lines = mutableListOf<String>()
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) break
            if (b == '\n'.code) {
                val line = buf.toString("UTF-8").trimEnd('\r')
                buf.reset()
                if (line.isEmpty()) break
                if (lines.size >= 128) {
                    throw IOException("Too many WebSocket HTTP headers")
                }
                lines.add(line)
            } else if (buf.size() < 8192) {
                buf.write(b)
            }
        }
        return lines
    }
}

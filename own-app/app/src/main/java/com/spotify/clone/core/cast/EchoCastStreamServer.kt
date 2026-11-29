package com.spotify.clone.core.cast

import android.content.Context
import android.net.Uri
import android.util.Log
import com.spotify.clone.core.model.Track
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight local HTTP media server for Google Cast devices.
 * Serves local files, Android content:// URIs, or proxies remote audio streams
 * with HTTP Range (206 Partial Content) support so Cast receivers can seek cleanly.
 */
class EchoCastStreamServer(private val context: Context) {

    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val running = AtomicBoolean(false)
    private val executor: ExecutorService = Executors.newCachedThreadPool()
    private val trackSources = ConcurrentHashMap<String, Track>()

    @Volatile
    var port: Int = 0
        private set

    fun start(): Int {
        if (running.get() && port > 0) return port
        return try {
            val socket = ServerSocket(0)
            serverSocket = socket
            port = socket.localPort
            running.set(true)
            acceptThread = Thread({
                while (running.get() && !socket.isClosed) {
                    try {
                        val client = socket.accept()
                        executor.submit { handleClient(client) }
                    } catch (e: Exception) {
                        if (running.get()) {
                            Log.w(TAG, "Accept error: ${e.message}")
                        }
                    }
                }
            }, "EchoCastStreamServer").apply {
                isDaemon = true
                start()
            }
            Log.i(TAG, "Cast stream server started on port $port")
            port
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start Cast stream server: ${e.message}")
            0
        }
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        port = 0
        trackSources.clear()
    }

    fun registerTrack(track: Track): String {
        val activePort = if (port > 0) port else start()
        trackSources[track.id] = track
        val host = resolveLocalIpAddress() ?: "127.0.0.1"
        return "http://$host:$activePort/stream/${track.id}"
    }

    private fun handleClient(client: Socket) {
        client.use { socket ->
            socket.soTimeout = 15_000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return

            val method = parts[0].uppercase()
            val path = parts[1]
            var rangeHeader: String? = null

            var line = reader.readLine()
            while (!line.isNullOrEmpty()) {
                if (line.startsWith("Range:", ignoreCase = true)) {
                    rangeHeader = line.substringAfter(":").trim()
                }
                line = reader.readLine()
            }

            val out = BufferedOutputStream(socket.getOutputStream())
            if (!path.startsWith("/stream/")) {
                writeStatus(out, 404, "Not Found", "text/plain", 0)
                return
            }

            val trackId = path.removePrefix("/stream/").substringBefore("?")
            val track = trackSources[trackId]
            if (track == null || track.mediaUri.isBlank()) {
                writeStatus(out, 404, "Not Found", "text/plain", 0)
                return
            }

            val contentType = EchoCastOptionsProvider.resolveContentType(track.mediaUri)
            val uri = track.mediaUri
            when {
                uri.startsWith("http://") || uri.startsWith("https://") -> {
                    proxyRemoteStream(uri, contentType, method, rangeHeader, out)
                }
                uri.startsWith("content://") -> {
                    serveContentUri(Uri.parse(uri), contentType, method, out)
                }
                else -> {
                    val file = File(uri.removePrefix("file://"))
                    if (file.exists() && file.isFile) {
                        serveLocalFile(file, contentType, method, rangeHeader, out)
                    } else {
                        writeStatus(out, 404, "Not Found", "text/plain", 0)
                    }
                }
            }
        }
    }

    private fun serveLocalFile(
        file: File,
        contentType: String,
        method: String,
        rangeHeader: String?,
        out: BufferedOutputStream
    ) {
        val totalLength = file.length()
        val (start, end, isPartial) = parseRange(rangeHeader, totalLength)
        val contentLength = (end - start + 1).coerceAtLeast(0)

        val header = buildString {
            if (isPartial) {
                append("HTTP/1.1 206 Partial Content\r\n")
                append("Content-Range: bytes $start-$end/$totalLength\r\n")
            } else {
                append("HTTP/1.1 200 OK\r\n")
            }
            append("Content-Type: $contentType\r\n")
            append("Content-Length: $contentLength\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(Charsets.UTF_8))

        if (method != "HEAD" && contentLength > 0) {
            FileInputStream(file).use { fis ->
                var remainingToSkip = start
                while (remainingToSkip > 0) {
                    val skipped = fis.skip(remainingToSkip)
                    if (skipped <= 0) break
                    remainingToSkip -= skipped
                }
                val buffer = ByteArray(16 * 1024)
                var remaining = contentLength
                while (remaining > 0) {
                    val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = fis.read(buffer, 0, toRead)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                    remaining -= read
                }
            }
        }
        out.flush()
    }

    private fun serveContentUri(
        uri: Uri,
        contentType: String,
        method: String,
        out: BufferedOutputStream
    ) {
        val input = context.contentResolver.openInputStream(uri)
        if (input == null) {
            writeStatus(out, 404, "Not Found", "text/plain", 0)
            return
        }
        input.use { stream ->
            val header = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: $contentType\r\n")
                append("Access-Control-Allow-Origin: *\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(header.toByteArray(Charsets.UTF_8))
            if (method != "HEAD") {
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = stream.read(buffer)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                }
            }
            out.flush()
        }
    }

    private fun proxyRemoteStream(
        remoteUrl: String,
        contentType: String,
        method: String,
        rangeHeader: String?,
        out: BufferedOutputStream
    ) {
        val conn = (URL(remoteUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = if (method == "HEAD") "HEAD" else "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            if (!rangeHeader.isNullOrBlank()) {
                setRequestProperty("Range", rangeHeader)
            }
        }
        try {
            val code = conn.responseCode
            val resolvedType = conn.contentType ?: contentType
            val len = conn.contentLengthLong
            val header = buildString {
                append("HTTP/1.1 $code ${conn.responseMessage ?: "OK"}\r\n")
                append("Content-Type: $resolvedType\r\n")
                if (len >= 0) append("Content-Length: $len\r\n")
                conn.getHeaderField("Content-Range")?.let { append("Content-Range: $it\r\n") }
                append("Accept-Ranges: bytes\r\n")
                append("Access-Control-Allow-Origin: *\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(header.toByteArray(Charsets.UTF_8))
            if (method != "HEAD") {
                BufferedInputStream(conn.inputStream).use { bis ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = bis.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                    }
                }
            }
            out.flush()
        } finally {
            conn.disconnect()
        }
    }

    private fun parseRange(rangeHeader: String?, totalLength: Long): Triple<Long, Long, Boolean> {
        if (rangeHeader.isNullOrBlank() || !rangeHeader.startsWith("bytes=")) {
            return Triple(0L, (totalLength - 1).coerceAtLeast(0L), false)
        }
        val spec = rangeHeader.removePrefix("bytes=").substringBefore(",")
        val parts = spec.split("-")
        val start = parts.getOrNull(0)?.toLongOrNull() ?: 0L
        val end = parts.getOrNull(1)?.toLongOrNull()?.coerceAtMost(totalLength - 1) ?: (totalLength - 1)
        return Triple(start.coerceAtLeast(0L), end.coerceAtLeast(start), true)
    }

    private fun writeStatus(
        out: BufferedOutputStream,
        code: Int,
        reason: String,
        contentType: String,
        contentLength: Long
    ) {
        val header = "HTTP/1.1 $code $reason\r\nContent-Type: $contentType\r\nContent-Length: $contentLength\r\nConnection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun resolveLocalIpAddress(): String? {
        return try {
            NetworkInterface.getNetworkInterfaces()?.toList()?.flatMap { it.inetAddresses.toList() }
                ?.firstOrNull { addr ->
                    !addr.isLoopbackAddress && addr is Inet4Address && addr.isSiteLocalAddress
                }?.hostAddress
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val TAG = "EchoCastStreamServer"
    }
}

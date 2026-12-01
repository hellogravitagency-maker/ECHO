package com.spotify.clone.core.lyrics

import com.spotify.clone.core.model.LyricLine
import com.spotify.clone.core.model.LyricsSyncType
import com.spotify.clone.core.model.WordTiming
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * On-disk lyrics cache: `<dir>/<sha1(key)>.lyr` (gzip, compact binary) for hits and
 * `<sha1(key)>.neg` (expiry timestamp) for confirmed misses. Pure `java.io`, no Android types.
 *
 * Misses are only recorded by callers after every provider answered "not found"; transient failures
 * must never be written here.
 */
class LyricsDiskCache(
    private val dir: File,
    private val maxEntries: Int = 500,
    private val negativeTtlMs: Long = DEFAULT_NEGATIVE_TTL_MS,
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    private val lock = Any()

    fun read(key: String): LyricsDoc? = synchronized(lock) {
        val f = file(key, ".lyr")
        if (!f.isFile) return@synchronized null
        try {
            DataInputStream(BufferedInputStream(GZIPInputStream(FileInputStream(f)))).use { readDoc(it) }
                ?.also { f.setLastModified(nowMs()) }
        } catch (e: Exception) {
            f.delete()
            null
        }
    }

    fun write(key: String, doc: LyricsDoc) {
        if (doc.isEmpty) return
        synchronized(lock) {
            var tmp: File? = null
            try {
                dir.mkdirs()
                val target = file(key, ".lyr")
                tmp = File.createTempFile(target.name, ".tmp", dir)
                DataOutputStream(BufferedOutputStream(GZIPOutputStream(FileOutputStream(tmp)))).use { writeDoc(it, doc) }
                if (!tmp.renameTo(target)) {
                    target.delete()
                    if (!tmp.renameTo(target)) tmp.delete()
                }
                file(key, ".neg").delete()
                trim()
            } catch (e: Exception) {
                tmp?.delete()
                // Cache is best effort; a failed write only costs one refetch.
            }
        }
    }

    fun isNegative(key: String): Boolean = synchronized(lock) {
        val f = file(key, ".neg")
        if (!f.isFile) return@synchronized false
        try {
            val expiry = DataInputStream(FileInputStream(f)).use { it.readLong() }
            if (nowMs() < expiry) true else { f.delete(); false }
        } catch (e: Exception) {
            f.delete()
            false
        }
    }

    fun writeNegative(key: String) {
        synchronized(lock) {
            try {
                dir.mkdirs()
                DataOutputStream(FileOutputStream(file(key, ".neg"))).use { it.writeLong(nowMs() + negativeTtlMs) }
            } catch (e: Exception) {
                // best effort
            }
        }
    }

    fun remove(key: String) {
        synchronized(lock) {
            file(key, ".lyr").delete()
            file(key, ".neg").delete()
        }
    }

    fun clear() {
        synchronized(lock) {
            dir.listFiles()?.forEach { it.delete() }
        }
    }

    private fun file(key: String, ext: String) = File(dir, sha1(key) + ext)

    private fun trim() {
        val files = dir.listFiles { f -> f.isFile && (f.name.endsWith(".lyr") || f.name.endsWith(".neg")) } ?: return
        if (files.size <= maxEntries) return
        files.sortedBy { it.lastModified() }.take(files.size - maxEntries).forEach { it.delete() }
    }

    private fun writeDoc(out: DataOutputStream, doc: LyricsDoc) {
        out.writeInt(MAGIC)
        out.writeByte(VERSION)
        out.writeUTF(doc.trackKey)
        out.writeUTF(doc.provider)
        out.writeUTF(doc.syncType.name)
        out.writeUTF(doc.confidence.name)
        out.writeInt(doc.size)
        for (i in 0 until doc.size) {
            out.writeLong(doc.startMs[i])
            out.writeLong(if (doc.isSynced) (doc.endMs[i] - doc.startMs[i]).coerceAtLeast(0L) else 0L)
            out.writeUTF(doc.text[i])
            val roman = doc.roman[i]
            out.writeBoolean(roman != null)
            if (roman != null) out.writeUTF(roman)
            val words = if (doc.wordTimingsEstimated[i]) emptyList() else doc.words[i]
            out.writeInt(words.size)
            for (w in words) {
                out.writeLong(w.startMs)
                out.writeLong(w.endMs)
                out.writeInt(w.numChars)
            }
        }
    }

    private fun readDoc(input: DataInputStream): LyricsDoc? {
        if (input.readInt() != MAGIC || input.readUnsignedByte() != VERSION) return null
        val key = input.readUTF()
        val provider = input.readUTF()
        val syncType = LyricsSyncType.valueOf(input.readUTF())
        val confidence = LyricsConfidence.valueOf(input.readUTF())
        val n = input.readInt()
        if (n !in 1..MAX_LINES) return null
        val lines = ArrayList<LyricLine>(n)
        repeat(n) {
            val start = input.readLong()
            val duration = input.readLong()
            val text = input.readUTF()
            val roman = if (input.readBoolean()) input.readUTF() else null
            val wc = input.readInt()
            if (wc !in 0..MAX_WORDS_PER_LINE) return null
            val words = ArrayList<WordTiming>(wc)
            repeat(wc) { words += WordTiming(input.readLong(), input.readLong(), input.readInt()) }
            lines += LyricLine(start, text, roman, duration, words)
        }
        return LyricsDoc.build(key, provider, syncType, confidence, lines)
    }

    companion object {
        const val DEFAULT_NEGATIVE_TTL_MS = 24L * 60L * 60L * 1000L
        private const val MAGIC = 0x4C595243 // "LYRC"
        private const val VERSION = 1
        private const val MAX_LINES = 5_000
        private const val MAX_WORDS_PER_LINE = 500

        internal fun sha1(key: String): String =
            MessageDigest.getInstance("SHA-1").digest(key.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }
}

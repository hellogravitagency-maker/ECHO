package com.spotify.clone.core.recommendation.model

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.CRC32

class StoredSession(val keys: List<String>, val rewards: FloatArray, val startedAtMs: Long)

class StoredAls(val rank: Int, val keys: List<String>, val factors: FloatArray, val lambda: Float, val alpha: Float)

/** Plain-data image of the whole model. Decoupled from the live structures so the format can evolve. */
class PersistedModel(
    val savedAtMs: Long,
    val events: Int,
    val artists: Map<String, Affinity>,
    val genres: Map<String, Affinity>,
    val genreDaypart: Map<String, Affinity>,
    val tracks: Map<String, Affinity>,
    val arms: Map<String, BetaArm>,
    val centroids: List<Centroid>,
    val rankerWeights: FloatArray,
    val rankerBias: Float,
    val rankerSteps: Int,
    val itemGraph: List<GraphRowDump>,
    val artistGraph: List<GraphRowDump>,
    val sessions: List<StoredSession>,
    val mixCentroids: List<FloatArray>,
    val syncedLiked: Set<String>,
    val graphDecayAtMs: Long,
    val als: StoredAls?
)

/**
 * Versioned binary persistence of [PersistedModel] in `<filesDir>/reco/taste_model.bin`.
 *
 * Layout: `magic(4) | schemaVersion(4) | payloadLength(4) | payload | crc32(payload)(8)`. The payload uses a
 * shared string table so graph keys are stored once. Writes go to a temp file in the same directory and are
 * moved over the target atomically, so a crash never leaves a half-written model. A file that is corrupt or
 * written by a newer schema is ignored (and left untouched on disk), never crashes the app.
 */
class ModelStore(private val dir: File, private val fileName: String = "taste_model.bin") {

    private val lock = Any()
    val file: File get() = File(dir, fileName)

    fun save(model: PersistedModel): Boolean = synchronized(lock) {
        runCatching {
            writeBytes(encode(model))
            true
        }.getOrDefault(false)
    }

    fun load(): PersistedModel? = synchronized(lock) {
        val f = file
        if (!f.isFile) return null
        runCatching { decode(f.readBytes()) }.getOrNull()
    }

    fun delete() = synchronized(lock) {
        runCatching { file.delete() }
        runCatching { File(dir, "$fileName.tmp").delete() }
    }

    fun writeBytes(bytes: ByteArray) {
        dir.mkdirs()
        val tmp = File(dir, "$fileName.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        const val SCHEMA_VERSION = 1
        private const val MAGIC = 0x4543484D // "ECHM"

        fun encode(m: PersistedModel): ByteArray {
            val table = LinkedHashMap<String, Int>()
            fun id(s: String): Int = table.getOrPut(s) { table.size }
            // pre-register every key so the table is complete before writing the body
            m.artists.keys.forEach(::id); m.genres.keys.forEach(::id); m.genreDaypart.keys.forEach(::id)
            m.tracks.keys.forEach(::id); m.arms.keys.forEach(::id); m.syncedLiked.forEach(::id)
            for (g in m.itemGraph + m.artistGraph) { id(g.key); g.neighborKeys.forEach(::id) }
            m.sessions.forEach { s -> s.keys.forEach(::id) }
            m.als?.keys?.forEach(::id)

            val body = ByteArrayOutputStream(1 shl 16)
            DataOutputStream(body).use { o ->
                o.writeInt(table.size)
                for (k in table.keys) o.writeUTF(k.take(1_500))
                o.writeLong(m.savedAtMs)
                o.writeInt(m.events)
                o.writeLong(m.graphDecayAtMs)
                fun affinities(map: Map<String, Affinity>) {
                    o.writeInt(map.size)
                    for ((k, a) in map) { o.writeInt(id(k)); o.writeFloat(a.play); o.writeFloat(a.like); o.writeLong(a.atMs) }
                }
                affinities(m.artists); affinities(m.genres); affinities(m.genreDaypart); affinities(m.tracks)
                o.writeInt(m.arms.size)
                for ((k, a) in m.arms) { o.writeInt(id(k)); o.writeFloat(a.successes); o.writeFloat(a.failures); o.writeLong(a.atMs) }
                o.writeInt(m.centroids.size)
                for (c in m.centroids) { vec(o, c.vec); o.writeFloat(c.mass); o.writeLong(c.atMs) }
                vec(o, m.rankerWeights); o.writeFloat(m.rankerBias); o.writeInt(m.rankerSteps)
                for (graph in listOf(m.itemGraph, m.artistGraph)) {
                    o.writeInt(graph.size)
                    for (g in graph) {
                        o.writeInt(id(g.key)); o.writeFloat(g.degree); o.writeInt(g.neighborKeys.size)
                        for (i in g.neighborKeys.indices) { o.writeInt(id(g.neighborKeys[i])); o.writeFloat(g.neighborWeights[i]) }
                    }
                }
                o.writeInt(m.sessions.size)
                for (s in m.sessions) {
                    o.writeLong(s.startedAtMs); o.writeInt(s.keys.size)
                    for (i in s.keys.indices) { o.writeInt(id(s.keys[i])); o.writeFloat(s.rewards[i]) }
                }
                o.writeInt(m.mixCentroids.size)
                for (v in m.mixCentroids) vec(o, v)
                o.writeInt(m.syncedLiked.size)
                for (k in m.syncedLiked) o.writeInt(id(k))
                val als = m.als
                o.writeBoolean(als != null)
                if (als != null) {
                    o.writeInt(als.rank); o.writeFloat(als.lambda); o.writeFloat(als.alpha)
                    o.writeInt(als.keys.size)
                    for (k in als.keys) o.writeInt(id(k))
                    vec(o, als.factors)
                }
            }
            val payload = body.toByteArray()
            val crc = CRC32().apply { update(payload) }.value
            val out = ByteArrayOutputStream(payload.size + 20)
            DataOutputStream(out).use { o ->
                o.writeInt(MAGIC); o.writeInt(SCHEMA_VERSION); o.writeInt(payload.size)
                o.write(payload); o.writeLong(crc)
            }
            return out.toByteArray()
        }

        /** Returns null for corrupt data or a schema newer than this build understands. */
        fun decode(bytes: ByteArray): PersistedModel? {
            if (bytes.size < 20) return null
            val head = DataInputStream(ByteArrayInputStream(bytes))
            if (head.readInt() != MAGIC) return null
            val version = head.readInt()
            if (version > SCHEMA_VERSION || version < 1) return null
            val len = head.readInt()
            if (len < 0 || bytes.size < 12 + len + 8) return null
            val payload = bytes.copyOfRange(12, 12 + len)
            val crcStored = DataInputStream(ByteArrayInputStream(bytes, 12 + len, 8)).readLong()
            if (CRC32().apply { update(payload) }.value != crcStored) return null
            return runCatching { decodeV1(DataInputStream(ByteArrayInputStream(payload))) }.getOrNull()
        }

        private fun decodeV1(i: DataInputStream): PersistedModel {
            val n = i.readInt()
            val table = Array(n) { i.readUTF() }
            fun key(): String = table[i.readInt()]
            val savedAt = i.readLong()
            val events = i.readInt()
            val decayAt = i.readLong()
            fun affinities(): Map<String, Affinity> {
                val c = i.readInt()
                val m = HashMap<String, Affinity>(c * 2)
                repeat(c) { val k = key(); m[k] = Affinity(i.readFloat(), i.readFloat(), i.readLong()) }
                return m
            }
            val artists = affinities(); val genres = affinities(); val ctx = affinities(); val tracks = affinities()
            val arms = HashMap<String, BetaArm>()
            repeat(i.readInt()) { val k = key(); arms[k] = BetaArm(i.readFloat(), i.readFloat(), i.readLong()) }
            val cents = ArrayList<Centroid>()
            repeat(i.readInt()) { cents.add(Centroid(readVec(i), i.readFloat(), i.readLong())) }
            val rw = readVec(i); val rb = i.readFloat(); val rs = i.readInt()
            fun graph(): List<GraphRowDump> {
                val rows = ArrayList<GraphRowDump>()
                repeat(i.readInt()) {
                    val k = key(); val deg = i.readFloat(); val c = i.readInt()
                    val nk = ArrayList<String>(c); val nw = FloatArray(c)
                    for (j in 0 until c) { nk.add(key()); nw[j] = i.readFloat() }
                    rows.add(GraphRowDump(k, deg, nk, nw))
                }
                return rows
            }
            val itemGraph = graph(); val artistGraph = graph()
            val sessions = ArrayList<StoredSession>()
            repeat(i.readInt()) {
                val at = i.readLong(); val c = i.readInt()
                val ks = ArrayList<String>(c); val rw2 = FloatArray(c)
                for (j in 0 until c) { ks.add(key()); rw2[j] = i.readFloat() }
                sessions.add(StoredSession(ks, rw2, at))
            }
            val mix = ArrayList<FloatArray>()
            repeat(i.readInt()) { mix.add(readVec(i)) }
            val synced = HashSet<String>()
            repeat(i.readInt()) { synced.add(key()) }
            val als = if (i.readBoolean()) {
                val rank = i.readInt(); val lam = i.readFloat(); val alpha = i.readFloat()
                val ks = ArrayList<String>()
                repeat(i.readInt()) { ks.add(key()) }
                StoredAls(rank, ks, readVec(i), lam, alpha)
            } else null
            return PersistedModel(savedAt, events, artists, genres, ctx, tracks, arms, cents, rw, rb, rs, itemGraph, artistGraph, sessions, mix, synced, decayAt, als)
        }

        private fun vec(o: DataOutputStream, v: FloatArray) {
            o.writeInt(v.size)
            for (f in v) o.writeFloat(f)
        }

        private fun readVec(i: DataInputStream): FloatArray = FloatArray(i.readInt()) { i.readFloat() }
    }
}

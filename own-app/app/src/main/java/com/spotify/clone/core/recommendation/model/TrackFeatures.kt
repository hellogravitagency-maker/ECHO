package com.spotify.clone.core.recommendation.model

import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Track
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.sqrt

/** Small dense-vector helpers shared by the model classes. All functions are allocation free unless noted. */
object VecMath {
    fun dot(a: FloatArray, b: FloatArray): Float {
        val n = if (a.size < b.size) a.size else b.size
        var s = 0f
        for (i in 0 until n) s += a[i] * b[i]
        return s
    }

    fun norm(a: FloatArray): Float {
        var s = 0f
        for (v in a) s += v * v
        return sqrt(s)
    }

    /** Returns a new unit vector. Non-finite entries are zeroed, a null vector stays null. */
    fun normalized(a: FloatArray): FloatArray {
        val out = FloatArray(a.size)
        var s = 0f
        for (i in a.indices) {
            val v = if (a[i].isFinite()) a[i] else 0f
            out[i] = v
            s += v * v
        }
        if (s <= 1e-12f || !s.isFinite()) return out
        val inv = 1f / sqrt(s)
        for (i in out.indices) out[i] *= inv
        return out
    }

    /** Cosine that never returns NaN: non-finite entries are skipped, null vectors give 0. */
    fun cosineSafe(a: FloatArray, b: FloatArray): Float {
        var dot = 0f
        var na = 0f
        var nb = 0f
        val n = minOf(a.size, b.size)
        for (i in 0 until n) {
            val ai = a[i]
            val bi = b[i]
            if (!ai.isFinite() || !bi.isFinite()) continue
            dot += ai * bi
            na += ai * ai
            nb += bi * bi
        }
        if (na <= 1e-6f || nb <= 1e-6f || !dot.isFinite() || !na.isFinite() || !nb.isFinite()) return 0f
        return (dot / (sqrt(na) * sqrt(nb))).coerceIn(-1f, 1f)
    }
}

/**
 * Everything the model derives from one track, computed once and memoised: normalised keys, inferred
 * genre, hashed content vector, and the 12-D genre prior used for cold start and by the legacy API.
 */
class TrackInfo internal constructor(
    val id: String,
    val key: String,
    val artistKey: String,
    val albumKey: String,
    val genre: MusicGenre,
    val language: String,
    val releaseYear: Int,
    val isExplicit: Boolean,
    val playCountHint: Long,
    /** L2-normalised content vector: hashed sparse bag of metadata + scaled genre prior, [TrackFeatures.DIM] dims. */
    val vec: FloatArray,
    /** L2-normalised legacy 12-D genre/semantic prior. A prior for cold start, not an audio analysis. */
    val prior12: FloatArray,
    internal val signature: Int
)

/**
 * Honest content features from metadata only: artist, album, genre, language, decade, explicit flag,
 * duration bucket and a few title words, feature-hashed (signed hashing trick, Weinberger et al. 2009)
 * into a [HASH_DIM]-D vector. No audio is analysed.
 */
object TrackFeatures {
    const val PRIOR_DIM = 12
    const val HASH_DIM = 64
    const val DIM = HASH_DIM + PRIOR_DIM

    private const val CACHE_LIMIT = 6_000
    private const val HASHED_SCALE = 0.88f
    private const val PRIOR_SCALE = 0.47f

    private val cache = ConcurrentHashMap<String, TrackInfo>()

    private val STOP_WORDS = hashSetOf(
        "the", "and", "feat", "from", "with", "for", "you", "your", "song", "songs", "mix", "version", "edit",
        "original", "remastered", "remaster", "single", "album", "theme"
    )

    /** Memoised, thread-safe. Re-computed when title, artist, album, genre, year, duration or flags change. */
    fun info(track: Track): TrackInfo {
        val sig = signatureOf(track)
        val hit = cache[track.id]
        if (hit != null && hit.signature == sig) return hit
        val built = build(track, sig)
        if (cache.size > CACHE_LIMIT) cache.clear()
        cache[track.id] = built
        return built
    }

    fun clearCache() = cache.clear()

    private fun signatureOf(t: Track): Int {
        var h = t.title.hashCode()
        h = h * 31 + t.artistName.hashCode()
        h = h * 31 + t.albumName.hashCode()
        h = h * 31 + t.genre.hashCode()
        h = h * 31 + t.releaseYear.hashCode()
        h = h * 31 + (t.durationMs / 1000L).toInt()
        h = h * 31 + (if (t.isExplicit) 1 else 0)
        return h
    }

    private fun build(track: Track, sig: Int): TrackInfo {
        val genre = MusicGenre.inferGenre(track)
        val artistKey = TrackKey.artist(track.artistName).ifBlank { track.id }
        val albumKey = TrackKey.title(track.albumName)
        val year = parseYear(track.releaseYear)
        val language = languageOf(track, genre)
        val prior = prior12(track, genre)

        val hashed = FloatArray(HASH_DIM)
        addToken(hashed, "a:$artistKey", 1.0f)
        if (albumKey.isNotEmpty() && albumKey != "single") addToken(hashed, "al:$albumKey", 0.5f)
        addToken(hashed, "g:${genre.id}", 0.9f)
        addToken(hashed, "l:$language", 0.7f)
        if (year > 0) addToken(hashed, "dec:${year / 10}", 0.4f)
        if (track.isExplicit) addToken(hashed, "x", 0.2f)
        addToken(hashed, "dur:${durationBucket(track.durationMs)}", 0.25f)
        var words = 0
        for (w in TrackKey.title(track.title).split(' ')) {
            if (w.length < 3 || w in STOP_WORDS) continue
            addToken(hashed, "t:$w", 0.15f)
            if (++words >= 6) break
        }
        val h = VecMath.normalized(hashed)
        val vec = FloatArray(DIM)
        for (i in 0 until HASH_DIM) vec[i] = h[i] * HASHED_SCALE
        for (i in 0 until PRIOR_DIM) vec[HASH_DIM + i] = prior[i] * PRIOR_SCALE
        return TrackInfo(
            id = track.id,
            key = TrackKey.song(track.title, track.artistName),
            artistKey = artistKey,
            albumKey = albumKey,
            genre = genre,
            language = language,
            releaseYear = year,
            isExplicit = track.isExplicit,
            playCountHint = track.playCountHint,
            vec = VecMath.normalized(vec),
            prior12 = prior,
            signature = sig
        )
    }

    private fun addToken(into: FloatArray, token: String, weight: Float) {
        var h = -0x7ee3623b // FNV-1a 32-bit offset basis
        for (ch in token) {
            h = (h xor ch.code) * 16777619
        }
        h = h xor (h ushr 15)
        h *= -0x7a143595
        h = h xor (h ushr 13)
        val idx = (h ushr 1).mod(HASH_DIM)
        into[idx] += if (h and 1 == 0) weight else -weight
    }

    private fun durationBucket(ms: Long): Int = when {
        ms <= 0L -> 0
        ms < 150_000L -> 1
        ms < 195_000L -> 2
        ms < 255_000L -> 3
        ms < 330_000L -> 4
        else -> 5
    }

    private fun parseYear(raw: String): Int {
        if (raw.length < 4) return 0
        val y = raw.substring(0, 4).toIntOrNull() ?: return 0
        return if (y in 1900..2100) y else 0
    }

    /** Language hint: script of the title/artist when non-Latin, otherwise derived from the inferred genre. */
    private fun languageOf(track: Track, genre: MusicGenre): String {
        val text = track.title + track.artistName
        for (ch in text) {
            val c = ch.code
            when {
                c in 0x0C00..0x0C7F -> return "te"
                c in 0x0B80..0x0BFF -> return "ta"
                c in 0x0C80..0x0CFF -> return "kn"
                c in 0x0D00..0x0D7F -> return "ml"
                c in 0x0900..0x097F -> return "hi"
                c in 0x0980..0x09FF -> return "bn"
                c in 0x0A00..0x0A7F -> return "pa"
                c in 0x0A80..0x0AFF -> return "gu"
                c in 0xAC00..0xD7AF -> return "ko"
                c in 0x3040..0x30FF -> return "ja"
                c in 0x4E00..0x9FFF -> return "zh"
                c in 0x0600..0x06FF -> return "ar"
                c in 0x0400..0x04FF -> return "ru"
            }
        }
        return when (genre) {
            MusicGenre.TOL_TELUGU, MusicGenre.MASS_BEATS -> "te"
            MusicGenre.BOLLYWOOD -> "hi"
            MusicGenre.GLOBAL_POP, MusicGenre.HIP_HOP, MusicGenre.ROCK, MusicGenre.ELECTRONIC,
            MusicGenre.INDIE, MusicGenre.LO_FI -> "en"
            else -> "und"
        }
    }

    /**
     * Legacy 12-D genre/semantic prior (dims: energy, valence, acousticness, danceability, tempo intensity,
     * Telugu, Hindi, global pop, hip-hop/electronic, vocal melodic, cinematic, freshness). It is a lookup
     * keyed on the inferred genre plus title keywords. It is NOT an audio analysis and is only used as a
     * cold-start prior and by `TasteBlendEngine`/onboarding code that expects 12 dims.
     */
    private fun prior12(track: Track, genre: MusicGenre): FloatArray {
        val vec = FloatArray(PRIOR_DIM)
        val text = "${track.title} ${track.artistName} ${track.albumName} ${track.genre}".lowercase(Locale.ROOT)
        when (genre) {
            MusicGenre.TOL_TELUGU -> { vec[0] += 0.70f; vec[1] += 0.65f; vec[3] += 0.65f; vec[5] += 1.0f; vec[9] += 0.55f; vec[10] += 0.70f }
            MusicGenre.MELODIES -> { vec[0] += 0.32f; vec[1] += 0.62f; vec[2] += 0.78f; vec[5] += 0.45f; vec[6] += 0.35f; vec[9] += 0.98f }
            MusicGenre.MASS_BEATS -> { vec[0] += 0.98f; vec[1] += 0.80f; vec[3] += 0.96f; vec[4] += 0.92f; vec[5] += 0.85f; vec[10] += 0.50f }
            MusicGenre.GLOBAL_POP -> { vec[0] += 0.72f; vec[1] += 0.75f; vec[3] += 0.76f; vec[4] += 0.68f; vec[7] += 1.0f; vec[9] += 0.60f }
            MusicGenre.HIP_HOP -> { vec[0] += 0.82f; vec[3] += 0.84f; vec[4] += 0.78f; vec[7] += 0.35f; vec[8] += 0.98f }
            MusicGenre.ELECTRONIC -> { vec[0] += 0.92f; vec[1] += 0.65f; vec[3] += 0.94f; vec[4] += 0.95f; vec[8] += 1.0f }
            MusicGenre.ROCK -> { vec[0] += 0.88f; vec[4] += 0.80f; vec[7] += 0.55f; vec[10] += 0.60f }
            MusicGenre.BOLLYWOOD -> { vec[0] += 0.58f; vec[1] += 0.68f; vec[2] += 0.45f; vec[6] += 1.0f; vec[9] += 0.82f; vec[10] += 0.55f }
            MusicGenre.LO_FI -> { vec[0] += 0.18f; vec[1] += 0.45f; vec[2] += 0.92f; vec[4] += 0.22f; vec[9] += 0.50f }
            MusicGenre.INDIE -> { vec[0] += 0.42f; vec[1] += 0.58f; vec[2] += 0.86f; vec[9] += 0.78f }
            MusicGenre.DEVOTIONAL -> { vec[0] += 0.25f; vec[1] += 0.70f; vec[2] += 0.88f; vec[9] += 0.80f; vec[10] += 0.65f }
            MusicGenre.ALL -> { vec[0] += 0.55f; vec[1] += 0.55f; vec[7] += 0.55f }
        }
        if (containsAny(text, "remix", "dj", "club", "party", "dance", "anthem", "fear", "mass", "kissik", "naatu")) {
            vec[0] += 0.35f; vec[3] += 0.35f; vec[4] += 0.30f
        }
        if (containsAny(text, "acoustic", "unplugged", "chill", "lofi", "lo-fi", "midnight", "rain", "soft")) {
            vec[2] += 0.40f; vec[0] = (vec[0] - 0.15f).coerceAtLeast(0.05f)
        }
        if (containsAny(text, "theme", "kalki", "devara", "rrr", "pushpa", "baahubali", "symphony", "epic", "ost")) {
            vec[10] += 0.45f
        }
        if (containsAny(text, "2025", "2026", "new", "latest") || track.id.startsWith("apple_new_")) vec[11] += 0.85f else vec[11] += 0.30f
        if (track.isExplicit) { vec[8] += 0.28f; vec[0] += 0.15f }
        when {
            track.durationMs in 1L..195_000L -> vec[4] += 0.22f
            track.durationMs >= 255_000L -> { vec[9] += 0.22f; vec[10] += 0.20f }
        }
        return VecMath.normalized(vec)
    }

    private fun containsAny(haystack: String, vararg terms: String): Boolean {
        for (t in terms) if (haystack.contains(t)) return true
        return false
    }
}

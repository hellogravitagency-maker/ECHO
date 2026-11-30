package com.spotify.clone.core.data

import java.text.Normalizer
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin text helpers shared by the stream resolver, the catalog parsers and the search
 * ranking engine. No Android dependencies, so everything here is unit-testable on the JVM.
 *
 * Normalisation rules:
 *  - HTML entities and tags are decoded/stripped (catalog APIs return `&amp;`, `&quot;`, ...).
 *  - Latin accents are folded (`Beyoncé` -> `beyonce`); marks on Indic/other scripts are kept
 *    because they are part of the letter (a Devanagari matra is not an accent).
 *  - Case folding uses [Locale.ROOT] (never the device locale).
 *  - Punctuation collapses to single spaces.
 */
object MatchText {

    private val TAG_REGEX = Regex("<[^>]*>")
    private val ENTITY_REGEX = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")
    private val SPACE_REGEX = Regex("\\s+")
    private val BRACKET_REGEX = Regex("[\\[(\\{][^\\]\\)\\}]*[\\]\\)\\}]")
    private val TITLE_TAIL_SPLIT_REGEX = Regex("\\s[-\u2013\u2014]\\s")
    private val FEAT_TAIL_REGEX = Regex("\\s(?:feat\\.?|ft\\.?|featuring)\\s.*$", RegexOption.IGNORE_CASE)

    private val NAMED_ENTITIES = mapOf(
        "amp" to "&", "quot" to "\"", "apos" to "'", "lt" to "<", "gt" to ">",
        "nbsp" to " ", "ndash" to "\u2013", "mdash" to "\u2014", "hellip" to "\u2026",
        "lsquo" to "\u2018", "rsquo" to "\u2019", "ldquo" to "\u201C", "rdquo" to "\u201D"
    )

    /** Decodes common HTML entities and strips tags. Safe on plain text. */
    fun decodeHtml(raw: String): String {
        if (raw.isEmpty()) return raw
        var text = raw
        if (text.indexOf('<') >= 0) text = TAG_REGEX.replace(text, "")
        if (text.indexOf('&') >= 0) {
            text = ENTITY_REGEX.replace(text) { m ->
                val body = m.groupValues[1]
                when {
                    body.startsWith("#x") || body.startsWith("#X") ->
                        body.substring(2).toIntOrNull(16)?.let(::codePointToString) ?: m.value
                    body.startsWith("#") ->
                        body.substring(1).toIntOrNull()?.let(::codePointToString) ?: m.value
                    else -> NAMED_ENTITIES[body.lowercase(Locale.ROOT)] ?: m.value
                }
            }
        }
        return text.trim()
    }

    private fun codePointToString(cp: Int): String? =
        if (cp in 1..0x10FFFF && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else null

    /**
     * Case/accent-insensitive canonical form: letters and digits (any script) separated by single
     * spaces. Combining marks on non-Latin scripts are preserved.
     */
    fun fold(raw: String): String {
        if (raw.isBlank()) return ""
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        val out = StringBuilder(decomposed.length)
        var lastBaseLatin = false
        for (ch in decomposed) {
            val type = Character.getType(ch)
            val isMark = type == Character.NON_SPACING_MARK.toInt() ||
                type == Character.COMBINING_SPACING_MARK.toInt() ||
                type == Character.ENCLOSING_MARK.toInt()
            when {
                isMark -> {
                    // Drop accents on Latin letters, keep marks that belong to other scripts.
                    if (!lastBaseLatin) out.append(ch)
                }
                Character.isLetterOrDigit(ch) -> {
                    out.append(Character.toLowerCase(ch))
                    lastBaseLatin = Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.LATIN
                }
                else -> {
                    if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
                    lastBaseLatin = false
                }
            }
        }
        return out.toString().lowercase(Locale.ROOT).trim()
    }

    fun tokens(raw: String): List<String> {
        val folded = fold(raw)
        if (folded.isEmpty()) return emptyList()
        return folded.split(' ').filter { it.isNotEmpty() }
    }

    /**
     * Strips catalogue noise from a song title: bracketed groups (`(From "X")`, `[Remastered]`),
     * dash tails (` - Remastered 2011`) and trailing `feat.` clauses. Falls back to the decoded
     * title when stripping would leave nothing.
     */
    fun coreTitle(raw: String): String {
        val decoded = decodeHtml(raw)
        var s = BRACKET_REGEX.replace(decoded, " ")
        s = TITLE_TAIL_SPLIT_REGEX.split(s).firstOrNull().orEmpty()
        s = FEAT_TAIL_REGEX.replace(s, "")
        s = SPACE_REGEX.replace(s, " ").trim()
        return s.ifBlank { decoded.trim() }
    }

    fun coreAlbum(raw: String): String {
        val decoded = decodeHtml(raw)
        var s = BRACKET_REGEX.replace(decoded, " ")
        s = TITLE_TAIL_SPLIT_REGEX.split(s).firstOrNull().orEmpty()
        s = s.split(':').firstOrNull().orEmpty()
        s = SPACE_REGEX.replace(s, " ").trim()
        return s.ifBlank { decoded.trim() }
    }

    // --- Transliteration tolerance -------------------------------------------------------------

    private val ASPIRATE_REGEX = Regex("(?<=[kgtdbpj])h")
    private val REPEAT_REGEX = Regex("(.)\\1+")

    private fun isAsciiWord(token: String): Boolean = token.all { it in 'a'..'z' || it in '0'..'9' }

    /**
     * Rough phonetic key for romanised words so that `Chuttamalle`/`Chutamalle`,
     * `Zindagi`/`Jindagi`, `Kaavaalaa`/`Kavala` and `Dhoom`/`Dum` style spelling drift compare
     * equal. Non-Latin tokens are returned unchanged (they are compared by script directly).
     */
    fun phoneticKey(token: String): String {
        if (token.isEmpty() || !isAsciiWord(token)) return token
        var s = token
        s = s.replace("ph", "f").replace("ck", "k").replace("q", "k")
        s = s.replace('w', 'v').replace('z', 'j')
        s = ASPIRATE_REGEX.replace(s, "")
        s = s.replace("aa", "a").replace("ee", "i").replace("ii", "i")
            .replace("oo", "u").replace("uu", "u")
        s = REPEAT_REGEX.replace(s) { it.groupValues[1] }
        return s
    }

    // --- Edit distance -------------------------------------------------------------------------

    /** Optimal-string-alignment distance: Levenshtein plus adjacent transpositions (`ecoh`/`echo`). */
    fun osaDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev2 = IntArray(b.length + 1)
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    v = min(v, prev2[j - 2] + 1)
                }
                curr[j] = v
            }
            val t = prev2
            prev2 = prev
            prev = curr
            curr = t
        }
        return prev[b.length]
    }

    /** 0..1 similarity from [osaDistance] on already-folded strings. */
    fun similarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val maxLen = max(a.length, b.length)
        return (1.0 - osaDistance(a, b).toDouble() / maxLen).coerceIn(0.0, 1.0)
    }

    /**
     * Token similarity: 1.0 exact, 0.95 phonetic-equal, otherwise typo-tolerant similarity for
     * tokens of length >= 4 (shorter tokens must match exactly to avoid false positives).
     */
    fun tokenSimilarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val pa = phoneticKey(a)
        val pb = phoneticKey(b)
        if (pa == pb) return 0.95
        if (min(a.length, b.length) < 4) return 0.0
        val sim = max(similarity(a, b), similarity(pa, pb) * 0.95)
        return if (sim >= 0.78) sim else 0.0
    }

    /**
     * Symmetric token-set F1 between two folded token lists, using [tokenSimilarity] with a
     * 0.85 acceptance threshold per token. Order independent; each token is consumed once.
     */
    fun tokenF1(a: List<String>, b: List<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val used = BooleanArray(b.size)
        var matched = 0.0
        for (ta in a) {
            var bestIdx = -1
            var best = 0.0
            for (j in b.indices) {
                if (used[j]) continue
                val s = tokenSimilarity(ta, b[j])
                if (s > best) { best = s; bestIdx = j }
            }
            if (bestIdx >= 0 && best >= 0.85) {
                used[bestIdx] = true
                matched += best
            }
        }
        val recall = matched / a.size
        val precision = matched / b.size
        return if (recall + precision == 0.0) 0.0 else 2 * recall * precision / (recall + precision)
    }
}

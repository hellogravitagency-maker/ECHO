package com.spotify.clone.core.lyrics

/** On-device Indic-to-Latin transliteration entry points. */
object Romanizer {

    fun containsIndic(text: String): Boolean {
        for (ch in text) if (ch.code in 0x0900..0x0D7F) return true
        return false
    }

    /** Latin transliteration, or null when [text] has no Indic script (nothing to romanise). */
    fun romanizeOrNull(text: String): String? {
        if (!containsIndic(text)) return null
        return IndicRomanizer.transliterate(text).trim().takeIf { it.isNotEmpty() && it != text }
    }
}

/**
 * Lightweight phonetic romaniser for Devanagari, Tamil, Telugu, Kannada and Malayalam.
 * Block-offset based: the Brahmic scripts share a common layout, so one table drives all five.
 * Devanagari (Hindi) additionally gets schwa deletion; the other scripts keep the inherent "a".
 */
internal object IndicRomanizer {

    private val MULTI_SPACE_REGEX = Regex(" {2,}")

    /** One orthographic syllable: consonant + vowel, or a standalone vowel / sign / digit. */
    private class Syl(
        val consonant: String,
        var vowel: String,
        val inherent: Boolean,
        val isSign: Boolean = false,
        var deleted: Boolean = false
    ) {
        val hasVowel: Boolean get() = !deleted && !isSign && vowel.isNotEmpty()
    }

    fun transliterate(input: String): String {
        if (input.isBlank()) return input
        val sb = StringBuilder(input.length * 2)
        var i = 0
        while (i < input.length) {
            val base = indicBlockBase(input[i].code)
            if (base == -1) {
                sb.append(input[i])
                i++
                continue
            }
            var j = i
            while (j < input.length && indicBlockBase(input[j].code) == base) j++
            sb.append(transliterateRun(input.substring(i, j), base))
            i = j
        }
        return sb.toString()
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }

    private fun transliterateRun(run: String, base: Int): String {
        val syls = ArrayList<Syl>(run.length)
        var i = 0
        while (i < run.length) {
            val offset = run[i].code - base
            if (offset in 0x15..0x39) {
                var consonant = consonantAt(offset, base)
                var next = i + 1
                if (base == 0x0900 && next < run.length && run[next].code - base == 0x3C) {
                    nuktaConsonant(offset)?.let { consonant = it }
                    next++
                }
                val nextOffset = if (next < run.length) run[next].code - base else -1
                when {
                    nextOffset == 0x4D -> { syls += Syl(consonant, "", inherent = false); i = next + 1 }
                    nextOffset in 0x3E..0x4C && matraAt(nextOffset).isNotEmpty() -> {
                        syls += Syl(consonant, matraAt(nextOffset), inherent = false); i = next + 1
                    }
                    else -> { syls += Syl(consonant, "a", inherent = true); i = next }
                }
            } else {
                val s = independentOrSignAt(offset, base)
                val isVowel = offset in 0x05..0x14
                syls += Syl("", s, inherent = false, isSign = !isVowel)
                i++
            }
        }
        if (base == 0x0900) deleteSchwas(syls)
        val sb = StringBuilder()
        for (s in syls) {
            sb.append(s.consonant)
            if (!s.deleted) sb.append(s.vowel)
        }
        return sb.toString()
    }

    /**
     * Hindi schwa deletion, right to left: the word-final inherent "a" is dropped, then a medial inherent
     * "a" is dropped when the syllable before it has a vowel and the one after it keeps its vowel.
     */
    private fun deleteSchwas(syls: List<Syl>) {
        if (syls.size < 2) return
        var last = syls.lastIndex
        while (last >= 0 && syls[last].isSign) last--
        if (last >= 1 && syls[last].inherent && syls.take(last).any { it.hasVowel }) syls[last].deleted = true
        for (i in last - 1 downTo 1) {
            val s = syls[i]
            if (!s.inherent) continue
            val prev = syls[i - 1]
            val next = syls[i + 1]
            if (prev.hasVowel && next.consonant.isNotEmpty() && next.hasVowel) s.deleted = true
        }
    }

    private fun indicBlockBase(code: Int): Int = when (code) {
        in 0x0900..0x097F -> 0x0900 // Devanagari
        in 0x0B80..0x0BFF -> 0x0B80 // Tamil
        in 0x0C00..0x0C7F -> 0x0C00 // Telugu
        in 0x0C80..0x0CFF -> 0x0C80 // Kannada
        in 0x0D00..0x0D7F -> 0x0D00 // Malayalam
        else -> -1
    }

    private fun consonantAt(offset: Int, base: Int): String = when (offset) {
        0x15 -> "k"; 0x16 -> "kh"; 0x17 -> "g"; 0x18 -> "gh"; 0x19 -> "ng"
        0x1A -> "ch"; 0x1B -> "chh"; 0x1C -> "j"; 0x1D -> "jh"; 0x1E -> "ny"
        0x1F -> "t"; 0x20 -> "th"; 0x21 -> "d"; 0x22 -> "dh"; 0x23 -> "n"
        0x24 -> "t"; 0x25 -> "th"; 0x26 -> "d"; 0x27 -> "dh"; 0x28 -> "n"
        0x29 -> "n"
        0x2A -> "p"; 0x2B -> "ph"; 0x2C -> "b"; 0x2D -> "bh"; 0x2E -> "m"
        0x2F -> "y"; 0x30 -> "r"; 0x31 -> "r"; 0x32 -> "l"; 0x33 -> "l"
        0x34 -> if (base == 0x0B80) "zh" else "l"
        0x35 -> "v"; 0x36 -> "sh"; 0x37 -> "sh"; 0x38 -> "s"; 0x39 -> "h"
        else -> ""
    }

    /** Devanagari consonant + nukta (U+093C). */
    private fun nuktaConsonant(offset: Int): String? = when (offset) {
        0x15 -> "q"; 0x16 -> "kh"; 0x17 -> "gh"; 0x1C -> "z"; 0x21 -> "r"; 0x22 -> "rh"; 0x2B -> "f"; 0x2F -> "y"
        else -> null
    }

    private fun matraAt(offset: Int): String = when (offset) {
        0x3E -> "aa"; 0x3F -> "i"; 0x40 -> "ee"; 0x41 -> "u"; 0x42 -> "oo"
        0x43 -> "ri"; 0x44 -> "ri"
        0x45 -> "e"; 0x46 -> "e"; 0x47 -> "e"; 0x48 -> "ai"
        0x49 -> "o"; 0x4A -> "o"; 0x4B -> "o"; 0x4C -> "au"
        else -> ""
    }

    private fun independentOrSignAt(offset: Int, base: Int): String = when (offset) {
        0x01, 0x02 -> "m"
        0x03 -> "h"
        0x05 -> "a"; 0x06 -> "aa"; 0x07 -> "i"; 0x08 -> "ee"
        0x09 -> "u"; 0x0A -> "oo"; 0x0B -> "ri"
        0x0E, 0x0F -> "e"; 0x10 -> "ai"
        0x12, 0x13 -> "o"; 0x14 -> "au"
        0x3E -> "aa"; 0x3F -> "i"; 0x40 -> "ee"; 0x41 -> "u"; 0x42 -> "oo"
        0x46, 0x47 -> "e"; 0x48 -> "ai"; 0x4A, 0x4B -> "o"; 0x4C -> "au"
        0x64, 0x65 -> if (base == 0x0900) "." else ""
        0x58 -> if (base == 0x0900) "q" else ""
        0x59 -> if (base == 0x0900) "kh" else ""
        0x5A -> if (base == 0x0900) "gh" else ""
        0x5B -> if (base == 0x0900) "z" else ""
        0x5C -> if (base == 0x0900) "r" else ""
        0x5D -> if (base == 0x0900) "rh" else ""
        0x5E -> if (base == 0x0900) "f" else ""
        0x5F -> if (base == 0x0900) "y" else ""
        in 0x66..0x6F -> ('0' + (offset - 0x66)).toString()
        else -> ""
    }
}

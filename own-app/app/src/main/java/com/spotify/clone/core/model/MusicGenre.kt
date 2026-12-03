package com.spotify.clone.core.model

import java.util.Locale

/**
 * Structured genre taxonomy for ECHO's same-genre radio and Spotify-style
 * recommendation & queue ordering engine.
 */
enum class MusicGenre(
    val id: String,
    val displayName: String,
    val shortLabel: String,
    val searchQueries: List<String>,
    val keywords: List<String>
) {
    ALL(
        id = "all",
        displayName = "All Genres",
        shortLabel = "All",
        searchQueries = listOf("top hits", "trending songs", "viral hits"),
        keywords = emptyList()
    ),
    TOL_TELUGU(
        id = "tollywood",
        displayName = "Tollywood & Telugu",
        shortLabel = "Telugu",
        searchQueries = listOf("telugu top hits", "anirudh telugu", "thaman telugu hits", "dsp telugu"),
        keywords = listOf(
            "telugu", "tollywood", "devara", "pushpa", "kalki", "guntur", "sita ramam",
            "vaikunthapurramuloo", "rrr", "hi nanna", "geetha govindam", "dasara",
            "chuttamalle", "samajavaragamana", "naatu", "kurchi", "sooseki", "daavudi",
            "anirudh", "thaman", "devi sri prasad", "sid sriram", "keeravani", "ram miriyala",
            "kollywood", "tamil", "jailer", "hukum", "yuvan", "ilaiyaraaja"
        )
    ),
    MELODIES(
        id = "melodies",
        displayName = "Melodies & Romance",
        shortLabel = "Melodies",
        searchQueries = listOf("telugu melodies", "romantic hits", "arijit singh love songs", "sid sriram melodies"),
        keywords = listOf(
            "melody", "melodies", "melodic", "romance", "romantic", "love", "inthandham", "samayama", "chuttamalle",
            "samajavaragamana", "inkem", "kesariya", "tum hi ho", "apna bana le", "tera ban",
            "sid sriram", "shreya ghoshal", "arijit singh", "hesham", "prema", "kaadhal",
            "munbe vaa", "darshana", "vaseegara", "belageddu", "apsara aali", "tamally maak"
        )
    ),
    MASS_BEATS(
        id = "mass_beats",
        displayName = "Mass & Dance Anthems",
        shortLabel = "Mass Beats",
        searchQueries = listOf("telugu mass beats", "indian dance hits", "party anthems"),
        keywords = listOf(
            "mass", "dance", "party", "anthem", "fear song", "daavudi", "ayudha",
            "kurchi", "dum masala", "pushpa pushpa", "kissik", "peelings", "naatu",
            "bhairava", "ta takkara", "dhoom", "rowdy", "butta bomma", "ramuloo",
            "zingaat", "illuminati", "tauba tauba", "chaleya", "hukum", "lollypop", "mi gente"
        )
    ),
    GLOBAL_POP(
        id = "global_pop",
        displayName = "Global Pop",
        shortLabel = "Pop",
        searchQueries = listOf("top pop hits 2026", "the weeknd taylor swift", "billboard pop"),
        keywords = listOf(
            "pop", "weeknd", "taylor swift", "dua lipa", "bruno mars", "billie eilish",
            "sabrina carpenter", "ariana grande", "olivia rodrigo", "ed sheeran", "lady gaga",
            "blinding lights", "starboy", "espresso", "levitating", "die with a smile",
            "bts", "blackpink", "jung kook", "newjeans", "rosé", "yoasobi", "shakira",
            "karol g", "rema", "calm down", "rihanna", "beyoncé", "justin bieber", "adele", "sza"
        )
    ),
    HIP_HOP(
        id = "hip_hop",
        displayName = "Hip-Hop & Rap",
        shortLabel = "Hip-Hop",
        searchQueries = listOf("hip hop rap hits", "kendrick lamar drake", "desi hip hop"),
        keywords = listOf(
            "hip hop", "hip-hop", "rap", "trap", "drill", "kendrick", "drake", "travis scott",
            "kanye", "eminem", "metro boomin", "divine", "hanumankind", "kr\$na", "badshah",
            "sidhu moose wala", "karan aujla", "shubh", "ap dhillon", "bad bunny", "central cee",
            "j. cole", "post malone", "not like us", "big dawgs", "excuses"
        )
    ),
    ELECTRONIC(
        id = "electronic",
        displayName = "Electronic & EDM",
        shortLabel = "Electronic",
        searchQueries = listOf("edm dance electronic", "house synthwave hits", "club mix"),
        keywords = listOf(
            "edm", "electronic", "house", "techno", "trance", "synth", "club", "dj",
            "alan walker", "calvin harris", "david guetta", "marshmello", "fred again", "remix",
            "avicii", "martin garrix", "daft punk", "kshmr", "nucleya", "alok", "stromae"
        )
    ),
    ROCK(
        id = "rock",
        displayName = "Rock & Alternative",
        shortLabel = "Rock",
        searchQueries = listOf("rock alternative hits", "coldplay imagine dragons", "indie rock"),
        keywords = listOf(
            "rock", "alternative", "metal", "punk rock", "pop punk", "post-punk", "coldplay", "imagine dragons",
            "linkin park", "arctic monkeys", "nirvana", "queen", "radiohead",
            "metallica", "kenshi yonezu", "ado", "bohemian rhapsody", "believer"
        )
    ),
    BOLLYWOOD(
        id = "bollywood",
        displayName = "Bollywood & Hindi",
        shortLabel = "Hindi",
        searchQueries = listOf("hindi top hits", "bollywood chartbusters", "pritam arijit hits"),
        keywords = listOf(
            "hindi", "bollywood", "brahmastra", "pathaan", "jawan", "animal", "stree",
            "pritam", "a.r. rahman", "shankar", "vishal", "jubin nautiyal", "atif aslam",
            "sonu nigam", "kishore kumar", "lata mangeshkar", "sachin-jigar", "amit trivedi",
            "sunidhi chauhan", "mithoon", "kk", "mohit chauhan", "ajay-atul"
        )
    ),
    LO_FI(
        id = "lofi",
        displayName = "Lo-Fi & Chill",
        shortLabel = "Lo-Fi",
        searchQueries = listOf("chill lofi beats", "acoustic late night chill", "midnight chill"),
        keywords = listOf(
            "lo-fi", "lofi", "chill", "ambient", "midnight", "late night", "sleep",
            "study", "rain", "reverie", "soft", "acoustic chill", "unplugged",
            "cigarettes after sex", "ludovico einaudi", "apocalypse", "experience"
        )
    ),
    INDIE(
        id = "indie",
        displayName = "Indie & Acoustic",
        shortLabel = "Indie",
        searchQueries = listOf("indie acoustic folk", "telugu indie songs", "anuv jain prateek kuhad"),
        keywords = listOf(
            "indie", "folk", "acoustic", "singer-songwriter", "ram miriyala", "vivek sagar",
            "balagam", "kancharapalem", "anuv jain", "prateek kuhad", "when chai met toast",
            "fujii kaze", "ali sethi", "pasoori", "khalasi", "aditya gadhvi", "anupam roy",
            "raghu dixit", "lana del rey", "tame impala"
        )
    ),
    DEVOTIONAL(
        id = "devotional",
        displayName = "Devotional & Classical",
        shortLabel = "Classical",
        searchQueries = listOf("indian classical devotional", "suprabhatam peaceful", "carnatic instrumental"),
        keywords = listOf(
            "devotional", "classical", "carnatic", "hindustani", "mantra", "suprabhatam",
            "annamayya", "bhajan", "shiva", "hanuman", "sitar", "flute", "raga",
            "nusrat fateh", "rahat fateh", "kun faya kun", "afreen", "yesudas", "joe hisaishi"
        )
    );

    /**
     * Neighbor genres (ported from RecommendationEngine _RECO_GENRE_NEIGHBORS)
     * so fallback widening never drifts into unrelated musical styles.
     */
    fun neighborGenres(): List<MusicGenre> = when (this) {
        TOL_TELUGU -> listOf(MELODIES, MASS_BEATS, INDIE)
        MELODIES -> listOf(LO_FI, TOL_TELUGU, BOLLYWOOD, INDIE)
        MASS_BEATS -> listOf(TOL_TELUGU, ELECTRONIC, HIP_HOP)
        GLOBAL_POP -> listOf(ELECTRONIC, INDIE, HIP_HOP)
        HIP_HOP -> listOf(GLOBAL_POP, MASS_BEATS, ELECTRONIC)
        ELECTRONIC -> listOf(GLOBAL_POP, MASS_BEATS, LO_FI)
        ROCK -> listOf(INDIE, GLOBAL_POP)
        BOLLYWOOD -> listOf(MELODIES, INDIE, LO_FI)
        LO_FI -> listOf(MELODIES, INDIE, ELECTRONIC)
        INDIE -> listOf(MELODIES, LO_FI, ROCK, TOL_TELUGU)
        DEVOTIONAL -> listOf(INDIE, LO_FI, MELODIES)
        ALL -> listOf(GLOBAL_POP, TOL_TELUGU, MELODIES)
    }

    val displayNameLower: String = displayName.lowercase(Locale.ROOT)
    val shortLabelLower: String = shortLabel.lowercase(Locale.ROOT)

    fun matchesTrack(track: Track): Boolean {
        if (this == ALL) return true
        val declaredGenre = resolveDeclaredGenre(track.genre)
        if (declaredGenre != null) {
            if (declaredGenre == this) return true
            if (!isCompatibleGenrePair(declaredGenre, this)) return false
            val haystack = "${track.title} ${track.artistName} ${track.albumName}".lowercase(Locale.ROOT)
            return keywords.any { containsWholeTerm(haystack, it) }
        }
        val haystack = "${track.title} ${track.artistName} ${track.albumName}".lowercase(Locale.ROOT)
        return keywords.any { containsWholeTerm(haystack, it) } || inferGenre(track) == this
    }

    companion object {
        val selectableGenres: List<MusicGenre> = entries.filter { it != ALL }

        private val EXPLICIT_TAG_ALIASES: Map<String, MusicGenre> = mapOf(
            "tollywood" to TOL_TELUGU,
            "telugu" to TOL_TELUGU,
            "kollywood" to TOL_TELUGU,
            "tamil" to TOL_TELUGU,
            "melody" to MELODIES,
            "melodies" to MELODIES,
            "romance" to MELODIES,
            "romantic" to MELODIES,
            "mass" to MASS_BEATS,
            "mass beats" to MASS_BEATS,
            "dance" to MASS_BEATS,
            "party" to MASS_BEATS,
            "pop" to GLOBAL_POP,
            "global pop" to GLOBAL_POP,
            "k-pop" to GLOBAL_POP,
            "kpop" to GLOBAL_POP,
            "latin" to GLOBAL_POP,
            "hip hop" to HIP_HOP,
            "hip-hop" to HIP_HOP,
            "hiphop" to HIP_HOP,
            "rap" to HIP_HOP,
            "trap" to HIP_HOP,
            "edm" to ELECTRONIC,
            "electronic" to ELECTRONIC,
            "house" to ELECTRONIC,
            "techno" to ELECTRONIC,
            "dance / edm" to ELECTRONIC,
            "rock" to ROCK,
            "alternative" to ROCK,
            "metal" to ROCK,
            "hindi" to BOLLYWOOD,
            "bollywood" to BOLLYWOOD,
            "lofi" to LO_FI,
            "lo-fi" to LO_FI,
            "chill" to LO_FI,
            "chill & lo-fi" to LO_FI,
            "ambient" to LO_FI,
            "indie" to INDIE,
            "acoustic" to INDIE,
            "folk" to INDIE,
            "classical" to DEVOTIONAL,
            "devotional" to DEVOTIONAL,
            "carnatic" to DEVOTIONAL
        )

        fun resolveDeclaredGenre(rawTag: String?): MusicGenre? {
            val declared = rawTag?.trim()?.lowercase(Locale.ROOT).orEmpty()
            if (declared.isBlank() || declared == "all" || declared == "music") return null
            EXPLICIT_TAG_ALIASES[declared]?.let { return it }
            selectableGenres.firstOrNull { g ->
                declared == g.id || declared == g.shortLabelLower || declared == g.displayNameLower
            }?.let { return it }
            // Check exact boundary match against genre labels/ids before substring matching
            selectableGenres.firstOrNull { g ->
                containsWholeTerm(declared, g.shortLabelLower) || containsWholeTerm(declared, g.id)
            }?.let { return it }
            return EXPLICIT_TAG_ALIASES.entries
                .firstOrNull { (alias, _) -> containsWholeTerm(declared, alias) }
                ?.value
        }

        private fun isCompatibleGenrePair(a: MusicGenre, b: MusicGenre): Boolean =
            b in a.neighborGenres() || a in b.neighborGenres()

        internal fun containsWholeTerm(haystack: String, term: String): Boolean {
            if (term.isBlank() || haystack.length < term.length) return false
            var fromIndex = 0
            while (fromIndex <= haystack.length - term.length) {
                val idx = haystack.indexOf(term, startIndex = fromIndex)
                if (idx < 0) return false
                val beforeOk = idx == 0 || !haystack[idx - 1].isLetterOrDigit()
                val afterIdx = idx + term.length
                val afterOk = afterIdx >= haystack.length || !haystack[afterIdx].isLetterOrDigit()
                if (beforeOk && afterOk) return true
                fromIndex = idx + 1
            }
            return false
        }

        fun fromId(id: String?): MusicGenre {
            if (id.isNullOrBlank()) return ALL
            val trimmed = id.trim()
            return entries.find {
                it.id.equals(trimmed, ignoreCase = true) ||
                    it.displayName.equals(trimmed, ignoreCase = true) ||
                    it.shortLabel.equals(trimmed, ignoreCase = true)
            } ?: resolveDeclaredGenre(trimmed) ?: ALL
        }

        /**
         * Infers the strongest matching genre from explicit tag + track metadata.
         * Uses whole-term boundary matching so short tokens like "kk", "rap", "pop"
         * never trigger false substring collisions.
         */
        fun inferGenre(track: Track): MusicGenre {
            resolveDeclaredGenre(track.genre)?.let { return it }

            val titleAlbum = "${track.title} ${track.albumName}".lowercase(Locale.ROOT)
            val artist = track.artistName.lowercase(Locale.ROOT)
            val declared = track.genre.trim().lowercase(Locale.ROOT)

            var bestGenre = GLOBAL_POP
            var bestScore = 0
            for (genre in selectableGenres) {
                var score = 0
                for (kw in genre.keywords) {
                    if (containsWholeTerm(artist, kw)) score += 2
                    else if (containsWholeTerm(titleAlbum, kw) || (declared.isNotBlank() && containsWholeTerm(declared, kw))) {
                        score += 1
                    }
                }
                if (score > bestScore) {
                    bestScore = score
                    bestGenre = genre
                }
            }
            return if (bestScore > 0) bestGenre else GLOBAL_POP
        }
    }
}

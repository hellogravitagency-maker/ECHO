package com.spotify.clone.core.recommendation

import android.content.Context
import android.speech.tts.TextToSpeech
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.player.SmartRadioQueue
import java.util.Locale

enum class DjPersona(
    val id: String,
    val displayName: String,
    val badge: String,
    val tagline: String,
    val pitch: Float,
    val speechRate: Float
) {
    XAVIER("xavier", "Xavier \"X\"", "Classic Host", "Warm radio storytelling & taste deep dives", 0.94f, 1.0f),
    ANANYA("ananya", "Ananya Desi", "Film & Melody", "Cinema OST insider covering Telugu, Hindi & Tamil drops", 1.05f, 1.03f),
    NOVA("nova", "Nova Pulse", "Night Mix", "Beat-matched synth, EDM & late-night driving vibes", 0.88f, 1.06f),
    ECHO_AI("echo_ai", "ECHO Studio", "Minimal", "Crisp concise context cards between blocks", 1.0f, 1.02f)
}

data class DjSegment(
    val id: String,
    val blockTitle: String,
    val commentary: String,
    val tracks: List<Track>,
    val persona: DjPersona
)

data class AiDjState(
    val isActive: Boolean = false,
    val selectedPersona: DjPersona = DjPersona.XAVIER,
    val voiceEnabled: Boolean = false,
    val activeSegmentIndex: Int = 0,
    val segments: List<DjSegment> = emptyList(),
    val lastPrompt: String = "",
    val suggestedPrompts: List<String> = listOf(
        "Spin upbeat 2026 hits & energetic anthems",
        "Play deep cuts outside my usual rotation",
        "Switch to late night lo-fi & acoustic melodies",
        "Play more from my favorite liked artists"
    )
)

/**
 * Interactive AI DJ Engine modeled after Spotify's DJInteractionManagerService & Lexicon DJPersona.
 * Generates alternating spoken/card commentary blocks (comfort favorites, 2026 fresh drops,
 * unexplored exploration gems, and user-prompted vibe pivots) with optional on-device Android TTS.
 */
object EchoAiDjEngine {

    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady: Boolean = false

    fun initTts(context: Context) {
        if (tts != null) return
        val appCtx = context.applicationContext
        tts = TextToSpeech(appCtx) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                tts?.language = Locale.US
            }
        }
    }

    fun speakCommentary(commentary: String, persona: DjPersona) {
        val engine = tts ?: return
        if (!ttsReady) return
        engine.setPitch(persona.pitch)
        engine.setSpeechRate(persona.speechRate)
        engine.speak(commentary, TextToSpeech.QUEUE_FLUSH, null, "echo_dj_${System.currentTimeMillis()}")
    }

    fun stopSpeaking() {
        runCatching { tts?.stop() }
    }

    fun buildDjSession(
        persona: DjPersona,
        userName: String,
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        catalogPool: List<Track>,
        customPrompt: String = ""
    ): List<DjSegment> {
        val cleanName = userName.trim().ifBlank { "there" }
        val pool = catalogPool.filter { !EchoRecommendationEngine.isDismissed(it) && !EchoRecommendationEngine.isJunkTitle(it.title) }
            .distinctBy { SmartRadioQueue.normalizedSongKey(it.title, it.artistName) }
        if (pool.isEmpty()) return emptyList()

        val timeBucket = EchoRecommendationEngine.getTimeOfDayBucket()
        val topArtist = EchoRecommendationEngine.getTopLearnedArtists(recentlyPlayed, favorites, limit = 1)
            .firstOrNull()
            ?: pool.first().artistName
        val preferredGenre = EchoRecommendationEngine.getTopPreferredGenre(recentlyPlayed, favorites)

        val segments = mutableListOf<DjSegment>()

        // If the user explicitly prompted the AI DJ (GenerateAndPlayRecs with prompt_)
        if (customPrompt.isNotBlank()) {
            val (plan, promptTracks) = PromptPlaylistEngine.buildPromptedPlaylist(
                prompt = customPrompt,
                candidatePool = pool,
                favorites = favorites,
                recentlyPlayed = recentlyPlayed,
                limit = 8
            )
            if (promptTracks.isNotEmpty()) {
                val ack = when (persona) {
                    DjPersona.ANANYA -> "Got you, $cleanName! Shifting straight into ${plan.summary.lowercase(Locale.ROOT)} — starting with ${promptTracks.first().title}."
                    DjPersona.NOVA -> "Locked in. Re-routing the decks to ${plan.cleanTitle}. Let's roll with ${promptTracks.first().artistName}."
                    else -> "Say less, $cleanName — queuing up ${plan.cleanTitle} (${plan.summary}), kicking off with ${promptTracks.first().title}."
                }
                segments += DjSegment(
                    id = "dj_prompt_${System.currentTimeMillis()}",
                    blockTitle = "Prompted Set • ${plan.cleanTitle}",
                    commentary = ack,
                    tracks = promptTracks.take(5),
                    persona = persona
                )
            }
        }

        // Block 1: Rotation Comfort + Time of Day
        val comfortRecs = EchoRecommendationEngine.generateHomeRecommendationsWithReasons(
            recentlyPlayed = recentlyPlayed,
            favorites = favorites,
            catalogPool = pool,
            limit = 6
        ).map { it.track }.take(4)
        if (comfortRecs.isNotEmpty()) {
            val commentary = when (persona) {
                DjPersona.XAVIER -> "Hey $cleanName, it's ${persona.displayName}. Starting your ${timeBucket.label.lowercase(Locale.ROOT)} set with heavy rotation energy around $topArtist and ${preferredGenre.shortLabel}."
                DjPersona.ANANYA -> "Welcome back $cleanName! Opening with tracks glued to your ${preferredGenre.shortLabel} wavelength — first up, ${comfortRecs.first().title}."
                DjPersona.NOVA -> "Decks synced for ${timeBucket.label}. Warming up your queue with ${comfortRecs.first().title} by ${comfortRecs.first().artistName}."
                DjPersona.ECHO_AI -> "${timeBucket.label} anchor set • Anchored on $topArtist & ${preferredGenre.shortLabel}."
            }
            segments += DjSegment(
                id = "dj_comfort",
                blockTitle = "Your ${timeBucket.label} Rotation",
                commentary = commentary,
                tracks = comfortRecs,
                persona = persona
            )
        }

        // Block 2: 2026 / Fresh New Drops
        val freshPool = pool.filter { it.releaseYear == "2026" || it.badgeLabel?.contains("2026") == true }
            .ifEmpty { pool.shuffled().take(8) }
            .take(4)
        if (freshPool.isNotEmpty()) {
            segments += DjSegment(
                id = "dj_fresh",
                blockTitle = "2026 Trending & Fresh Drops",
                commentary = "Switching gears to what's blowing up right now — fresh releases and trending cinema & chart picks matching your profile.",
                tracks = EchoRecommendationEngine.spotifyArtistInterleave(freshPool),
                persona = persona
            )
        }

        // Block 3: LinUCB Unexplored Discovery Gems
        val gems = EchoTasteMlModel.rankCandidatesWithMl(
            candidates = pool,
            favorites = favorites,
            recentlyPlayed = recentlyPlayed,
            limit = 5,
            explorationAlpha = 0.85f
        ).map { it.track }
        if (gems.isNotEmpty()) {
            segments += DjSegment(
                id = "dj_explore",
                blockTitle = "Something New Outside Your Rotation",
                commentary = "Here's a sharp left turn curated by our taste bandit — tracks you haven't overplayed yet, led by ${gems.first().title}.",
                tracks = gems.take(4),
                persona = persona
            )
        }

        return segments
    }
}

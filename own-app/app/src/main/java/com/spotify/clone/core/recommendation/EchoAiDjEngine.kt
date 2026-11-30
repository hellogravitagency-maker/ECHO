package com.spotify.clone.core.recommendation

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.spotify.clone.core.model.Track
import com.spotify.clone.core.recommendation.model.ArtistSpread
import com.spotify.clone.core.recommendation.model.ExploreConfig
import com.spotify.clone.core.recommendation.model.RankContext
import com.spotify.clone.core.recommendation.model.RankRequest
import com.spotify.clone.core.recommendation.model.TrackKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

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
 * ECHO DJ: alternating card and spoken blocks (your rotation, fresh releases, something new) with optional
 * on-device Android TTS. The tracks are real ranker output. The commentary is a persona template filled with
 * facts from your listening (top artist, genre, daypart); it is not generated text.
 */
object EchoAiDjEngine {

    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var ttsReady: Boolean = false
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private val utteranceCounter = AtomicLong()

    @Synchronized
    fun initTts(context: Context) {
        if (tts != null) return
        val appCtx = context.applicationContext
        audioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        tts = TextToSpeech(appCtx) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                tts?.language = Locale.US
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) = abandonFocus()

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) = abandonFocus()
                    override fun onStop(utteranceId: String?, interrupted: Boolean) = abandonFocus()
                })
            }
        }
    }

    /** Releases the TTS engine (when the DJ is turned off or the app goes away). */
    @Synchronized
    fun shutdown() {
        abandonFocus()
        runCatching { tts?.shutdown() }
        tts = null
        ttsReady = false
    }

    fun speakCommentary(commentary: String, persona: DjPersona) {
        val engine = tts ?: return
        if (!ttsReady) return
        requestDuckFocus()
        engine.setPitch(persona.pitch)
        engine.setSpeechRate(persona.speechRate)
        engine.speak(commentary, TextToSpeech.QUEUE_FLUSH, null, "echo_dj_${utteranceCounter.incrementAndGet()}")
    }

    fun stopSpeaking() {
        runCatching { tts?.stop() }
        abandonFocus()
    }

    /** Asks the music to duck while the DJ talks. */
    @Synchronized
    private fun requestDuckFocus() {
        val am = audioManager ?: return
        if (focusRequest != null) return
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .build()
        focusRequest = req
        am.requestAudioFocus(req)
    }

    @Synchronized
    private fun abandonFocus() {
        focusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    /**
     * Blocking convenience for callers that are not in a coroutine yet. It still computes on
     * Dispatchers.Default, but it blocks the caller: use [buildDjSessionAsync] from UI code.
     */
    fun buildDjSession(
        persona: DjPersona,
        userName: String,
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        catalogPool: List<Track>,
        customPrompt: String = ""
    ): List<DjSegment> = runBlocking(Dispatchers.Default) {
        buildDjSessionAsync(persona, userName, favorites, recentlyPlayed, catalogPool, customPrompt)
    }

    suspend fun buildDjSessionAsync(
        persona: DjPersona,
        userName: String,
        favorites: List<Track>,
        recentlyPlayed: List<Track>,
        catalogPool: List<Track>,
        customPrompt: String = ""
    ): List<DjSegment> = withContext(Dispatchers.Default) {
        val cleanName = userName.trim().ifBlank { "there" }
        val pool = catalogPool
            .filter { !EchoRecommendationEngine.isDismissed(it) && !EchoRecommendationEngine.isJunkTitle(it.title) }
            .distinctBy { TrackKey.of(it) }
        if (pool.isEmpty()) return@withContext emptyList()

        val timeBucket = EchoRecommendationEngine.getTimeOfDayBucket()
        val topArtist = EchoRecommendationEngine.getTopLearnedArtists(recentlyPlayed, favorites, limit = 1)
            .firstOrNull()
            ?: pool.first().artistName
        val preferredGenre = EchoRecommendationEngine.getTopPreferredGenre(recentlyPlayed, favorites)
        val ctx = RankContext(favorites, recentlyPlayed)

        // DJ blocks are not shelves: no impression logging, the ranker only supplies order and taste
        suspend fun rank(candidates: List<Track>, limit: Int, explore: ExploreConfig = ExploreConfig()): List<Track> =
            EchoTasteMlModel.model.rank(RankRequest(candidates, ctx, limit, explore)).map { it.track }

        val segments = mutableListOf<DjSegment>()

        if (customPrompt.isNotBlank()) {
            val (plan, promptTracks) = PromptPlaylistEngine.buildPromptedPlaylistAsync(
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

        // Block 1: your rotation, ranked for the current daypart
        val comfortRecs = rank(pool, 6).take(4)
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

        // Block 2: releases of this and last year. Nothing fresh in the pool means no block, no filler.
        val year = Calendar.getInstance().get(Calendar.YEAR)
        val fresh = pool.filter { (it.releaseYear.toIntOrNull() ?: 0) >= year - 1 }
        if (fresh.isNotEmpty()) {
            val groups = HashMap<String, Int>()
            val freshTracks = ArtistSpread.spread(rank(fresh, 4)) { groups.getOrPut(TrackKey.artist(it.artistName)) { groups.size } }
            segments += DjSegment(
                id = "dj_fresh",
                blockTitle = "Fresh Releases",
                commentary = "Switching gears to recent releases from $year and ${year - 1} that fit your profile.",
                tracks = freshTracks,
                persona = persona
            )
        }

        // Block 3: heavy exploration weight, tracks outside your usual rotation
        val gems = rank(pool, 5, ExploreConfig(strength = 0.85f))
        if (gems.isNotEmpty()) {
            segments += DjSegment(
                id = "dj_explore",
                blockTitle = "Something New Outside Your Rotation",
                commentary = "A left turn: tracks you have not played much, led by ${gems.first().title}.",
                tracks = gems.take(4),
                persona = persona
            )
        }

        segments
    }
}

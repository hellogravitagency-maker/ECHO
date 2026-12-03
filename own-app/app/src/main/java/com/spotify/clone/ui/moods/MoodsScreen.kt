package com.spotify.clone.ui.moods

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.data.SampleCatalog
import com.spotify.clone.core.data.WorldOnboardingCatalog
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoNavBar
import com.spotify.clone.core.designsystem.EchoTints
import com.spotify.clone.core.model.MusicGenre
import com.spotify.clone.core.model.MusicMood
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.core.player.SmartRadioQueue
import com.spotify.clone.core.recommendation.EchoRecommendationEngine
import com.spotify.clone.core.recommendation.EchoTasteMlModel
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.components.CategoryCard
import com.spotify.clone.ui.components.CategoryItem
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun MoodsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val repository = remember { AudioRepository(context) }
    val musicController = remember { MusicController.getInstance(context) }
    val scope = rememberCoroutineScope()
    var pendingMoodJob by remember { mutableStateOf<Job?>(null) }
    val s = Echo.spacing
    val gridState = rememberLazyGridState()
    val collapsePx = with(LocalDensity.current) { s.s9.toPx() }
    val progress = remember(gridState, collapsePx) {
        { if (gridState.firstVisibleItemIndex == 0) (gridState.firstVisibleItemScrollOffset / collapsePx).coerceIn(0f, 1f) else 1f }
    }
    val bottom = LocalMiniPlayerScrollClearance.current + safeDrawingBottomPadding() + s.s6

    GlassHeaderLayout(
        modifier = modifier.fillMaxSize().background(Echo.colors.bg),
        header = { EchoNavBar(title = "Moods & Vibes", onBack = onBack, progress = progress, modifier = it) },
    ) { topInset ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = s.screenMargin, end = s.screenMargin, top = topInset, bottom = bottom),
            horizontalArrangement = Arrangement.spacedBy(s.s3),
            verticalArrangement = Arrangement.spacedBy(s.s3),
        ) {
            item(key = "title", span = { GridItemSpan(2) }) {
                Text(
                    "Moods & Vibes",
                    style = Echo.type.largeTitle,
                    color = Echo.colors.textPrimary,
                    modifier = Modifier.padding(bottom = s.s2).semantics { heading() },
                )
            }
            items(MusicMood.entries, key = { it.id }) { mood ->
                CategoryCard(
                    category = CategoryItem(mood.id, mood.title, EchoTints.forKey(mood.title)),
                    subtitle = mood.subtitle,
                    onClick = {
                        pendingMoodJob?.cancel()
                        pendingMoodJob = scope.launch {
                            Toast.makeText(context, "Building ${mood.title} mix...", Toast.LENGTH_SHORT).show()
                            val ordered = withContext(Dispatchers.IO) {
                                EchoRecommendationEngine.setActiveMood(mood)
                                val langs = EchoRecommendationEngine.getOnboardedLanguages()
                                val artists = EchoRecommendationEngine.getOnboardedArtists()
                                val favorites = runCatching { repository.getFavoriteTracks().first() }.getOrDefault(emptyList())
                                val recent = runCatching { repository.getRecentlyPlayedTracks().first() }.getOrDefault(emptyList())
                                val persisted = runCatching { repository.getAllPersistedTracks() }.getOrDefault(emptyList())

                                val queries = buildList {
                                    langs.firstOrNull { !it.equals("Global", ignoreCase = true) }?.let { lang ->
                                        add("$lang ${mood.titleLower} songs")
                                    }
                                    artists.firstOrNull()?.let { art ->
                                        add("$art ${mood.titleLower}")
                                    }
                                    addAll(mood.searchTerms.take(2))
                                }.distinct().take(3)

                                val online = coroutineScope {
                                    queries.map { q ->
                                        async { runCatching { repository.search(q) }.getOrDefault(emptyList()) }
                                    }.awaitAll().flatten()
                                }
                                val pool = (online + persisted + favorites + recent +
                                    WorldOnboardingCatalog.allOnboardingTracks() + SampleCatalog.sampleTracks)
                                    .filter { !EchoRecommendationEngine.isDismissed(it) && !EchoRecommendationEngine.isJunkTitle(it.title) }
                                    .distinctBy { SmartRadioQueue.normalizedSongKey(it.title, it.artistName) }

                                val moodMatches = pool.filter { mood.matchesTrack(it) }
                                val genreMatches = if (moodMatches.size >= 8) moodMatches else {
                                    (moodMatches + pool.filter { MusicGenre.inferGenre(it) in mood.relatedGenres })
                                        .distinctBy { it.id }
                                }
                                val langFiltered = if (langs.isNotEmpty() && langs.none { it.equals("Global", ignoreCase = true) }) {
                                    val inLang = genreMatches.filter { WorldOnboardingCatalog.matchesPreferredLanguages(it, langs) }
                                    if (inLang.size >= 6) inLang else genreMatches
                                } else {
                                    genreMatches
                                }
                                val candidates = langFiltered.ifEmpty { pool }
                                val ranked = EchoTasteMlModel.rankCandidatesWithMl(
                                    candidates = candidates,
                                    favorites = favorites,
                                    recentlyPlayed = recent,
                                    limit = 30
                                ).map { it.track }.ifEmpty { candidates }
                                val scoredByMood = ranked.sortedByDescending { tr ->
                                    val langBonus = if (langs.isEmpty() || WorldOnboardingCatalog.matchesPreferredLanguages(tr, langs)) 0.35f else 0f
                                    val artistBonus = if (EchoRecommendationEngine.primaryArtistOf(tr.artistName).lowercase() in artists) 0.45f else 0f
                                    mood.matchScore(tr) + langBonus + artistBonus
                                }
                                EchoRecommendationEngine.spotifyArtistInterleave(scoredByMood).take(30)
                            }
                            if (ordered.isNotEmpty()) {
                                musicController.playMoodMix(mood, ordered)
                            } else {
                                Toast.makeText(context, "No tracks found for ${mood.title}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                )
            }
        }
    }
}

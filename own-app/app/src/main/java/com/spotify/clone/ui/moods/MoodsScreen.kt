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
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoNavBar
import com.spotify.clone.core.designsystem.EchoTints
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.components.CategoryCard
import com.spotify.clone.ui.components.CategoryItem
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private data class MoodTile(
    val title: String,
    val subtitle: String,
    val query: String,
)

private val moodTiles = listOf(
    MoodTile("Focus", "Deep concentration", "lofi chill instrumental"),
    MoodTile("Workout", "High energy beats", "workout gym hits"),
    MoodTile("Chill", "Laid-back grooves", "chill acoustic vibes"),
    MoodTile("Late Night", "After hours", "late night r&b"),
    MoodTile("Party", "Turn it up", "dance party anthems"),
    MoodTile("Melancholy", "Rainy day feels", "sad acoustic melodies"),
    MoodTile("Morning Boost", "Start bright", "feel good morning pop"),
    MoodTile("Road Trip", "Open highway", "road trip classic hits"),
    MoodTile("Study", "Calm & steady", "ambient piano study"),
    MoodTile("Sleep", "Drift off softly", "ambient sleep sounds"),
    MoodTile("Acoustic", "Stripped back", "acoustic unplugged"),
    MoodTile("Feel Good", "Instant uplift", "upbeat happy hits")
)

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
            items(moodTiles, key = { it.title }) { mood ->
                CategoryCard(
                    category = CategoryItem(mood.title, mood.title, EchoTints.forKey(mood.title)),
                    subtitle = mood.subtitle,
                    onClick = {
                        pendingMoodJob?.cancel()
                        pendingMoodJob = scope.launch {
                            val tracks = runCatching { repository.search(mood.query) }.getOrDefault(emptyList())
                            if (tracks.isNotEmpty()) {
                                musicController.playTrack(tracks.first(), tracks)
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

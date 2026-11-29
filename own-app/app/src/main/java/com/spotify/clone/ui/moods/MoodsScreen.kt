package com.spotify.clone.ui.moods

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.data.AudioRepository
import com.spotify.clone.core.designsystem.EchoRadius
import com.spotify.clone.core.designsystem.EchoSpacing
import com.spotify.clone.core.designsystem.LocalAppTheme
import com.spotify.clone.core.designsystem.ThemeManager
import com.spotify.clone.core.designsystem.resolvedBackground
import com.spotify.clone.core.player.MusicController
import com.spotify.clone.ui.common.AppleGlassHeader
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance
import kotlinx.coroutines.launch

private data class MoodTile(
    val title: String,
    val subtitle: String,
    val query: String,
    val colors: List<Color>
)

private val moodTiles = listOf(
    MoodTile("Focus", "Deep concentration", "lofi chill instrumental", listOf(Color(0xFF0F2027), Color(0xFF2C5364))),
    MoodTile("Workout", "High energy beats", "workout gym hits", listOf(Color(0xFFFF416C), Color(0xFFFF4B2B))),
    MoodTile("Chill", "Laid-back grooves", "chill acoustic vibes", listOf(Color(0xFF11998E), Color(0xFF38EF7D))),
    MoodTile("Late Night", "After hours", "late night r&b", listOf(Color(0xFF232526), Color(0xFF414345))),
    MoodTile("Party", "Turn it up", "dance party anthems", listOf(Color(0xFFDA22FF), Color(0xFF9733EE))),
    MoodTile("Melancholy", "Rainy day feels", "sad acoustic melodies", listOf(Color(0xFF373B44), Color(0xFF4286F4))),
    MoodTile("Morning Boost", "Start bright", "feel good morning pop", listOf(Color(0xFFF7971E), Color(0xFFFFD200))),
    MoodTile("Road Trip", "Open highway", "road trip classic hits", listOf(Color(0xFFEB3349), Color(0xFFF45C43))),
    MoodTile("Study", "Calm & steady", "ambient piano study", listOf(Color(0xFF4B6CB7), Color(0xFF182848))),
    MoodTile("Sleep", "Drift off softly", "ambient sleep sounds", listOf(Color(0xFF141E30), Color(0xFF243B55))),
    MoodTile("Acoustic", "Stripped back", "acoustic unplugged", listOf(Color(0xFF3E4C59), Color(0xFF616E7C))),
    MoodTile("Feel Good", "Instant uplift", "upbeat happy hits", listOf(Color(0xFF00B4DB), Color(0xFF0083B0)))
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
    val activeTheme = LocalAppTheme.current
    val isDarkMode by ThemeManager.isDarkMode.collectAsState()
    val bgColor = activeTheme.resolvedBackground(isDarkMode)
    val navBottomPadding = safeDrawingBottomPadding()
    val miniPlayerClearance = LocalMiniPlayerScrollClearance.current

    GlassHeaderLayout(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor),
        header = { headerModifier ->
            AppleGlassHeader(
                title = "Moods & Vibes",
                subtitle = "Pick a mood to launch a tailored mix",
                onBack = onBack,
                modifier = headerModifier,
            )
        },
    ) { topInset ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = EchoSpacing.screenHorizontalMargin,
                end = EchoSpacing.screenHorizontalMargin,
                top = topInset + 8.dp,
                bottom = miniPlayerClearance + navBottomPadding + 24.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(moodTiles, key = { it.title }) { mood ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp)
                        .clip(RoundedCornerShape(EchoRadius.md))
                        .background(Brush.linearGradient(mood.colors))
                        .clickable {
                            scope.launch {
                                val tracks = runCatching { repository.search(mood.query) }
                                    .getOrDefault(emptyList())
                                if (tracks.isNotEmpty()) {
                                    musicController.playTrack(tracks.first(), tracks)
                                } else {
                                    Toast.makeText(
                                        context,
                                        "No tracks found for ${mood.title}",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                        .padding(14.dp),
                    contentAlignment = Alignment.BottomStart
                ) {
                    Column {
                        Text(
                            text = mood.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = mood.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
            }
        }
    }
}

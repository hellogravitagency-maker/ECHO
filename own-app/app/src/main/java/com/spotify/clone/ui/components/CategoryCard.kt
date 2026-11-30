package com.spotify.clone.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoArtworkImage
import com.spotify.clone.core.designsystem.echoPress

data class CategoryItem(
    val id: String,
    val title: String,
    val backgroundColor: Color,
    val imageUrl: String = "",
    val searchQuery: String = title
)

/**
 * Category tile (spec 4.3): flat tint, white `headline` title bottom-start, optional 48 dp art
 * bottom-end. Shared by Search browse, Moods and Genres. [action] is an optional top-end control.
 */
@Composable
fun CategoryCard(
    category: CategoryItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onLongClick: (() -> Unit)? = null,
    action: (@Composable BoxScope.() -> Unit)? = null,
) {
    val s = Echo.spacing
    val shape = Echo.shapes.squircle(Echo.radius.r12)
    val tileBrush = remember(category.backgroundColor) {
        Brush.linearGradient(
            listOf(
                category.backgroundColor,
                lerp(category.backgroundColor, Color.Black, 0.24f),
            )
        )
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(s.space80 + s.space8)
            .clip(shape)
            .background(tileBrush)
            .border(s.hairline, Color.White.copy(alpha = 0.14f), shape)
            .echoPress(pressedScale = 0.96f, onLongClick = onLongClick, onClick = onClick)
    ) {
        if (category.imageUrl.isNotBlank()) {
            EchoArtworkImage(
                imageUrl = category.imageUrl,
                contentDescription = null,
                seedKey = category.title,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = s.s2, bottom = s.s2)
                    .size(s.artRow + s.s1)
                    .graphicsLayer {
                        rotationZ = 10f
                        translationX = 4.dp.toPx()
                        translationY = 4.dp.toPx()
                    }
                    .clip(RoundedCornerShape(Echo.radius.r8)),
            )
        }
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = s.s3, end = if (category.imageUrl.isNotBlank()) s.artRow + s.s5 else s.s3, bottom = s.s3),
        ) {
            Text(
                category.title,
                style = Echo.type.headline,
                color = Echo.colors.onArt,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(subtitle, style = Echo.type.footnote, color = Echo.colors.onArtSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        action?.invoke(this)
    }
}

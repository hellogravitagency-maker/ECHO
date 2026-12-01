package com.spotify.clone.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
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
 * Apple-style monochrome editorial category tile: flat neutral surface with hairline border,
 * crisp `headline` title, optional framed artwork bottom-end. Shared by Search, Moods and Genres.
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
    val c = Echo.colors
    val s = Echo.spacing
    val shape = Echo.shapes.squircle(Echo.radius.r12)
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = s.space80 + s.space8)
            .clip(shape)
            .background(if (c.isDark) c.surface else c.surfaceContainer)
            .border(s.hairline, c.separator, shape)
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
                    .size(s.artRow)
                    .clip(RoundedCornerShape(Echo.radius.r8))
                    .border(s.hairline, c.separator, RoundedCornerShape(Echo.radius.r8)),
            )
        }
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(
                    start = s.s3,
                    top = if (action != null) s.s7 else s.s3,
                    end = when {
                        category.imageUrl.isNotBlank() -> s.artRow + s.s4
                        action != null -> s.minHitArea
                        else -> s.s3
                    },
                    bottom = s.s3,
                ),
        ) {
            Text(
                category.title,
                style = Echo.type.headline,
                color = c.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(subtitle, style = Echo.type.footnote, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        action?.invoke(this)
    }
}

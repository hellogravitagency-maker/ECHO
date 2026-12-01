package com.spotify.clone.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.spotify.clone.core.designsystem.Echo
import com.spotify.clone.core.designsystem.EchoButton
import com.spotify.clone.core.designsystem.EchoButtonSize
import com.spotify.clone.core.designsystem.EchoButtonStyle
import com.spotify.clone.core.designsystem.EchoGroupSection
import com.spotify.clone.core.designsystem.EchoIconButton
import com.spotify.clone.core.designsystem.EchoNavBar
import com.spotify.clone.ui.common.GlassHeaderLayout
import com.spotify.clone.ui.common.safeDrawingBottomPadding
import com.spotify.clone.ui.player.LocalMiniPlayerScrollClearance

/** Reorder and hide Home sections: one grouped list, arrows to move, a switch to show or hide. */
@Composable
fun HomeSectionsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        HomeSectionsManager.init(context)
    }

    val sections by HomeSectionsManager.sections.collectAsState()
    val c = Echo.colors
    val s = Echo.spacing

    GlassHeaderLayout(
        modifier = modifier
            .fillMaxSize()
            .background(c.bgGrouped),
        header = { headerModifier ->
            EchoNavBar(
                title = "Customize Home",
                onBack = onBack,
                progress = { 1f },
                modifier = headerModifier,
                actions = {
                    EchoButton(
                        text = "Reset",
                        onClick = { HomeSectionsManager.resetToDefault() },
                        style = EchoButtonStyle.Plain,
                        size = EchoButtonSize.Compact,
                    )
                },
            )
        },
    ) { topInset ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = topInset + s.s2,
                bottom = LocalMiniPlayerScrollClearance.current + safeDrawingBottomPadding() + s.s6
            ),
        ) {
            item(key = "sections") {
                EchoGroupSection(footer = "Move sections with the arrows. Hidden sections stay off Home.") {
                    sections.forEachIndexed { index, section ->
                        row(
                            title = section.title,
                            subtitle = section.subtitle,
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(s.s1)) {
                                    EchoIconButton(
                                        icon = Icons.Rounded.ArrowUpward,
                                        contentDescription = "Move ${section.title} up",
                                        onClick = { HomeSectionsManager.moveSection(index, index - 1) },
                                        enabled = index > 0,
                                    )
                                    EchoIconButton(
                                        icon = Icons.Rounded.ArrowDownward,
                                        contentDescription = "Move ${section.title} down",
                                        onClick = { HomeSectionsManager.moveSection(index, index + 1) },
                                        enabled = index < sections.lastIndex,
                                    )
                                    Switch(
                                        checked = section.isEnabled,
                                        onCheckedChange = { HomeSectionsManager.toggleSectionVisibility(section.id) },
                                        colors = SwitchDefaults.colors(
                                            checkedTrackColor = c.accent,
                                            checkedThumbColor = c.onAccent,
                                            checkedBorderColor = Color.Transparent,
                                            uncheckedTrackColor = if (c.isDark) c.fillPressed else c.textTertiary.copy(alpha = 0.45f),
                                            uncheckedThumbColor = Color.White,
                                            uncheckedBorderColor = Color.Transparent,
                                        ),
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

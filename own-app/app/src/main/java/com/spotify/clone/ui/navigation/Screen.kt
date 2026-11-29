package com.spotify.clone.ui.navigation

import android.net.Uri

sealed class Screen(val route: String) {
    object MainShell : Screen("main_shell")
    object Home : Screen("home")
    object Search : Screen("search")
    object Library : Screen("library")
    object Settings : Screen("settings")
    object Onboarding : Screen("onboarding")
    object PlaylistDetail : Screen("playlist/{playlistId}") {
        fun createRoute(playlistId: String): String =
            "playlist/${encodeArg(playlistId)}"
    }
    object ArtistDetail : Screen("artist/{artistName}") {
        fun createRoute(artistName: String): String =
            "artist/${encodeArg(artistName)}"
    }
    object Generate : Screen("generate")
    object HomeSections : Screen("home_sections")
    object Podcasts : Screen("podcasts")
    object PodcastShow : Screen("podcast/{showId}") {
        fun createRoute(showId: String): String =
            "podcast/${encodeArg(showId)}"
    }
    object Discover : Screen("discover")
    object Genres : Screen("genres")
    object Moods : Screen("moods")
    object Stats : Screen("stats")
    object Jam : Screen("jam")
    object Recognition : Screen("recognition")

    companion object {
        fun encodeArg(raw: String): String =
            Uri.encode(raw)
                ?.replace("/", "%2F")
                ?.replace("?", "%3F")
                ?.replace("&", "%26")
                ?.replace("#", "%23")
                .orEmpty()
    }
}

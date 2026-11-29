package com.spotify.clone.core.auto

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.spotify.clone.MainActivity
import com.spotify.clone.core.player.MusicController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android Auto [MediaLibraryService] for Echo.
 * Exposes the browsable media tree via [EchoAutoMediaLibrary] and bridges
 * Auto playback & search commands to [MusicController].
 */
class EchoAutoService : MediaLibraryService() {

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private lateinit var mediaLibrary: EchoAutoMediaLibrary
    private lateinit var musicController: MusicController
    private var mediaLibrarySession: MediaLibrarySession? = null
    private var backingPlayer: ExoPlayer? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        mediaLibrary = EchoAutoMediaLibrary(applicationContext)
        musicController = MusicController.getInstance(applicationContext)

        val exoPlayer = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                false
            )
            .build()
        backingPlayer = exoPlayer

        val forwardingPlayer = object : ForwardingPlayer(exoPlayer) {
            override fun play() {
                if (!musicController.playbackState.value.isPlaying) {
                    musicController.togglePlayPause()
                }
            }

            override fun pause() {
                if (musicController.playbackState.value.isPlaying) {
                    musicController.togglePlayPause()
                }
            }

            override fun seekToNext() {
                musicController.skipNext()
            }

            override fun seekToPrevious() {
                musicController.skipPrevious()
            }

            override fun seekTo(positionMs: Long) {
                musicController.seekTo(positionMs)
            }
        }

        val sessionIntent = PendingIntent.getActivity(
            this,
            901,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaLibrarySession = MediaLibrarySession.Builder(this, forwardingPlayer, AutoLibraryCallback())
            .setId("echo_auto_library_session")
            .setSessionActivity(sessionIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onDestroy() {
        mediaLibrarySession?.release()
        mediaLibrarySession = null
        backingPlayer?.release()
        backingPlayer = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private inner class AutoLibraryCallback : MediaLibrarySession.Callback {

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val future = SettableFuture.create<LibraryResult<MediaItem>>()
            future.set(LibraryResult.ofItem(mediaLibrary.getRootItem(), params))
            return future
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch(Dispatchers.IO) {
                val items = runCatching { mediaLibrary.getChildren(parentId) }
                    .getOrDefault(emptyList())
                future.set(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
            }
            return future
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val future = SettableFuture.create<LibraryResult<MediaItem>>()
            serviceScope.launch(Dispatchers.IO) {
                val item = runCatching { mediaLibrary.resolveItem(mediaId) }.getOrNull()
                if (item != null) {
                    future.set(LibraryResult.ofItem(item, null))
                } else {
                    future.set(LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE))
                }
            }
            return future
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            val future = SettableFuture.create<LibraryResult<Void>>()
            serviceScope.launch(Dispatchers.IO) {
                val results = runCatching { mediaLibrary.search(query) }.getOrDefault(emptyList())
                session.notifySearchResultChanged(browser, query, results.size, params)
                future.set(LibraryResult.ofVoid())
            }
            return future
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch(Dispatchers.IO) {
                val results = runCatching { mediaLibrary.search(query) }.getOrDefault(emptyList())
                future.set(LibraryResult.ofItemList(ImmutableList.copyOf(results), params))
            }
            return future
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val future = SettableFuture.create<MutableList<MediaItem>>()
            val firstId = mediaItems.firstOrNull()?.mediaId
            if (!firstId.isNullOrBlank()) {
                serviceScope.launch(Dispatchers.IO) {
                    val resolved = mediaLibrary.resolveTrackAndQueue(firstId)
                    if (resolved != null) {
                        val (track, queue) = resolved
                        serviceScope.launch(Dispatchers.Main) {
                            musicController.playTrack(track, queue)
                        }
                    }
                    future.set(mediaItems)
                }
            } else {
                future.set(mediaItems)
            }
            return future
        }
    }
}

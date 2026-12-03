package com.spotify.clone.core.auto

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.spotify.clone.MainActivity
import com.spotify.clone.core.player.MusicController
import kotlinx.coroutines.CancellationException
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
            override fun getPlaybackState(): Int {
                val st = musicController.playbackState.value
                return when {
                    st.isLoading -> Player.STATE_BUFFERING
                    st.currentTrack != null -> Player.STATE_READY
                    else -> Player.STATE_IDLE
                }
            }

            override fun isPlaying(): Boolean = musicController.playbackState.value.isPlaying

            override fun getPlayWhenReady(): Boolean = musicController.playbackState.value.isPlaying

            override fun getCurrentPosition(): Long =
                musicController.positionState.value.currentPositionMs.coerceAtLeast(0L)

            override fun getDuration(): Long =
                musicController.positionState.value.durationMs.takeIf { it > 0L }
                    ?: musicController.playbackState.value.currentTrack?.durationMs?.takeIf { it > 0L }
                    ?: C.TIME_UNSET

            override fun getMediaMetadata(): MediaMetadata {
                val track = musicController.playbackState.value.currentTrack
                    ?: return super.getMediaMetadata()
                return MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artistName)
                    .setAlbumTitle(track.albumName)
                    .apply {
                        if (track.coverArtUrl.isNotBlank()) {
                            runCatching { setArtworkUri(Uri.parse(track.coverArtUrl)) }
                        }
                    }
                    .build()
            }

            override fun getCurrentMediaItem(): MediaItem? {
                val track = musicController.playbackState.value.currentTrack ?: return null
                return MediaItem.Builder()
                    .setMediaId(track.id)
                    .setMediaMetadata(getMediaMetadata())
                    .build()
            }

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

    @OptIn(UnstableApi::class)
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
            val job = serviceScope.launch(Dispatchers.IO) {
                try {
                    val items = mediaLibrary.getChildren(parentId)
                    future.set(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
                } catch (ce: CancellationException) {
                    future.set(LibraryResult.ofError(SessionError.ERROR_SESSION_DISCONNECTED))
                    throw ce
                } catch (_: Exception) {
                    future.set(LibraryResult.ofItemList(ImmutableList.of(), params))
                }
            }
            job.invokeOnCompletion { cause ->
                if (cause != null && !future.isDone) {
                    future.set(LibraryResult.ofError(SessionError.ERROR_SESSION_DISCONNECTED))
                }
            }
            return future
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val future = SettableFuture.create<LibraryResult<MediaItem>>()
            val job = serviceScope.launch(Dispatchers.IO) {
                try {
                    val item = mediaLibrary.resolveItem(mediaId)
                    if (item != null) {
                        future.set(LibraryResult.ofItem(item, null))
                    } else {
                        future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
                    }
                } catch (ce: CancellationException) {
                    future.set(LibraryResult.ofError(SessionError.ERROR_SESSION_DISCONNECTED))
                    throw ce
                } catch (_: Exception) {
                    future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
                }
            }
            job.invokeOnCompletion { cause ->
                if (cause != null && !future.isDone) {
                    future.set(LibraryResult.ofError(SessionError.ERROR_SESSION_DISCONNECTED))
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
            val job = serviceScope.launch(Dispatchers.IO) {
                try {
                    val results = mediaLibrary.search(query)
                    session.notifySearchResultChanged(browser, query, results.size, params)
                    future.set(LibraryResult.ofVoid())
                } catch (ce: CancellationException) {
                    future.set(LibraryResult.ofError(SessionError.ERROR_SESSION_DISCONNECTED))
                    throw ce
                } catch (_: Exception) {
                    future.set(LibraryResult.ofVoid())
                }
            }
            job.invokeOnCompletion { cause ->
                if (cause != null && !future.isDone) {
                    future.set(LibraryResult.ofError(SessionError.ERROR_SESSION_DISCONNECTED))
                }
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
            val job = serviceScope.launch(Dispatchers.IO) {
                try {
                    val results = mediaLibrary.search(query)
                    future.set(LibraryResult.ofItemList(ImmutableList.copyOf(results), params))
                } catch (ce: CancellationException) {
                    future.set(LibraryResult.ofError(SessionError.ERROR_SESSION_DISCONNECTED))
                    throw ce
                } catch (_: Exception) {
                    future.set(LibraryResult.ofItemList(ImmutableList.of(), params))
                }
            }
            job.invokeOnCompletion { cause ->
                if (cause != null && !future.isDone) {
                    future.set(LibraryResult.ofError(SessionError.ERROR_SESSION_DISCONNECTED))
                }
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
                val job = serviceScope.launch(Dispatchers.IO) {
                    try {
                        val resolved = mediaLibrary.resolveTrackAndQueue(firstId)
                        if (resolved != null) {
                            val (track, queue) = resolved
                            serviceScope.launch(Dispatchers.Main) {
                                musicController.playTrack(track, queue)
                            }
                        }
                    } finally {
                        if (!future.isDone) future.set(mediaItems)
                    }
                }
                job.invokeOnCompletion {
                    if (!future.isDone) future.set(mediaItems)
                }
            } else {
                future.set(mediaItems)
            }
            return future
        }
    }
}

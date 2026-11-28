# 🔍 End-to-End Code Walkthrough: The Lifecycle of a Track in ECHO

> [!NOTE]
> This guide traces the exact code execution path across the codebase when a user taps a song to play. Open this in **Obsidian** to follow along using clickable wikilinks!

---

## The Complete Playback Lifecycle

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant UI as HomeScreen / TrackRow
    participant VM as HomeViewModel (MVI)
    participant MC as MusicController
    participant RES as FullTrackStreamResolver
    participant SVC as PlaybackService (Media3)
    participant CACHE as AudioCacheManager
    participant LYR as LyricsRepository
    participant WID as EchoWidgetManager

    User->>UI: Taps track row
    UI->>VM: dispatch(HomeUiEvent.PlayTrack(track))
    VM->>MC: playTrack(track, queue)
    MC->>RES: needsResolution(track)?
    opt Needs Full Stream
        RES-->>MC: Returns 320kbps stream URL + Cover Art
    end
    MC->>SVC: MediaController.setMediaItem() & play()
    SVC->>CACHE: Fetch via CacheDataSource (128KB chunks)
    SVC-->>MC: onPlaybackStateChanged(STATE_READY, isPlaying=true)
    par Lyrics Sync
        MC->>LYR: getCachedLyrics(track) / fetchLyrics()
        LYR-->>UI: Real-time synced lines (ms accuracy)
    and Widget & Notification
        MC->>WID: updateWidgets(context, state)
        SVC-->>User: Lock-screen MediaStyle Notification
    end
```

---

## 1. UI Layer: Event Dispatch (Jetpack Compose)
In [`TrackRowItem.kt`](file:///P:/Reverse%20engineering%20applications/Spotify/own-app/app/src/main/java/com/spotify/clone/ui/components/TrackRowItem.kt), clicking a track executes the callback:

```kotlin
TrackRowItem(
    track = track,
    isPlaying = isCurrentlyPlaying,
    onClick = { viewModel.dispatch(HomeUiEvent.PlayTrack(track)) }
)
```

In [`HomeViewModel.kt`](file:///P:/Reverse%20engineering%20applications/Spotify/own-app/app/src/main/java/com/spotify/clone/ui/home/HomeViewModel.kt), the MVI state machine handles the intent:

```kotlin
override fun handleEvent(event: HomeUiEvent) {
    when (event) {
        is HomeUiEvent.PlayTrack -> {
            musicController.playTrack(event.track, currentFeedTracks)
        }
        // ...
    }
}
```

---

## 2. Audio Controller & Resolution Pipeline
In [`MusicController.kt`](file:///P:/Reverse%20engineering%20applications/Spotify/own-app/app/src/main/java/com/spotify/clone/core/player/MusicController.kt):

1. **Pre-Flight Check**: Checks if the track requires full stream resolution (e.g. truncated preview or encrypted Saavn link).
2. **Resolution**: Delegates to [`FullTrackStreamResolver.kt`](file:///P:/Reverse%20engineering%20applications/Spotify/own-app/app/src/main/java/com/spotify/clone/core/data/FullTrackStreamResolver.kt):
   - Computes candidate search queries (handling movie titles like `[From "Pushpa 2"]`).
   - Obtains high-bitrate studio audio streams (320kbps / 160kbps).
3. **Queue Lookahead**: Automatically triggers async background pre-resolution for the *next 2 upcoming tracks* in the queue so gapless transitions occur instantaneously.

---

## 3. Playback Engine: AndroidX Media3 Service
In [`PlaybackService.kt`](file:///P:/Reverse%20engineering%20applications/Spotify/own-app/app/src/main/java/com/spotify/clone/core/player/PlaybackService.kt):

- Builds an AndroidX `MediaItem` with metadata (title, artist, artwork URI).
- Configures ExoPlayer with [`AudioCacheManager.kt`](file:///P:/Reverse%20engineering%20applications/Spotify/own-app/app/src/main/java/com/spotify/clone/core/player/AudioCacheManager.kt).
- Intercepts incoming network chunks and stores them into the 250MB LRU disk cache (`SimpleCache`).
- Obtains **Audio Focus** (`AUDIOFOCUS_GAIN`) and registers `BecomingNoisyReceiver` (auto-pausing if headphones are unplugged).

---

## 4. Lyrics Synchronization Engine
In [`LyricsRepository.kt`](file:///P:/Reverse%20engineering%20applications/Spotify/own-app/app/src/main/java/com/spotify/clone/core/lyrics/LyricsRepository.kt):

- Evaluates the track against verified studio sync catalogues ([`LyricsCatalog.kt`](file:///P:/Reverse%20engineering%20applications/Spotify/own-app/app/src/main/java/com/spotify/clone/core/lyrics/LyricsCatalog.kt)).
- If un-curated, queries remote LRCLIB endpoints and parses timestamp tokens `[mm:ss.xx]`.
- Emits real-time active lyric lines matched to ExoPlayer's millisecond playback clock.

---

## 5. System Broadcasts & Home Screen Widgets
In [`EchoWidgetManager.kt`](file:///P:/Reverse%20engineering%20applications/Spotify/own-app/app/src/main/java/com/spotify/clone/widget/EchoWidgetManager.kt):

- Whenever playback state changes (Play, Pause, Skip, Track Change), a broadcast intent is dispatched to `AppWidgetManager`.
- The **Compact 3x1** and **Expanded 4x2** widgets update their remote views with track artwork and active play/pause icons without waking the full app UI.

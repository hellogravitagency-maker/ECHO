# ADR 001: Unified Playback Pipeline with AndroidX Media3

- **Status**: Accepted
- **Deciders**: Audio Architecture Team
- **Date**: 2026-11-03
- **Tags**: `#architecture` `#android` `#media3` `#exoplayer`

---

## 1. Context & Problem Statement
Spotify's reverse engineered architecture revealed an integrated playback subsystem using `androidx.media3.session.MediaLibraryService` combined with Android 14/15 foreground service policies. A naive implementation using Android's legacy `MediaPlayer` fails in modern Android environments due to:
1. Strict Android 14/15 foreground service execution limits (`type=mediaPlayback`).
2. Lock-screen and notification controls desynchronizing from background playback state.
3. Inability to seamlessly handle audio focus changes (phone calls, navigation alerts, headphone disconnects).
4. Lack of transparent chunked offline caching.

## 2. Decision
Reconstruct the playback engine using **AndroidX Media3 1.4.1** unified under:
- **`PlaybackService.kt`**: Subclasses `MediaSessionService` with foreground notification synchronization.
- **`MusicController.kt`**: Client-side singleton coordinating `MediaController` commands with coroutines.
- **`AudioCacheManager.kt`**: `SimpleCache` with a 250MB LRU disk quota.

## 3. Consequences

### Positive
- **Lifecycle Resilience**: Playback continues smoothly in background without getting killed by Android 14/15 OS restrictions.
- **Hardware Integration**: Full lock-screen MediaStyle notifications with synchronized seekbars and artwork out-of-the-box.
- **Widget Integration**: Real-time broadcast sync to 3x1 and 4x2 Home Screen App Widgets (`EchoWidgetManager`).
- **Zero-Bandwidth Replays**: Streamed frames are buffered locally in 128KB chunks; repeated plays consume 0 KB of mobile data.

### Negative
- Requires `UnstableApi` opt-in for `SimpleCache` and `LeastRecentlyUsedCacheEvictor`.
- Minimum SDK floor set to API 26 (Android 8.0 Oreo) for strict foreground service compliance.

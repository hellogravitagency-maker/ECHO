# ADR 004: Multi-Tier Studio Stream Resolution & Fallback Architecture

- **Status**: Accepted
- **Deciders**: Audio Engineering Team
- **Date**: 2026-11-03
- **Tags**: `#audio` `#streaming` `#caching` `#cdn`

---

## 1. Context & Problem Statement
Music streaming applications frequently face broken tracks, truncated 30-second promotional previews (common in iTunes/Apple previews), missing artwork, or region-restricted media streams. A high-fidelity player requires guaranteed full-length studio audio streams (160kbps / 320kbps) with matching metadata.

## 2. Decision
Implement [`FullTrackStreamResolver.kt`](file:///P:/Reverse%20engineering%20applications/Spotify/own-app/app/src/main/java/com/spotify/clone/core/data/FullTrackStreamResolver.kt) with an intelligent candidate generation and multi-tier resolution cascade:

1. **In-Memory Cache Check**: Checks `ConcurrentHashMap<String, String>` mapping normalized `title_artist_album` keys.
2. **Encrypted Media Search**: Queries high-bitrate streaming endpoints, scoring candidates based on title overlap, album context, and movie soundtrack identification (e.g. `[From "Devara"]`).
3. **Decentralized Fallback**: If commercial catalogs fail, resolves streams via the decentralized **Audius** protocol (`api.audius.co`).
4. **Transparent Chunk Caching**: Resolved streams flow into [`AudioCacheManager.kt`](file:///P:/Reverse%20engineering%20applications/Spotify/own-app/app/src/main/java/com/spotify/clone/core/player/AudioCacheManager.kt) where they are segmented into 128KB chunks on disk.

## 3. Consequences
- **Reliability**: Eliminates 30-second preview cutoffs and broken audio URLs.
- **Offline Readiness**: Once a song is played, it is immediately available offline from the disk cache.
- **High Bitrate**: Dynamically requests 320kbps streams with automatic 160kbps fallback for bandwidth-constrained connections.

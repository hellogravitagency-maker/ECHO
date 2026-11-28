# ADR 002: Mobius-Inspired Unidirectional Data Flow (MVI) vs Traditional MVVM

- **Status**: Accepted
- **Deciders**: Mobile Architecture Team
- **Date**: 2026-11-03
- **Tags**: `#architecture` `#mvi` `#mobius` `#state-management`

---

## 1. Context & Problem Statement
In Spotify's multi-DEX reverse engineering audit (`reports/DATA_FLOW_ANALYSIS.md`), the core UI state was found to be orchestrated by **Spotify Mobius** (`com.spotify.mobius`). 
In complex music player applications with multiple asynchronous inputs (network streaming, audio buffer state, lyric timing tickers, user scrubbing, audio focus interruptions), standard two-way data binding or fragmented MVVM mutable states frequently suffer from:
- State race conditions (e.g., player state showing "playing" while UI scrub bar resets).
- Side-effect duplication (e.g., triggering duplicate network fetches on screen rotation).
- Hard-to-reproduce edge case bugs.

## 2. Decision
Implement an authoritative **Model-View-Intent (MVI)** base architecture in [`MviViewModel.kt`](file:///P:/Reverse%20engineering%20applications/Spotify/own-app/app/src/main/java/com/spotify/clone/core/mvi/MviViewModel.kt):
- **`UiState` (Model)**: Single immutable data class representing the complete screen state.
- **`UiEvent` (Intent)**: Immutable user interactions or async callbacks (`PlayClicked`, `TrackChanged`, `SeekTo`).
- **`UiEffect` (Side Effect)**: One-off non-persisted events handled via buffered Kotlin Channels (navigation, snackbar prompts, system dialogs).

## 3. Comparison Matrix

| Metric | Traditional Android MVVM | ECHO Mobius-Inspired MVI |
| :--- | :--- | :--- |
| **State Cohesion** | Fragmented across multiple `LiveData`/`StateFlow` | Single immutable `UiState` snapshot |
| **Side Effects** | Often triggered directly in ViewModel functions | Decoupled via `UiEffect` Channels |
| **Reproducibility** | Difficult to mock full asynchronous state | Pure state transitions: `(State, Event) -> State` |
| **Jetpack Compose Alignment** | Requires multiple `.collectAsState()` bindings | Single `val state by viewModel.uiState.collectAsState()` |

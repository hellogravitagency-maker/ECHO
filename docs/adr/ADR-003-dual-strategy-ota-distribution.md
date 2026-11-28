# ADR 003: Dual-Strategy Zero-Cost Over-the-Air (OTA) Updates

- **Status**: Accepted
- **Deciders**: DevOps & Deployment Team
- **Date**: 2026-11-03
- **Tags**: `#devops` `#distribution` `#ota` `#ci-cd`

---

## 1. Context & Problem Statement
Distributing APK updates to mobile users typically requires either:
1. Publishing through the Google Play Console (subject to 24–72 hour review delays and strict policy gates).
2. Running a dedicated custom update backend server (incurring recurring hosting costs and maintenance overhead).

We required an instant, zero-cost, automated deployment pipeline that updates user devices silently and reliably.

## 2. Decision
Implement a dual-strategy update engine in [`AppUpdateManager.kt`](file:///P:/Reverse%20engineering%20applications/Spotify/own-app/app/src/main/java/com/spotify/clone/core/update/AppUpdateManager.kt) backed by GitHub Actions and Raw CDN:

```mermaid
flowchart TD
    A["ECHO Client Launches"] --> B{"Primary Check: GitHub Raw CDN"}
    B -->|"HTTP 200 (version.json)"| C["Compare versionCode"]
    B -->|"Network / CDN Failure"| D{"Fallback: GitHub Releases REST API"}
    D -->|"HTTP 200 (/releases/latest)"| C
    C -->|Newer Version Available| E["Download APK to App Cache"]
    E --> F["Trigger Android FileProvider Native Installer"]
    C -->|Up to Date| G["Continue Normal Playback"]
```

1. **Primary Check (Raw CDN)**: Reads `version.json` from `https://raw.githubusercontent.com/.../main/version.json`. This bypasses GitHub API rate limits (60 req/hr unauthenticated) completely.
2. **Fallback Check (REST API)**: If CDN is blocked or stale, queries `api.github.com/repos/.../releases/latest`.
3. **Automated Publishing**: [`push-update.ps1`](file:///P:/Reverse%20engineering%20applications/Spotify/push-update.ps1) bumps the Gradle version, commits, tags, and pushes to trigger `.github/workflows/android-release.yml`.

## 3. Consequences
- **0$ Infrastructure Cost**: Zero cloud servers or databases required.
- **Instant Rollouts**: Pushing a tag makes the update live for all clients worldwide within ~3 minutes.
- **User Safety**: `version.json` specifies `mandatory: true/false`, giving developers control over critical security patches vs optional feature drops.

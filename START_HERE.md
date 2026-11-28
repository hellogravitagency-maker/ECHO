# 🧭 Welcome to Obsidian — ECHO / Spotify Project Tour

> [!TIP] **How to Read This Note**
> You are viewing this file inside **Obsidian**. All bracketed text like `[[README]]` are **live wikilinks**. You can `Ctrl + Click` (or simply click in Reading mode) to jump directly into that architecture report or file!

---

## 🗺️ Visual Architecture Canvas

We have created an interactive visual board for you right inside this vault:
👉 **Double-click to open:** `[[Architecture_Overview.canvas]]`

Here is a quick snapshot of the reconstructed UI:
![[echo_android_nowplaying.png|280]]

---

## ⚡ Master Index: Architecture & Engineering Reports

Use this interactive index to navigate all the research, reverse engineering audits, and implementation metrics in this repository:

| Module / Document | Purpose & Key Findings | Tags |
| :--- | :--- | :--- |
| **[[START_HERE]]** | Living vault master hub and interactive tour | `#hub` `#index` |
| **[[ECHO_V2_FULL_ARCHITECTURAL_ADVANCEMENT_REPORT]]** | Comprehensive record of LastWave architecture port & audiophile research (AutoEQ, WavySeekBar, Music Haptics, Smart Radio) | `#master` `#audiophile` `#v2` |
| **[[ECHO_V2_ARCHITECTURE_UPGRADE_REPORT]]** | Initial v2.0 upgrade record implementing LastWave-Native Liquid Glass & audiophile architecture | `#upgrade` `#v2` `#lastwave` |
| **[[LASTWAVE_REVERSE_ENGINEERING_AUDIT]]** | REA binary & static audit of LastWave-Native v5.2.0 (9,229 classes) vs ECHO | `#rea` `#reverse-engineering` `#audit` |
| **[[CODE_WALKTHROUGH]]** | Step-by-step trace of the complete playback lifecycle from UI to ExoPlayer | `#code` `#walkthrough` |
| **[[README]]** | Reconstructed **ECHO** music player, tech stack, and build overview | `#android` `#compose` |
| **[[ANDROID_ARCHITECTURE_REPORT]]** | Comprehensive audit of official Spotify split APK, R8 multi-DEX obfuscation, and components | `#reverse-engineering` `#audit` |
| **[[DATA_FLOW_REPORT]]** | Unidirectional data flow, Mobius MVI state loop, and RxJava side-effect handling | `#mvi` `#dataflow` |
| **[[SCREEN_NAVIGATION_REPORT]]** | Reverse-engineered screen hierarchy and UI navigation topology | `#ui` `#screens` |
| **[[ECHO_PERFORMANCE_AND_RELIABILITY_REPORT]]** | Memory benchmarks, 250MB LRU disk cache metrics, and audio focus recovery | `#performance` `#cache` |
| **[[FREE_HOSTING_AND_LIVE_UPDATES_GUIDE]]** | Dual-strategy over-the-air update pipeline using GitHub raw CDN + API fallback | `#devops` `#ota` |
| **[[PLAYSTORE_DEPLOYMENT_METRICS]]** | Play Store compliance, Android 15 foreground services, and R8 shrinking metrics | `#playstore` `#r8` |

### 📐 Architecture Decision Records (ADRs)

| ADR Document | Architectural Decision & Rationale | Tags |
| :--- | :--- | :--- |
| **[[ADR-001-media3-unified-playback]]** | Unified playback engine using AndroidX Media3 `MediaSessionService` | `#media3` `#audio` |
| **[[ADR-002-mobius-mvi-vs-mvvm]]** | Mobius-inspired unidirectional state machine vs traditional MVVM | `#mvi` `#mobius` |
| **[[ADR-003-dual-strategy-ota-distribution]]** | Zero-cost live updates via GitHub raw CDN + REST fallback | `#devops` `#ota` |
| **[[ADR-004-stream-resolution-and-caching]]** | Multi-tier studio audio stream resolution and 250MB chunk caching | `#streaming` `#cache` |

---

## 🎓 Hands-On Guide: How Obsidian Works (Using This Project)

### 1. 🕸️ Interactive Knowledge Graph (`Ctrl + G`)
- **Press `Ctrl + G`** (or click the network graph icon on the left ribbon).
- You will see an interactive 2D graph of your notes.
- Hover over **[[ANDROID_ARCHITECTURE_REPORT]]** or **[[README]]** to see their connected notes.
- This reveals how your reverse engineering findings connect to your implemented codebase.

### 2. ⚡ The Quick Switcher (`Ctrl + O`)
- **Press `Ctrl + O`**.
- Type `DATA` or `PERF` and press **Enter**.
- You can jump to any file, report, or image across the entire project in milliseconds without clicking through folder trees.

### 3. 🛠️ Command Palette (`Ctrl + P`)
- **Press `Ctrl + P`**.
- This is your command center. Try typing:
  - `Toggle reading view` (to switch between markdown editing and rendered preview).
  - `Split right` (to view two reports side-by-side).
  - `Open graph view`.

### 4. 🔀 Split Panes for Cross-Referencing
- Hold **`Ctrl`** and **click on `[[DATA_FLOW_REPORT]]`**.
- Obsidian opens the report in a new tab next to your current note, letting you compare implementation specs with reverse-engineered schemas simultaneously.

### 5. 🔍 Backlinks Panel (Right Sidebar)
- Look at the top right of your Obsidian window and click the **Expand Right Sidebar** icon.
- Select the **Backlinks** tab (two overlapping arrows).
- It will instantly show every note in the vault that references or links to the currently open file!

---

## 📋 Interactive Task Tracker

You can check off and add tasks directly:

- [x] Register `Spotify` project as an Obsidian vault
- [x] Configure ignore filters for `node_modules/` and `.git/`
- [x] Create interactive architecture canvas (`[[Architecture_Overview.canvas]]`)
- [ ] Explore the graph view (`Ctrl + G`)
- [ ] Review [[ECHO_PERFORMANCE_AND_RELIABILITY_REPORT]]
- [ ] Draft next development milestone notes

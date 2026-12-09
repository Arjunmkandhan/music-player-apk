# Shared Agent Coordination Board (`SHARED.md`)

> **Purpose:** Central synchronization file for concurrent AI coding agents (**Antigravity**, **Codex**, **Claude Code**) working simultaneously on `MusicPlayer2`.
> **Mandatory Rule:** Every agent MUST read this file before modifying any source file, claim a module/file lock before writing code, and update its status + handoff log upon finishing.

---

## 1. Multi-Agent Operating Protocol

1. **Check Locks First:** Never edit a file listed as `LOCKED` by another agent in Section 2.
2. **Claim Before Coding:** Before creating or editing files, add/update your row in **Section 2 (Active Module Locks)** with your agent name, target files, and timestamp.
3. **Respect Frozen Contracts:** Do not rename or alter signatures in **Section 3 (Frozen Interface Contracts)** without posting a `[BREAKING CHANGE]` notice in Section 4 and verifying no active agent is mid-implementation against that contract.
4. **Build Verification:** Before releasing a lock, verify your changes compile cleanly (`./gradlew compileDebugKotlin` or Android Studio build check) and record any new dependencies or edge cases in **Section 4**.
5. **Release Locks:** Change status from `LOCKED` to `DONE` once finished.

---

## 2. Active Module Locks

| Module / Package | Assigned Agent | Status | Locked File Paths | Last Updated |
| :--- | :--- | :--- | :--- | :--- |
| CONTEXT-01 memory, maps, documentation and comment-only changes | ChatGPT GPT-6.2 | `LOCKED` | Markdown and mapping tools; Kotlin comments only outside conflicting active locks | 2026-12-09 |
| QUALITY-01 mini-player and CI quality | ChatGPT GPT-6.2 | `IMPLEMENTED — VERIFICATION PENDING` | `ui/components/MiniPlayerBar.kt`, `res/values/strings.xml`, `.github/workflows/android-ci.yml`, `.editorconfig`, quality docs and tests | 2026-12-09 |
| LIB-01..LIB-09 ordinary library/playlist/player UX (Issue #20) | GPT-6 | `IMPLEMENTED — hosted CI passed on prior workflow commit; user-run local/device verification pending` | `app/src/main/java/com/example/musicplayer/ui/playlists/PlaylistDetailScreen.kt`, `app/src/main/java/com/example/musicplayer/ui/videos/VideosScreen.kt`, ui/songs, ui/playlists, ui/history, FastScroller, navigation, More, player, data/local, focused tests, app/schemas/**/3.json | 2026-12-03 |
| CI-01 comprehensive Android verification | GPT-6 | `DONE — hosted scope passed in runs #407/#408; emulator/device execution remains local and user-owned` | `.github/workflows/android-ci.yml`, `VideosScreen.kt`, `TASKS.md`, `SHARED.md`, `LOGS.md`, `CHANGELOG_AGENT.md` | 2026-12-03 |
| `gradle/` & `AndroidManifest.xml` | Setup / Human | `DONE` | `gradle/libs.versions.toml`, `app/build.gradle.kts`, `AndroidManifest.xml` | 2026-11-21 |
| Build compatibility setting | Codex | `DONE` | `gradle.properties`, `gradle/libs.versions.toml` | 2026-11-29 |
| Android storage permissions | Codex | `DONE` | `app/src/main/AndroidManifest.xml` (T-02) | 2026-11-29 |
| `data/local/` (Room + Scanner) | Codex | `DONE` | `data/local/StorageScanner.kt`, `data/local/MediaLibraryRepository.kt`, `data/local/dao/MediaDao.kt` (T-02) | 2026-11-29 |
| Media playback manifest | Codex | `DONE` | `app/src/main/AndroidManifest.xml` (T-03) | 2026-11-29 |
| `player/` (Media3 Service) | Codex | `DONE` | `player/**` (T-03) | 2026-11-29 |
| `data/youtube/` (NewPipe) | Antigravity (Gemini) | `DONE` | `data/youtube/**` (T-04) | 2026-11-30 |
| `download/` (Worker + Muxer) | Antigravity (Gemini) | `DONE` | `download/DownloadRepository.kt` (retry/delete) | 2026-11-30 |
| Multi-format retry resilience | Copilot CLI | `DONE` | `download/DownloadRepository.kt`, `download/DownloadRetrySelector.kt`, `ui/youtube/YouTubeViewModel.kt`, `ui/youtube/YouTubeScreen.kt`, retry tests | 2026-11-30 |
| App launcher branding | Copilot CLI | `DONE` | `app/src/main/AndroidManifest.xml`, `app/src/main/res/drawable-nodpi/app_logo_art.png`, launcher icon resources | 2026-11-30 |
| `ui/songs/` & `ui/playlists/` | Antigravity (Gemini) | `DONE` | `ui/songs/**`, `ui/playlists/**` (T-07, T-08) | 2026-11-30 |
| `ui/youtube/` & `ui/components/` | Antigravity (Gemini) | `DONE` | `ui/youtube/DownloadsTab.kt`, `YouTubeViewModel.kt`, `YouTubeScreen.kt` | 2026-11-30 |
| `ui/navigation/` & `MainActivity.kt` | Antigravity (Gemini) | `DONE` | `ui/navigation/**`, `MainActivity.kt`, `MusicPlayerApplication.kt` (T-10) | 2026-11-30 |
| `player/PlayerController.kt` (Queue/Pos helpers) | Antigravity (Gemini) | `DONE` | `player/PlayerController.kt` | 2026-11-30 |
| Feature roadmap documentation (P-01) | GPT-6 | `DONE` | `TASKS.md`, `CONTEXT.md`, `ARCHITECTURE.md`, `AGENT_PROTOCOL.md`, `SHARED.md`, `LOGS.md` | 2026-11-30 |
| T-14 Navigation + More hub | GPT-6 | `DONE` | `ui/navigation/AppNavGraph.kt`, `ui/more/MoreScreen.kt` | 2026-11-30 |
| T-15 Browse folder extraction | GPT-6 | `DONE` | `ui/songs/SongsScreen.kt`, `ui/songs/SongsViewModel.kt`, new `ui/browse/BrowseScreen.kt`, `ui/navigation/AppNavGraph.kt` | 2026-11-30 |
| T-16 Videos library | GPT-6 | `DONE` | new `ui/videos/VideosViewModel.kt`, new `ui/videos/VideosScreen.kt`, `MainActivity.kt`, `ui/navigation/AppNavGraph.kt` | 2026-11-30 |
| `ui/settings/`, `ui/about/`, `ui/navigation/`, `MainActivity.kt`, `player/PlayerController.kt` (T-17 Settings/About) | GPT-6 | `DONE` | Settings screens and settings behavior wiring | 2026-11-30 |
| `ui/songs/`, `ui/videos/`, `ui/browse/`, `ui/playlists/`, `ui/youtube/`, `data/local/`, `download/` (T-18 Pull-to-refresh) | GPT-6 | `DONE` | Native refresh gestures, refresh actions, duplicate-scan guard; user verified build and device behavior | 2026-11-30 |
| `ui/songs/`, focused unit tests, and regression docs (T-19 acceptance verification) | GPT-6 | `DONE` | Audio-only Songs projection, regression tests; user confirmed build and device acceptance | 2026-11-30 |
| `ui/theme/`, `ui/components/`, `ui/songs/`, `ui/playlists/`, `ui/youtube/` (Spotify dark UI refresh) | GPT-6 | `RELEASED` | T-13 changes reviewed and included in user-confirmed working build | 2026-11-30 |
| BATCH-06/07 durable jobs + batch worker | GPT-6 | `IMPLEMENTED — instrumentation pending` | `download/BatchJobRepository.kt`, `download/PlaylistBatchWorker.kt`, `download/NativeMediaMuxer.kt`, `data/youtube/YouTubeRepository.kt`, `data/local/dao/BatchJobDao.kt`, `DynamicPlaylistDao.kt`, `MusicPlayerApplication.kt`, BATCH-06/07 tests and feature docs | 2026-12-01 |
| BATCH-08 single-song link import UI | GPT-6 | IMPLEMENTED — build/device verification pending | `ui/more/MoreScreen.kt`, `ui/navigation/AppNavGraph.kt`, new `ui/linkimport/**`, new `data/source/SpotifyTrackMetadata*`, focused tests, `MainActivity.kt` | 2026-12-01 |
| BATCH-11 Dynamic Sync reconciliation | GPT-6 | IMPLEMENTED — lock released; local build/test validation pending; CI skipped | `download/BatchJobRepository.kt`, new `download/DynamicPlaylistSyncRepository.kt`, `ui/dynamicplaylists/DynamicPlaylistViewModel.kt`, `ui/dynamicplaylists/DynamicPlaylistsScreen.kt`, `app/src/androidTest/java/com/example/musicplayer/download/DynamicPlaylistSyncReconciliationTest.kt`, `SHARED.md`, `TASKS.md`, `LOGS.md`, `BATCH_DYNAMIC_PLAYLIST_TASKS.md` | 2026-12-01 |
| BATCH-12/13 archive purge + folder integrity recovery | GPT-6 | IMPLEMENTED — lock released; local build/test validation pending | `data/local/dao/DynamicPlaylistDao.kt`, `data/local/dao/MediaDao.kt`, `data/local/dao/BatchJobDao.kt`, `download/DynamicPlaylistArchiveRepository.kt`, `download/DynamicPlaylistIntegrityRepository.kt`, `data/local/MediaLibraryRepository.kt`, `data/local/StorageScanner.kt`, `MainActivity.kt`, `ui/dynamicplaylists/DynamicPlaylistViewModel.kt`, `ui/dynamicplaylists/DynamicPlaylistsScreen.kt`, focused tests, `SHARED.md`, `TASKS.md`, `LOGS.md`, `BATCH_DYNAMIC_PLAYLIST_TASKS.md` | 2026-12-02 |
| BATCH-10 ORDERED/CUSTOM playback semantics | GPT-6 | IMPLEMENTED — lock released; local test/debug assemble pending | `data/local/dao/DynamicPlaylistDao.kt`, `ui/dynamicplaylists/DynamicPlaylistViewModel.kt`, `ui/dynamicplaylists/DynamicPlaylistsScreen.kt`, `ui/dynamicplaylists/DynamicPlaylistOrdering.kt`, `ui/navigation/AppNavGraph.kt`, `player/PlayerController.kt`, focused ordering tests, `SHARED.md`, `TASKS.md`, `LOGS.md` | 2026-12-01 |
| BATCH-09 UI acceptance-test hardening | GPT-6 | `IMPLEMENTED — lock released; connected instrumentation pending` | `app/src/androidTest/java/com/example/musicplayer/ui/dynamicplaylists/**`, `SHARED.md`, `TASKS.md`, `LOGS.md` | 2026-12-01 |
| BATCH-04..07 validation and regression hardening | GPT-6 | `IMPLEMENTED — CI verify passed; instrumentation pending` | `gradle/libs.versions.toml`, `.github/workflows/android-ci.yml`, `data/local/AppDatabase.kt`, migration/DAO instrumentation tests, `download/BatchJobRepository.kt`, `download/PlaylistBatchWorker.kt`, related batch tests and docs | 2026-12-01 |
| V2.1.0 navigation + 100-track import cap | GPT-6 | IMPLEMENTED — lock released; local build/test/device validation pending | `data/source/PlaylistSourceParser.kt`, `ui/dynamicplaylists/DynamicPlaylistViewModel.kt`, `ui/dynamicplaylists/DynamicPlaylistsScreen.kt`, `ui/navigation/AppNavGraph.kt`, `ui/more/MoreScreen.kt`, `ui/youtube/YouTubeScreen.kt`, `ui/youtube/YouTubeViewModel.kt`, new downloads screens, `app/build.gradle.kts`, focused tests, `TASKS.md`, `LOGS.md` | 2026-12-02 |
| Batch runtime I/O audit | GPT-6 | DONE — filesystem/provider work moved off main thread; local build/device verification pending | `download/BatchJobRepository.kt`, `download/DynamicPlaylistArchiveRepository.kt`, `download/DynamicPlaylistIntegrityRepository.kt`, `download/DynamicPlaylistSyncRepository.kt`, `ui/dynamicplaylists/DynamicPlaylistViewModel.kt` | 2026-12-02 |

---

## 3. Frozen Interface Contracts (Shared Across Agents)

> Agents building UI (`ui/*`) and background services (`player/*`, `download/*`) must code against these exact domain signatures so parallel branches merge cleanly.

```kotlin
package com.example.musicplayer.data.local.entity

enum class MediaType { AUDIO, VIDEO }

data class MediaItemModel(
    val id: Long,
    val filePath: String,
    val folderPath: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val mediaType: MediaType,
    val isYouTubeDownload: Boolean = false
)

data class PlaylistModel(
    val playlistId: Long,
    val name: String,
    val trackCount: Int,
    val createdAt: Long
)
```

```kotlin
package com.example.musicplayer.data.youtube

enum class StreamKind { MUXED_VIDEO, VIDEO_ONLY, AUDIO_ONLY }

data class YouTubeVideoItem(
    val videoId: String,
    val url: String,
    val title: String,
    val uploaderName: String,
    val durationSec: Long,
    val viewCount: Long,
    val thumbnailUrl: String
)

data class YouTubeStreamOption(
    val id: String,
    val kind: StreamKind,
    val label: String,          // e.g., "2160p (4K) MP4", "1080p MP4", "M4A 128 kbps"
    val resolution: String?,    // e.g., "2160p", "1080p", null for audio
    val bitrateKbps: Int,
    val extension: String,      // "mp4", "m4a", "webm", "opus"
    val sizeBytes: Long,
    val streamUrl: String,
    val pairedAudioUrl: String? // Non-null for adaptive >=720p video streams needing muxing
)
```

---

### Phase 9 feature coordination

| Module / Package | Assigned Agent | Status | Locked File Paths | Last Updated |
| :--- | :--- | :--- | :--- | :--- |
| Batch & Dynamic Playlist baseline (BATCH-00) | GPT-6 | DONE | `BATCH_ARCHITECTURE.md`, `BATCH_DYNAMIC_PLAYLIST_TASKS.md`, `TASKS.md`, `LOGS.md` | 2026-12-01 |

| BATCH-01 URL classification | GPT-6 | DONE | `app/src/main/java/com/example/musicplayer/data/source/SourceUrlClassifier.kt`, `app/src/test/java/com/example/musicplayer/data/source/SourceUrlClassifierTest.kt` | 2026-12-01 |

| BATCH-02 playlist manifest adapters | GPT-6 | DONE | `PlaylistSourceParser.kt`, `SpotifyEmbedPlaylistParser.kt`, `NewPipePlaylistParser.kt`, Spotify/NewPipe parser tests, Gson dependency declaration | 2026-12-01 |
| BATCH-03 YouTube candidate matcher | GPT-6 | DONE | `YouTubeTrackMatcher.kt`, `YouTubeTrackMatcherTest.kt` | 2026-12-01 |
| BATCH-04 Room v1→v2 migration and batch persistence schema | GPT-6 | DONE (local validation pending) | `AppDatabase.kt`, `Converters.kt`, dynamic playlist/job entities and DAOs, migration instrumentation tests, Room schema v2, Android CI instrumentation step | 2026-12-01 |
| BATCH-05 atomic playlist publisher and media registration | GPT-6 | DONE (local validation pending) | `download/DownloadFilePublisher.kt`, publisher tests, `data/local/MediaDao.kt`, `MediaLibraryRepository.kt`, `StorageScanner.kt`, `BatchMediaRegistrationRepository.kt`, batch DAO mapping methods, registration instrumentation tests | 2026-12-01 |
| BATCH-06 durable job repository/state machine | GPT-6 | IMPLEMENTED (local validation pending) | `download/BatchJobRepository.kt`, `data/local/dao/BatchJobDao.kt`, `DynamicPlaylistDao.kt`, `BatchJobDaoStateTest.kt`, `MusicPlayerApplication.kt` | 2026-12-01 |
| BATCH-07 bounded playlist worker | GPT-6 | IMPLEMENTED (local validation pending) | `download/PlaylistBatchWorker.kt`, `download/NativeMediaMuxer.kt`, batch worker state/recovery tests | 2026-12-01 |

BATCH-01 is complete and verified by Android CI run #49. BATCH-02 is complete and verified by Android CI run #75 (57 unit tests passed, lint 0 errors, debug/release assembly passed); issue #6 is closed and its locks are released. BATCH-03 is complete and verified by Android CI run #86 (72 unit tests passed, lint 0 errors, debug/release assembly passed); issue #7 is closed and its locks are released. Existing `data/youtube/YouTubeRepository.kt` and `YouTubeModels.kt` were kept read-only; the matcher reuses the existing search API and does not change browsing or single-download behavior.

BATCH-04 implementation is complete: Room v1→v2 migration, dynamic playlist/occurrence/job/item schema and DAOs, populated-v1 migration test, DAO instrumentation tests and schema v2 are committed. The user explicitly requested skipping another CI run and will perform local build/device verification; therefore the implementation lock is released with local validation pending, not marked CI-verified.

BATCH-05 implementation is complete: safe target-folder resolution, portable filenames, deterministic source-identity publishing, expected-length/extension checks, atomic Room media registration and focused publisher/registration tests are committed. Existing single-download destinations and defaults remain unchanged. The user will perform local build/device verification; no CI result is claimed.

## 4. Agent Communication & Handoff Log

*(Append new entries at the bottom using format: `[YYYY-MM-DD HH:MM] [AGENT_NAME] [MODULE] - Message`)*

* **[2026-11-30] [GPT-6] [P-01 / FEATURE PLAN]** - Inspected the current app baseline and the shared `agent-skills` repository. Added the six-destination navigation target, screen responsibilities, refresh ownership, acceptance criteria, and T-14..T-19 phase tickets. Documented concise shared-agent rules. No app source code changed; next task is T-14 (six-destination navigation and More hub).
* **[2026-11-30] [GPT-6] [T-14 / NAVIGATION]** - Added the six requested bottom destinations, a More hub with Settings/About links, and temporary Videos/Browse/Settings/About shells so every new route is navigable while later tickets remain unimplemented. Preserved Songs, Playlists, playlist-detail routing, YouTube, MiniPlayerBar, and FullPlayerSheet wiring. Source review only; build verification is pending. Keep the T-14 lock until a local Gradle build is run.
* **[2026-11-30] [GPT-6] [T-15 / BROWSE]** - Moved folder browsing out of Songs into a dedicated BrowseScreen, reusing the existing SongsViewModel media Flow, search, sort, refresh, folder selection, track list, playback queue, and add-to-playlist actions. Removed the Folders segmented tab from Songs and wired Browse in AppNavGraph. No scanner, Room, or media model changes. Source review and structural checks passed; Gradle build pending due to the machine-specific wrapper distribution URL.

* **[2026-11-21 22:25] [SETUP] [PROJECT_INIT]** - Configured Gradle (`AGP 9.3.3`, `Kotlin 2.2.10`, `KSP 2.2.10-2.0.2`), added JitPack (`NewPipeExtractor 0.26.5`), `Media3 1.11.1`, `Room 2.8.0`, `WorkManager 2.12.0`, `Coil 3.6.3`, and declared `MANAGE_EXTERNAL_STORAGE` + `PlaybackService` + `SystemForegroundService` in `AndroidManifest.xml`. Ready for parallel Phase 1–3 implementation.
* **[2026-11-29] [CODEX] [BUILD] [BREAKING CHANGE]** - Downgraded Compose BOM `2026.02.01` to `2025.02.00` and Coil `3.6.3` to `3.0.4` after `compileDebugKotlin` verified those newer artifacts require Kotlin 2.4 metadata while AGP 9.3.3's locked built-in compiler is Kotlin 2.2.10. Added `android.disallowKotlinSourceSets=false` so the locked KSP plugin can register generated Room sources.
* **[2026-11-29] [CODEX] [T-01]** - Added Room media/playlist entities, type converters, DAOs, atomic playlist reordering, and the singleton `AppDatabase`. Added indexes for scanner paths, folders, and both playlist foreign keys. Verified with `./gradlew compileDebugKotlin` (`BUILD SUCCESSFUL`). Next ticket: T-02 scanner and media-library repository.
* **[2026-11-29] [CODEX] [T-02]** - Added full-storage permissions, an IO-only scanner that handles all-files/media grants, skips inaccessible Android data/OBB/thumbnail paths, and extracts metadata only for new/changed files. Added the incremental Room repository with folder/search Flows and immediate downloaded-media insertion. Verified with `./gradlew compileDebugKotlin` (`BUILD SUCCESSFUL`). Next ticket: T-03 Media3 playback service and controller.
* **[2026-11-29] [CODEX] [T-03]** - Added `PlaybackService` as a `MediaSessionService` with audio-focus/noisy-headset handling and explicit ExoPlayer/MediaSession cleanup. Added `PlayerController` StateFlows and queue, seek, shuffle, repeat-cycle, and queue-move controls; declared media-playback foreground-service requirements. Verified with `./gradlew compileDebugKotlin` (`BUILD SUCCESSFUL`). Next tickets: T-04 YouTube extraction, then T-05 downloader.
* **[2026-11-29] [ANTIGRAVITY] [BUILD] [BREAKING CHANGE]** - Downgraded `com.squareup.okhttp3:okhttp` from `5.5.1` → `4.12.0` in `gradle/libs.versions.toml`. **Root cause:** OkHttp 5.x is a beta/alpha release; its AAR metadata declares `minCompileSdk = 37`, which conflicts with this project's locked `compileSdk = 36`. Upgrading `compileSdk` to 37 was rejected because Android SDK 37 is not a stable release. OkHttp 4.12.0 is the current **stable** branch, is 100% API-compatible with the codebase (no call-site changes required anywhere), and works correctly with Coil 3.0.4's `coil-network-okhttp` module. **Impact on future agents:** Do NOT bump `okhttp` back to 5.x unless `compileSdk` has first been raised to 37 or higher AND SDK 37 has been confirmed as a stable release. The `CONTEXT.md` locked-version table has been updated to reflect `4.12.0` as the authoritative version.
* **[2026-11-30 00:04] [ANTIGRAVITY] [T-04..T-10]** - Implemented all remaining phases: NewPipe 0.26.5 `OkHttpDownloader` + `YouTubeRepository` (T-04); `NativeMediaMuxer` + `MediaDownloadWorker` (`dataSync` foreground service + `AndroidManifest.xml` permissions/service merge) + `DownloadRepository` (T-05); Obsidian+Amber dark-first theme, `PermissionGate`, `LocalMediaArtwork` (12MB LRU embedded-art/video-frame cache), `MiniPlayerBar`, `FullPlayerSheet` (T-06); `SongsScreen` + `SongsViewModel` with All Tracks/Folders drill-down & playlist picker (T-07); `PlaylistsScreen` + `PlaylistDetailScreen` with drag-and-drop reorder & live `PlayerController` sync (T-08); `YouTubeScreen` + `YouTubePlayerView` (`MergingMediaSource` for adaptive HD/4K) + `FormatSelectionSheet` + `DownloadsTab` (T-09); `MusicPlayerApplication` + `AppNavGraph` + `MainActivity` wiring (T-10). Verified with `.\gradlew.bat assembleDebug` (`BUILD SUCCESSFUL`, 0 warnings). All locks released.
* **[2026-11-30 00:34] [ANTIGRAVITY] [GIT & DOWNLOADS]** - Established clean Conventional Commits timeline (`v0.1.0-stable` baseline tag) and added Git rules to `AGENT_PROTOCOL.md` & `AGENTS.md`. Implemented persistent per-item **Retry** (for failed/cancelled jobs) and **Delete** (cancels active work, cleans retry payload, hides entry persistently across restarts) in `DownloadRepository`, `YouTubeViewModel`, `DownloadsTab`, and `YouTubeScreen`. Verified via `.\gradlew.bat assembleDebug` (`BUILD SUCCESSFUL`). All locks released.
* **[2026-11-30 01:22] [COPILOT CLI] [T-11]** - Completed resilient multi-format retries: new jobs persist the source video URL and selected stream identity; retries refresh stream URLs and associated adaptive audio, then requeue the exact selected format or report it unavailable. Legacy retry payloads remain supported. Verified with `.\gradlew.bat testDebugUnitTest assembleDebug` (`BUILD SUCCESSFUL`).
* **[2026-11-30 09:50] [COPILOT CLI] [T-12]** - Applied the supplied logo to launcher icons. Android 8+ uses an adaptive icon with the artwork as its background; earlier versions use the bitmap drawable fallback. Verified with `.\gradlew.bat assembleDebug` (`BUILD SUCCESSFUL`).

* **[2026-11-30] [GPT-6] [T-16 / VIDEOS]** - Implemented a video-only ViewModel projection over the existing media Flow, title search, Recent/Size/Title/Duration sorting in both directions, sync through the existing repository refresh, and playback/queue/playlist actions through the existing player and DAO. Wired the Videos destination and ViewModel in MainActivity. Source review only; build verification pending.

* **[2026-11-30] [GPT-6] [T-14..T-16 / VERIFIED HANDOFF]** - User confirmed the local feature branch builds and runs. Marked T-14 (six-tab navigation), T-15 (Browse folder extraction), and T-16 (Videos library) DONE. Claimed T-17 for Settings/About implementation.

* **[2026-11-30] [GPT-6] [T-17 / SETTINGS + ABOUT]** - User confirmed Settings and About build and work on-device; T-17 validation is complete.
* **[2026-11-30] [GPT-6] [T-18 / PULL-TO-REFRESH]** - Added Material 3 pull-to-refresh to Songs, Videos, Browse, Playlists overview/detail, and YouTube Browse/Downloads. Existing scanner, playlist Room streams, and WorkManager flows remain the owning data sources. The repository rejects overlapping full-library scans. Static Settings/About screens are intentionally excluded. Build and on-device gesture validation are pending.

* **[2026-11-30] [GPT-6] [T-18 VERIFIED]** - User confirmed the latest pull-to-refresh changes compile and work on-device. T-18 is accepted; T-19 regression/acceptance verification is now active.
* **[2026-11-30] [GPT-6] [T-19 REGRESSION]** - Source review found the Songs ViewModel was exposing both audio and video media to Songs because it is shared with Browse. T-19 isolates the Songs projection to audio while retaining the complete media list for Browse; focused regression tests are being added. Build and broader device acceptance remain pending.

* **[2026-11-30] [GPT-6] [T-19 VERIFIED]** - User confirmed the regression fix and overall app behavior work correctly with no issues found. T-19 is accepted; all tickets in the current navigation/video/settings/refresh roadmap are complete. No subsequent feature ticket is defined in TASKS.md.



* **[2026-11-30] [GPT-6] [V2.0 DECISIONS]** - User confirmed personal-use sideload distribution, explicitly deferred REL-001, and approved two scan modes: pull-to-refresh = Quick Scan; explicit refresh = Full Scan. Full scan remains available for arbitrary and .nomedia folders; quick scan is restricted to common media locations and does not delete records outside its scope. Google Play policy work is out of scope.
* **[2026-11-30] [GPT-6] [V2.0 IMPLEMENTATION]** - Created release/v2.0-stabilization based on the audit branch. Implemented scan modes, lazy discovery and batched Room writes/deletes, permission-aware and safe stale-row reconciliation, temp-file/rename download publication, cancellation propagation and bounded transient retries, explicit backup allowlist, Room schema export configuration, player-controller lifecycle/queue restoration, playlist reorder validation, regression tests, CI, and app version 2.0.0. CI and user device validation remain pending.

* **[2026-11-30] [GPT-6] [V2.0 SCAN STARTUP]** - Startup scan now performs a full scan only until the first successful full scan completes; later automatic startups use Quick Scan. The completion flag is stored in a separate preferences file excluded from backup. Explicit Full Scan remains full.
* **[2026-11-30] [GPT-6] [V2.0 ROOM BASELINE]** - Generated Room v1 schema snapshot was obtained from the successful KSP build and committed under app/schemas/com.example.musicplayer.data.local.AppDatabase/1.json. The first baseline no longer blocks the release.

* **[2026-12-01] [GPT-6] [BATCH-00 / PLANNING]** - Inspected the current main source tree, all repository Markdown documentation, current Room/playlist/download/navigation call sites, and the selected agent skills. Created feature branch `feat/batch-dynamic-playlists` from main and opened GitHub issues #4–#18 for BATCH-00..BATCH-14. Added `BATCH_DYNAMIC_PLAYLIST_TASKS.md` and the Phase 9 roadmap in `TASKS.md`. No app runtime source code changed; builds and tests were not run in this planning-only task.

* **[2026-12-01] [GPT-6] [BATCH-00 / BASELINE]** - Inspected Room v1 schema/DAOs, media entity ownership, NewPipe repository/downloader, single-download repository/worker, atomic publisher, scanner, More navigation and CI/build configuration. Added `BATCH_ARCHITECTURE.md` with provider capability hypotheses, data contracts, state transitions, sync/order/archive semantics and failure register. Opened draft PR #19 to trigger baseline CI; run #19 is in progress. Runtime source is unchanged. Next: record CI result, finalize BATCH-00 and unblock BATCH-01/BATCH-04/BATCH-05.

* **[2026-12-01] [GPT-6] [BATCH-00 / VERIFIED]** - Completed the baseline/contract task. Existing full Android CI run #17 passed all configured checks on release commit b1ef5ba; GitHub compare reported no changed files between that release branch and main, so the application source tree is equivalent. Fresh docs-only PR #19 CI remains in progress at closeout. Closed issue #4. No runtime code or dependencies changed. Next eligible work: BATCH-01 and BATCH-05. BATCH-04 remains blocked by BATCH-01 (respect file locks and dependencies).

* **[2026-12-01] [GPT-6] [BATCH-04 / ROOM PERSISTENCE]** - Completed the additive v1→v2 schema, DAOs, migration and instrumentation test implementation. Reviewed foreign-key/delete policies, occurrence duplicates, custom-order permutation validation, transactional job creation and schema SQL. Corrected the checked-in batch item unique-index SQL. Added safe media-row update semantics so updating a file does not delete/reinsert the media row and detach occurrence references. Per the user's explicit instruction, no further CI run was awaited; local build/device validation is pending.
* **[2026-12-01] [GPT-6] [BATCH-05 / PUBLISHER + REGISTRATION]** - Added sanitized canonical child-directory resolution, portable filenames, same-directory temporary files, deterministic source-identity filenames, safe collision behavior, strict batch extension/expected-length validation and folder-deletion failure behavior. Added transactional media-library registration that maps the exact occurrence and batch item, with rollback on ownership mismatch. Added unit and Android instrumentation tests. Existing single-download target directories/default behavior remain unchanged. CI was intentionally skipped at the user's request; local validation is pending.


* **[2026-12-01] [GPT-6] [BATCH-06/07 IMPLEMENTATION]** - Added durable Room-backed job orchestration and the unique WorkManager batch worker. The repository validates complete manifests, persists playlists/occurrences/jobs/items atomically, enforces one active job per playlist, supports idempotent repeated imports, scoped occurrence jobs, candidate selection, item retry, job restart, rate-limit resume and cancellation. Startup reconciles queued/running/paused jobs. The worker serializes NewPipe matching/stream extraction, bounds concurrent transfers, downloads audio by default, supports paired adaptive video muxing, uses deterministic atomic publishing and transactional media registration, handles transient retries and provider cooldown, reports aggregate progress, and recovers interrupted item states. Added DAO instrumentation tests for exclusive claims, retry deadlines, matching recovery and cancellation safety. Fixed a cancellation race so workers cannot revive cancelled job/item states; native muxing now propagates coroutine cancellation. No CI/build/test execution was performed per the user's instruction; local validation remains pending. BATCH-06/07 implementation locks released. BATCH-08+ remains blocked pending user validation.
* **[2026-12-01] [GPT-6] [BUILD / BATCH-04..07] [BREAKING CHANGE]** - Aligned the Kotlin serialization BOM to 1.8.1 because Room 2.8.5's migration module requests JSON 1.8.1 while the shared runtime had been forced to core 1.7.3 by Gradle consistent resolution. This is an internal dependency ABI alignment; no app API or Room schema change is intended. Added atomic job-cancellation and rate-limit-only resume DAO operations, HTTP-date Retry-After parsing, and focused tests. CI run #144 verified JVM tests/lint/debug+release assembly but the emulator was offline and failed APK installation before executing instrumentation tests; emulator settings are being hardened. BATCH-04..07 remain locked and unverified until the full CI gate passes.

* **[2026-12-01] [GPT-6] [BATCH-08 / SINGLE-SONG LINK UI]** - Added More-hub entry, dedicated link-import screen/ViewModel, public Spotify oEmbed metadata lookup, ranked YouTube candidate selection, direct YouTube/YouTube Music format flow, and reuse of the existing download path. Added parser unit tests and a Compose callback test. Android CI #173 pending; no local build/device pass claimed. BATCH-09 remains untouched.

* **[2026-12-01] [GPT-6] [BATCH-09 / REMOTE PLAYLIST UI]** - Added public playlist URL preview with complete-manifest gate, concurrency/format/order/dynamic-sync configuration, remote playlist list/detail navigation, job progress and per-item state, Spotify candidate selection, manual retry/restart, cancellation and rate-limit resume. Added DAO preference persistence and instrumentation coverage. CI explicitly skipped per user request; local build/device verification remains pending. BATCH-09 locks released; BATCH-10+ untouched.

* **[2026-12-01] [GPT-6] [BATCH-09 / UI TEST HARDENING]** - User confirmed the local debug assemble succeeds after the `AddLink` icon fix. Claimed a scoped BATCH-09 follow-up lock and added `DynamicPlaylistsScreenTest`, covering the empty remote-playlist state and opening the import dialog. The newly added Android instrumentation test is not yet executed; run `connectedDebugAndroidTest` locally before releasing the lock or marking BATCH-09 verified.

* **[2026-12-01] [GPT-6] [BATCH-10 CLAIM]** - User authorized BATCH-10 with CI skipped. Claimed isolated DAO, remote-playlist detail UI/ViewModel, and focused test paths. BATCH-09's pending instrumentation lock remains limited to its androidTest path; no overlapping test files will be edited.

* **[2026-12-01] [GPT-6] [BATCH-10 IMPLEMENTATION]** - Added source/custom order selection, persisted custom reordering via the existing DAO permutation transaction, temporary Title/Artist/Duration sorts, and playback queues derived from the exact displayed occurrence sequence. Repeated occurrences are preserved; entries without a local media registration are skipped. Added focused JVM ordering tests. No Gradle/device/CI checks run; retain lock pending local `testDebugUnitTest` and `assembleDebug` confirmation.

* **[2026-12-01] [GPT-6] [BATCH-11 CLAIM]** - User authorized BATCH-11 with CI skipped. Claimed the sync repository, batch-job transaction/enqueue boundary, dynamic-playlist ViewModel/detail UI integration and focused sync tests. BATCH-10 remains separately pending local verification; shared ViewModel/detail UI paths are being extended by the same assigned agent without changing BATCH-10 ordering behavior.

* **[2026-12-01] [GPT-6] [BATCH-11 IMPLEMENTATION]** - Added explicit-only Sync orchestration, provider completeness/identity validation, folder/active-job guards, one-transaction source metadata/order reconciliation, add/reactivate/archive transitions, and atomic SYNC_ADDITIONS job creation. Existing media mappings are reused for re-added occurrences; removed entries are archived without deleting files. Added Sync action/progress state to remote playlist details and an Android integration test for reconciliation plus incomplete-manifest abort. No CI, Gradle build, or instrumentation execution performed. Keep lock pending local test/build; BATCH-10 remains separately locked for its pending local verification.

* **[2026-12-02] [GPT-6] [BATCH-12/13 IMPLEMENTATION]** - Added archive count/size and confirmation-gated purge, protecting dynamic and ordinary playlist references, canonical folder boundaries, permission loss, concurrent reactivation, and partial delete retry. Added folder availability/recreate UI, full-scan integrity diagnostics, and scanner failure tracking so partial scans cannot prune stale media or mark the full scan complete. Added focused JVM/instrumentation tests. No CI/Gradle/device tests run; keep locks pending local validation.

* **[2026-12-02] [GPT-6] [BATCH-12/13 SAFETY REVIEW]** - Added active-job and batch-output reference guards to archive purge; full-storage permission and traversal completeness are required before stale media pruning or folder diagnostics. The archive tests now cover active-job protection and denied storage. All affected commits are on feat/batch-dynamic-playlists; no CI or local Gradle/device verification was run.


* **[2026-12-02] [GPT-6] [FINAL REMEDIATION CLOSEOUT]** - Consolidated Phase 1 BATCH-001..003 fixes, Phase 2 BATCH-008 plus BATCH-004/005/006 implementation, and Phase 3 BATCH-007 on `fix/batch-008-worker-ui-audit`. Moved playlist filesystem/provider operations to `Dispatchers.IO` in job creation/reconciliation, archive/integrity maintenance, sync parsing, and playlist preview parsing. BATCH-008 CI run `46882396427` passed; no new full-suite CI/local Gradle/device verification was run. BATCH-14 remains abandoned. All remediation locks released.


* **[2026-12-02] [AGENT: Codex] [MODEL: GPT-6] [REPOSITORY GOVERNANCE]** - Updated `AGENTS.md` and `AGENT_PROTOCOL.md` to make startup reads, mandatory logs, exact model identity, atomic Conventional Commits, safe branch/push discipline, truthful verification states, and repository-backed durable memory compulsory. See the latest `LOGS.md` entry for changed paths and validation limitations. Commit: `6372648aa66157d8a7517d54bc27813a44f67a31`.


* **[2026-12-02 19:09 IST] [AGENT: Codex] [MODEL: GPT-6] [BRANCH INTEGRATION]** - Fast-forwarded `feat/batch-dynamic-playlists` to integration head `a377f3c4ee0e47d673f9e0863d91dac397cf2e00` from `fix/batch-008-worker-ui-audit`. The source branch was 23 commits ahead and the feature branch had 0 unique commits; no conflict resolution was needed. Both branch refs are retained. No app build/tests/device verification were run. Next: user pulls `feat/batch-dynamic-playlists` and performs local validation; do not merge to `main` without explicit authorization.


* **[2026-12-03] [AGENT: Codex] [MODEL: GPT-6] [LIB-01..09 ISSUE #20]** - Updated status after the first implementation checkpoint. Playlist selection/removal, video Artist metadata sort, playlist queue reconciliation, animated seek line, Room history integration and scroller integrations are committed. Main-library selection, persistent custom sort, tab re-tap-to-top, additional list scrollers, schema export and local verification remain open. Keep lock active until follow-up implementation and validation.

* **[2026-12-03 12:17 IST] [AGENT: Codex] [MODEL: GPT-6] [LIB-01..09 ISSUE #20]** - Continued the existing LIB-01..09 lock on feat/batch-dynamic-playlists. Fixed the FastScroller Boolean/Float compiler error; completed main-library multi-select/bulk add, Videos persisted Custom sort with accessible move controls, playlist sort selectors/custom Room order, tab re-tap-to-top, playlist-detail fast scroll, shuffle-aware queue successor policy, and focused migration/regression tests. Current source head: 0c9bbc759425aea54d82c2c490b3f3d82047f535. KSP-generated Room schema v3 remains pending a successful build. Keep lock active until latest-head KSP/build/tests/device validation and schema review are complete.

* **[2026-12-03 13:38 IST] [AGENT: ChatGPT] [MODEL: GPT-6] [CI-01 EMULATOR RUNNER DIAGNOSIS]** - Inspected completed GitHub Actions runs #401 (push) and #402 (pull_request), both for `df797ad103892f687a13fb9a2764effc6ff6fc64`. JVM tests, lint, debug and release builds passed in both runs. API 35 and API 36 instrumentation jobs failed before Gradle instrumentation execution: the emulator-runner launched with `-accel off`, then Android Emulator 37.3.10 explicitly exited with `Software CPU emulation (-accel off) is not supported. A hardware CPU accelerator is required (or set ANDROID_I_WANT_MY_TCG=yes to force TCG software emulation).` The workflow omitted this documented opt-in. Fixing only the emulator-runner step environment; no app source or dependency changes. Keep CI-01 and LIB-01..LIB-09 locked pending fresh API 35/36 instrumentation pass.

* **[2026-12-03 13:40 IST] [AGENT: ChatGPT] [MODEL: GPT-6] [CI-01 TCG FIX PUSHED]** - Committed and pushed `1f0fef3fdb893feb3206de6d0eb38cd09ec6a1fd` (`fix(ci): enable TCG fallback for Android emulators`). The emulator-runner step now receives `ANDROID_I_WANT_MY_TCG=yes`. Fresh push run #403 and PR run #404 started for this SHA. JVM/build jobs are currently running; API 35/36 instrumentation has not started yet. Keep both CI-01 and LIB-01..LIB-09 locked.


* **[2026-12-03] [AGENT: ChatGPT] [MODEL: GPT-6] [CI-01 instrumentation compile correction]** - TCG-enabled API 35/36 emulators now boot, but both instrumentation jobs stop during `compileDebugAndroidTestKotlin` on `MoreScreenTest.kt:26:21` because the test omitted the newly required `onHistoryClick` argument. Added a no-op callback to the existing test invocation. This is a test compilation defect, not an emulator/infrastructure failure. Fresh CI is required; keep CI-01 and LIB-01..LIB-09 locked.


## CI-01 handoff — emulator execution moved to local testing (2026-12-03)

- User decision: do not launch Android emulators or execute connected instrumentation tests in GitHub Actions. The user will install the APK and run emulator/device tests locally, then report any bugs for remediation.
- Hosted CI scope: full JVM unit tests, lint, debug/release APK assembly, Room/serialization runtime alignment, and `:app:assembleDebugAndroidTest` (compile the instrumentation test sources and package the test APK only).
- Explicitly excluded: `reactivecircus/android-emulator-runner`, API 35/36 emulator matrix, `connectedDebugAndroidTest`, emulator boot/TCG settings.
- CI-01 remains locked until the revised hosted workflow passes. LIB-01..LIB-09 remains locked pending the user's local build/device acceptance and any reported issues.
- Current branch before this handoff: `feat/batch-dynamic-playlists` at `f4a75f247c5d20b3d630652333e4f7e5c1bb3d7a`; workflow commit: `9ef9360e6291b188877852617c99b5e50bdc06f7`.
- Next: inspect fresh push/PR runs for the revised workflow. If hosted checks pass, report that boundary clearly and wait for the user's local emulator/device results; do not start emulator jobs in CI.


## Drop 3.0.0-beta release handoff — 2026-12-03

- User explicitly authorized merging `feat/batch-dynamic-playlists` into `main` as Drop `3.0.0-beta` (Android versionCode 4), while local emulator/device acceptance is pending.
- CI-01 hosted scope: runs #407/#408 passed on workflow commit `9ef9360e6291b188877852617c99b5e50bdc06f7`. They ran JVM tests, lint, debug/release APK assembly, Room/serialization alignment and `:app:assembleDebugAndroidTest`; they did not launch an emulator or execute instrumentation tests.
- Room schema v3 is generated by that successful build and checked in at `app/schemas/com.example.musicplayer.data.local.AppDatabase/3.json`; it adds `playback_history` (identity hash `715cd0e910a65c0a891cd79b18a75d63`).
- LIB-01..LIB-09 remains IMPLEMENTED / LOCAL VERIFICATION PENDING until the user installs and tests the beta and reports defects.
- No stable tag or public release is authorized by this beta merge. Next: fresh hosted CI on the final beta commit, merge PR #19, then verify main head and CI.


## Post-merge beta handoff — 2026-12-03

- PR #19 was squash-merged into `main` as `bbb1cccee6dad4197a306161c583bfa6693717e9`; app version is `3.0.0-beta` / versionCode 4.
- Main-branch hosted CI run #415 (`47084336319`) is validating the merged beta. It runs JVM tests, lint, debug/release assembly, dependency alignment and instrumentation APK compilation only.
- Earlier push/PR runs #407/#408 passed on the CI workflow commit. Do not confuse those runs with emulator/device verification.
- LIB-01..LIB-09 remains IMPLEMENTED / LOCAL VERIFICATION PENDING. The user still owns local installation and emulator/device acceptance. No stable tag or public release is implied.


## QUALITY-01 handoff (2026-12-09)
Branch `fix/engineering-quality-and-ui`; base main `f26de06ee71ef2b918280d6e66ba295ad8206849`. Scoped mini-player accessibility and CI improvements; hosted and local checks pending. See `docs/ENGINEERING_QUALITY.md`.

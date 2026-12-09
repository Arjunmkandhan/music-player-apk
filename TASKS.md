# Parallel Implementation Task Board — MusicPlayer2

> **How to use:** Assign non-overlapping tickets to different agents simultaneously (e.g., Claude -> `T-01` & `T-02`, Codex -> `T-04` & `T-05`, Antigravity -> `T-06` & `T-07`). Agents must claim locks in `SHARED.md` before starting.

## Status Legend
* `TODO` — Ready to claim (all prerequisites met)
* `BLOCKED` — Waiting on prerequisite ticket(s)
* `IN_PROGRESS` — Currently locked in `SHARED.md`
* `DONE` — Implemented, compiled, and logged in `SHARED.md`

---

## Phase 8: Library Navigation, Video Library & App Settings (new feature roadmap)

> **Scope guard:** Preserve existing playback, playlist, scanner, YouTube, and download behavior. Reuse the current Room media library and scanner unless a verified gap requires a narrowly scoped change. Each ticket is a separate buildable commit; do not start blocked tickets until their dependencies are DONE.

| ID | Ticket | Target Files | Depends On | Status |
| :--- | :--- | :--- | :--- | :--- |
| **P-01** | **Feature specification & agent handoff plan** — Record the target navigation, screen responsibilities, refresh contract, phase sequence, acceptance criteria, and shared-agent rules in the project docs. No app source changes. | `TASKS.md`, `CONTEXT.md`, `ARCHITECTURE.md`, `AGENT_PROTOCOL.md`, `SHARED.md`, `LOGS.md` | None | `DONE` |
| **T-14** | **Six-destination navigation + More hub** — Change bottom destinations to Songs, Videos, Browse, Playlists, YouTube, More. Add More landing screen with routes to Settings and About; preserve playlist detail navigation and mini-player. Use temporary, clearly labeled destination shells only where the owning ticket is not yet implemented. | `ui/navigation/AppNavGraph.kt`, new `ui/more/*` | P-01 | `DONE` |
| **T-15** | **Move folder browsing to Browse** — Extract the existing folder list and folder drill-down behavior from Songs into a dedicated Browse screen. Keep folder grouping, track listing, and playback actions unchanged; remove the Folders tab from Songs. | `ui/songs/*`, new `ui/browse/*`, `ui/navigation/AppNavGraph.kt` | T-14 | `DONE` |
| **T-16** | **Dedicated Videos library** — Show only `MediaType.VIDEO`; add title search and sort by Recent, Size, Title, Duration with ascending/descending direction. Keep file playback and metadata sourced from the existing repository; add a sync action using the existing library refresh operation. | new `ui/videos/*`, `MainActivity.kt` | T-14 | `DONE` |
| **T-17** | **Settings and About screens** — Add basic music-app preferences (playback, appearance, library behavior) using persisted settings only where the behavior is implemented. About displays the existing app logo, verified app/package/version details, and the supplied attribution “Built by Arjunmkandhan”; do not invent legal/company/support details. | new `ui/settings/*`, new `ui/about/*`, `ui/navigation/AppNavGraph.kt`, `MainActivity.kt`, `player/PlayerController.kt` | T-14 | `DONE (user confirmed build and device behavior)` |
| **T-18** | **Pull-to-refresh across app sections** — Add native swipe-down refresh to Songs, Videos, Browse, Playlists (overview and detail), and YouTube Browse/Downloads. Refresh must call the owning source's real refresh/reload action; static informational screens must not fake a refresh. Prevent duplicate scans and show refresh progress. | affected `ui/*`, existing ViewModels/repositories as needed | T-15, T-16, T-17 | `DONE (user confirmed build and device behavior)` |
| **T-19** | **Regression and acceptance verification** — Verify navigation state/back behavior, audio/video filtering, search/sort direction, folder browsing, sync, refresh, playlists, playback, YouTube downloads, and settings persistence. Add focused tests where feasible and record build/device test evidence. | relevant unit/Compose tests and docs | T-14..T-18 | `DONE (user confirmed build and device acceptance)` |

### Feature acceptance criteria
- Bottom navigation order is exactly: Songs, Videos, Browse, Playlists, YouTube, More.
- Songs lists audio only and retains its current search, sorting, playback, and sync behavior.
- Videos lists video only and supports search plus Recent/Size/Title/Duration sorting in both directions.
- Browse contains the current folder browser with equivalent folder drill-down and playback behavior.
- More opens a hub for Settings and About; About uses verified project metadata and the existing launcher artwork.
- Pull-to-refresh is wired to real refresh/reload operations, with duplicate work guarded and progress visible.
- Existing playlist, player, YouTube browse/download, permission, and scanner behavior remains intact.

---

## Phase 1: Local Storage & Room Persistence (`data/local/`)

| ID | Ticket | Target Files | Depends On | Status |
| :--- | :--- | :--- | :--- | :--- |
| **T-01** | **Room Entities, DAOs & Database** — Create `MediaItemEntity`, `PlaylistEntity`, `PlaylistTrackCrossRef` (with `position: Int`), `MediaDao`, `PlaylistDao` (including `@Transaction reorderTracks`), `AppDatabase`, and domain mappers matching `SHARED.md` contracts. | `data/local/entity/*`, `data/local/dao/*`, `data/local/AppDatabase.kt` | None | `DONE` |
| **T-02** | **Full-Storage Scanner & Library Repo** — Implement `StorageScanner.kt` (`File.walkTopDown()` on `Dispatchers.IO`, skipping `/Android/data`, `/Android/obb`, `.thumbnails`, extracting metadata via `MediaMetadataRetriever`) and `MediaLibraryRepository.kt` (diff-sync with Room + folder grouping). | `data/local/StorageScanner.kt`, `data/local/MediaLibraryRepository.kt` | `T-01` | `DONE` |

---

## Phase 2: Background Media3 Playback Engine (`player/`)

| ID | Ticket | Target Files | Depends On | Status |
| :--- | :--- | :--- | :--- | :--- |
| **T-03** | **Media3 Background Service & Controller** — Implement `PlaybackService.kt` (`MediaSessionService` + `ExoPlayer` with `AudioAttributes` & `setHandleAudioBecomingNoisy(true)`) and `PlayerController.kt` exposing `StateFlow` for current track, play/pause, seek, shuffle, `REPEAT_MODE_OFF/ALL/ONE`, and live queue `moveMediaItem`. | `player/PlaybackService.kt`, `player/PlayerController.kt` | None | `DONE` |

---

## Phase 3: Ad-Free YouTube Extraction & 4K Downloader (`data/youtube/`, `download/`)

| ID | Ticket | Target Files | Depends On | Status |
| :--- | :--- | :--- | :--- | :--- |
| **T-04** | **NewPipeExtractor OkHttp Client & Repo** — Implement `OkHttpDownloader.kt` (`Downloader` subclass), `YouTubeModels.kt` (matching `SHARED.md`), and `YouTubeRepository.kt` (`searchVideos` + `getStreamOptions` pairing >=720p video-only streams with best M4A audio URL). | `data/youtube/OkHttpDownloader.kt`, `data/youtube/YouTubeModels.kt`, `data/youtube/YouTubeRepository.kt` | None | `DONE` |
| **T-05** | **Native 4K MediaMuxer & WorkManager Downloader** — Implement `NativeMediaMuxer.kt` (`MediaExtractor` + `MediaMuxer` lossless MP4 merge), `MediaDownloadWorker.kt` (`CoroutineWorker` with `FOREGROUND_SERVICE_TYPE_DATA_SYNC` progress updates), and `DownloadRepository.kt` (saves audio to `/Music/MusicPlayer2`, videos to `/Movies/MusicPlayer2`, triggers library insert). | `download/NativeMediaMuxer.kt`, `download/MediaDownloadWorker.kt`, `download/DownloadRepository.kt` | `T-02`, `T-04` | `DONE` |
| **T-11** | **Resilient Multi-Format Download Retry** — Persist the source video and selected format identity, refresh expiring stream URLs before retrying, and preserve audio-only, muxed, and paired adaptive video downloads. | `download/DownloadRepository.kt`, `ui/youtube/YouTubeViewModel.kt`, `ui/youtube/YouTubeScreen.kt`, focused tests | `T-04`, `T-05`, `T-09` | `DONE` |

---

## Phase 4: Compose UI — Local Library, Playlists & Player (`ui/`)

| ID | Ticket | Target Files | Depends On | Status |
| :--- | :--- | :--- | :--- | :--- |
| **T-06** | **Permission Gate & Persistent Player UI** — Build `PermissionGate.kt` (`MANAGE_EXTERNAL_STORAGE` settings launcher + `READ_MEDIA_AUDIO` fallback), `MiniPlayerBar.kt`, and `FullPlayerSheet.kt` (album art, seek bar, shuffle, 3-state loop toggle, draggable queue). | `ui/components/PermissionGate.kt`, `ui/components/MiniPlayerBar.kt`, `ui/components/FullPlayerSheet.kt` | `T-03` | `DONE` |
| **T-07** | **Songs Screen (All Tracks + Folders)** — Build `SongsViewModel.kt` and `SongsScreen.kt` with VLC-style segmented filter (`All Songs` vs `Folders`), search bar, sort menu (Title, Date, Duration, Size), and track context actions (*Play*, *Play Next*, *Add to Playlist*). | `ui/songs/SongsViewModel.kt`, `ui/songs/SongsScreen.kt` | `T-02`, `T-03` | `DONE` |
| **T-08** | **Playlists & Drag-and-Drop Reorder Screen** — Build `PlaylistViewModel.kt`, `PlaylistsScreen.kt` (create/rename/delete playlists), and `PlaylistDetailScreen.kt` with drag-and-drop track reordering persisted to Room and synced with `PlayerController`. | `ui/playlists/PlaylistViewModel.kt`, `ui/playlists/PlaylistsScreen.kt`, `ui/playlists/PlaylistDetailScreen.kt` | `T-02`, `T-03` | `DONE` |

---

## Phase 5: Compose UI — YouTube Hub & App Navigation (`ui/youtube/`, `ui/navigation/`)

| ID | Ticket | Target Files | Depends On | Status |
| :--- | :--- | :--- | :--- | :--- |
| **T-09** | **Ad-Free YouTube Browser, Player & Downloads UI** — Build `YouTubeViewModel.kt`, `YouTubeScreen.kt` (segmented `Browse` / `Downloads` tabs), `YouTubePlayerView.kt` (Media3 video surface + quality selector), `FormatSelectionSheet.kt` (4K/1080p/720p/M4A/Opus), and `DownloadsTab.kt` (live progress & cancel/retry). | `ui/youtube/*` | `T-03`, `T-04`, `T-05` | `DONE` |
| **T-10** | **Root Navigation & MainActivity Wiring** — Build `AppNavGraph.kt` (3-tab bottom `NavigationBar`: `Songs`, `Playlists`, `YouTube`), wire ViewModels and repositories in `MainActivity.kt`, and verify end-to-end flows. | `ui/navigation/AppNavGraph.kt`, `MainActivity.kt` | `T-06`, `T-07`, `T-08`, `T-09` | `DONE` |

## Phase 7: UI Design Refresh

| ID | Ticket | Target Files | Depends On | Status |
| :--- | :--- | :--- | :--- | :--- |
| **T-13** | **Spotify-Inspired Theme & UI Polish** — Replace amber/cyan palette with semantic Spotify-green dark palette, retain complete light scheme, refine player/navigation and browsing surfaces without changing playback/data behavior. | `ui/theme/*`, `ui/components/*`, `ui/navigation/*`, selected feature screens | T-06..T-10 | `DONE (included in user-confirmed working build)` |

## Phase 6: Branding

| ID | Ticket | Target Files | Depends On | Status |
| :--- | :--- | :--- | :--- | :--- |
| **T-12** | **Apply App Launcher Logo** — Replace the generated launcher icon with the supplied app logo for adaptive and legacy Android launchers. | `app/src/main/AndroidManifest.xml`, `app/src/main/res/drawable-nodpi/app_logo_art.png`, launcher icon resources | None | `DONE` |



## Phase 8: v2.0 Stabilization

| ID | Ticket | Target Files | Status |
|---|---|---|---|
| V2-01 | Quick scan on swipe; full recursive scan on explicit refresh. Lazy discovery, bounded Room batches, safe stale reconciliation. | StorageScanner.kt, LibraryScanScope.kt, MediaLibraryRepository.kt, library screens/ViewModels | IMPLEMENTED — CI/device verification pending |
| V2-02 | Atomic download publication, interruption cleanup, transient retry/backoff, abandoned temp cleanup, mux finalization. | MediaDownloadWorker.kt, DownloadFilePublisher.kt, DownloadRepository.kt, NativeMediaMuxer.kt | IMPLEMENTED — CI/device verification pending |
| V2-03 | Permission-aware Room reconciliation; explicit backup policy; Room schema export. | MediaLibraryRepository.kt, AppDatabase.kt, backup XML, KSP config | IMPLEMENTED — Room v1 schema baseline committed |
| V2-04 | Player controller future cleanup and queue restoration; validate playlist reorder permutations. | PlayerController.kt, PlaylistDao.kt, PlaylistViewModel.kt | IMPLEMENTED — device verification pending |
| V2-05 | Add targeted regression tests and Android CI; set app version to 2.0.0. | app/src/test, .github/workflows/android-ci.yml, app/build.gradle.kts | IMPLEMENTED — CI pending |
| V2-06 | Resolve user-specific release decisions. REL-001 intentionally deferred; Play policy checks out of scope for private-use distribution. | REMEDIATION_DECISIONS.md | DECIDED |

**Release gate:** Do not merge into main or call v2.0.0 stable until CI passes and the user confirms local build/device acceptance. The Room v1 schema baseline is committed.


---

## Phase 9: Batch & Dynamic Playlist Downloader (branch: feat/batch-dynamic-playlists)

> Feature guardrails: Preserve local playback, standard playlists, scanner, YouTube browsing, and the existing single-download worker. Keep Ordered sorting, Custom drag order, explicit Dynamic Sync, and archive purge independent. Every implementation ticket must land as a buildable/runnable checkpoint with tests and a Conventional Commit.

| ID | Ticket | Scope | Depends On | Status |
|---|---|---|---|---|
| BATCH-00 | Baseline verification and contract review; no feature code | None | — | DONE (equivalent app source tree CI passed) |
| BATCH-01 | URL classification and provider-neutral source models | BATCH-00 | DONE (CI #49 passed) |
| BATCH-02 | Public Spotify/YT/YT Music manifest resolvers with completeness/pagination guard | BATCH-01 | DONE (CI #75 passed) |
| BATCH-03 | Deterministic YouTube track matcher and candidate override contract | BATCH-01 | DONE (CI #86 passed) |
| BATCH-04 | Room v1→v2 migration; dynamic playlist, occurrence manifest, batch job/item schema and DAOs | BATCH-00, BATCH-01 | IMPLEMENTED — CI skipped at user request; local verification pending |
| BATCH-05 | Atomic playlist-folder publisher and batch media-library registration | BATCH-00 | IMPLEMENTED — CI skipped at user request; local verification pending |
| BATCH-06 | Durable batch job repository/state machine, idempotence and restart recovery | BATCH-02..BATCH-05 | IMPLEMENTED — JVM/CI checks pass; Android instrumentation pending |
| BATCH-07 | Dedicated bounded PlaylistBatchWorker, rate limiting, retry and aggregated notification | BATCH-02, BATCH-03, BATCH-05, BATCH-06 | IMPLEMENTED — JVM/CI checks pass; Android instrumentation pending |
| BATCH-08 | More hub entry and single-song link flow | BATCH-01, BATCH-03 | IMPLEMENTED — build/device verification pending |
| BATCH-09 | Playlist configuration and batch job detail UI | BATCH-04, BATCH-06, BATCH-07, BATCH-08 | IMPLEMENTED — local instrumentation/device verification pending; CI skipped |
| BATCH-10 | ORDERED vs CUSTOM vs ordinary sort/queue semantics | BATCH-04, BATCH-09 | IMPLEMENTED — local tests/debug assemble/device verification pending; CI skipped |
| BATCH-11 | Explicit Dynamic Sync reconciliation and atomic privacy/incomplete-manifest abort | BATCH-02, BATCH-04, BATCH-06, BATCH-07, BATCH-10 | IMPLEMENTED — explicit Sync, complete-manifest guard, atomic reconciliation and additions job; instrumentation tests added; local validation pending |
| BATCH-12 | Archive stats and confirmation-based safe file purge | BATCH-04, BATCH-10, BATCH-11 | IMPLEMENTED — archive stats, confirmation dialog, shared-reference-safe purge and retryable partial cleanup; tests added; local validation pending |
| BATCH-13 | External folder deletion recovery and data integrity checks | BATCH-04, BATCH-05, BATCH-11, BATCH-12 | IMPLEMENTED — full-scan-only folder diagnostics, repair action, integrity checks and partial-scan prune guard; tests added; local validation pending |
| BATCH-14 | End-to-end regression, resilience/device matrix and post-feature read-only audit | BATCH-01..BATCH-13 | ABANDONED — explicitly excluded by user |

Detailed scopes and acceptance criteria: BATCH_DYNAMIC_PLAYLIST_TASKS.md and GitHub issues #4–#18. Architecture/data/state contracts and verified baseline findings: BATCH_ARCHITECTURE.md. BATCH-00, BATCH-01 and BATCH-02 are DONE. BATCH-01 passed Android CI run #49; BATCH-02 passed Android CI run #75 (57 JVM tests, lint, debug assembly and release assembly) and issue #6 is closed. BATCH-02's NewPipe cursor type, Spotify nullable track handling, and generic test fixtures were corrected during CI verification. The CI workflow now uses --continue so independent checks run after a task failure, and enables manual dispatch, per-PR concurrency cancellation, a job timeout, stack traces and missing-artifact warnings. BATCH-03 passed run #86 (72 JVM tests, lint 0 errors, debug/release assembly) and issue #7 is closed. BATCH-04 through BATCH-07 implementation is complete. Latest branch CI run #163: JVM unit tests, lint, debug/release assembly, and Room/serialization runtime alignment check passed. Android Room migration/DAO instrumentation job was still in progress at the latest status check; no instrumentation or physical-device pass is claimed. BATCH-04..07 remain pending the instrumentation result and user/device acceptance. BATCH-08 and BATCH-09 implementation is complete, with build/device verification pending for BATCH-08 and local verification pending for BATCH-09 (CI skipped at the user's request). BATCH-10 remains IN_PROGRESS pending local test/build verification. BATCH-11 through BATCH-13 implementation and focused tests are present; local build/test verification remains pending. BATCH-14 remains abandoned/out of scope per the user's earlier direction. Issues #8 through #11 remain available for validation follow-up.


## Phase 9: V2.1.0 navigation and remote playlist import cap

| ID | Ticket | Scope | Depends On | Status |
|---|---|---|---|---|
| V2-01 | Enforce the current 100-track remote playlist import limit with an explicit user-facing explanation; keep 100+ support deferred | `data/source/*`, `ui/dynamicplaylists/*`, focused unit tests | BATCH-09 | IMPLEMENTED — local verification pending |
| V2-02 | Reorder bottom navigation to Songs, Playlists, Browse, Videos, More; move YouTube into More | `ui/navigation/*`, `ui/more/*` | T-14 | IMPLEMENTED — local verification pending |
| V2-03 | Separate normal downloads and remote playlist downloads into distinct More destinations; remove Downloads from YouTube hub | `ui/youtube/*`, `ui/dynamicplaylists/*`, `ui/navigation/*` | V2-02 | IMPLEMENTED — local verification pending |
| V2-04 | Set app version to 2.1.0 while remaining on the V2 release line | `app/build.gradle.kts` | V2-01..03 | IMPLEMENTED — local verification pending |

V2.1.0 source changes are pushed to `feat/batch-dynamic-playlists`. No Gradle build, JVM tests, instrumentation tests, lint, or device validation has been run for this release increment. The feature-branch push trigger was removed from Android CI so local validation remains the next step.


## Remediation closeout — 2026-12-02

- Integration branch: `fix/batch-008-worker-ui-audit`. It contains the full dynamic-playlist feature implementation from `feat/batch-dynamic-playlists`, the Phase 1 BATCH-001..003 corrections, and the BATCH-008 worker/UI audit.
- Phase 1 (BATCH-001..003), Phase 2 (BATCH-008 plus BATCH-005/006/004 review), and Phase 3 (BATCH-007) implementation work is present on this branch.
- BATCH-004..007 and BATCH-009..013 implementation/tests remain subject to local build and device verification. BATCH-008 CI passed on run `46882396427`. This closeout does not claim a fresh full-suite pass.
- BATCH-14 is intentionally abandoned/out of scope. No merge to `main` is authorized or performed.


## Integration merge — 2026-12-02 19:09 IST

- Fast-forwarded `feat/batch-dynamic-playlists` from `65c9913a2bc82c6803ecee0d2fc5c9cb983d0683` to `a377f3c4ee0e47d673f9e0863d91dac397cf2e00`, incorporating all 23 commits from `fix/batch-008-worker-ui-audit`.
- No divergence or merge conflict existed; the feature branch was an ancestor of the integration branch.
- BATCH-014 remains abandoned/out of scope. No merge to `main` was performed.
- Application verification remains pending as recorded above; this branch integration is not a test/build pass.


## Phase 10: Local Library & Ordinary Playlist UX — Issue #20

| ID | Scope | Target areas | Status |
|---|---|---|---|
| LIB-01 | Multi-select mode for Songs, Videos and ordinary playlist entries; select/deselect all; bulk remove from playlist without deleting files; safe deletion semantics | ui/songs, ui/videos, ui/playlists, PlaylistDao and focused tests | IMPLEMENTED — library multi-select + bulk add-to-playlist; playlist bulk removal is membership-only; transactional bulk append; verification pending |
| LIB-02 | Unified sort model for Videos and ordinary playlists (Title, Artist where applicable, Duration, Recent, Size, Custom); persist custom order; accessible reorder | ui/videos, ui/playlists, data/local and focused tests | IMPLEMENTED — video Custom order persisted in app-private SharedPreferences with accessible move controls; playlist Custom order uses persisted Room positions; all sort dimensions exposed; verification pending |
| LIB-03 | Reconcile active Media3 queue on membership/order edits, preserving playing identity/index and shuffle/repeat semantics | PlayerController, playlist ViewModel/DAO and focused tests | IMPLEMENTED — current identity/position retained; Media3 next/previous indices guide fallback under shuffle; manual queue insertions detach playlist ownership; regression tests added; verification pending |
| LIB-04 | Wavy expanded-player progress animation while playing; static when paused/ended | FullPlayerSheet and focused tests | IMPLEMENTED — wavy progress while playing, static while paused/scrubbing; verification pending |
| LIB-05 | Playback history for audio/video from all app entry points; day grouping, deduplication, clear/retention behavior; More > History | data/local, player, More, navigation, Room and tests | IMPLEMENTED — transition-based audio/video history, day grouping and clear; v2→v3 migration/DAO tests added; KSP schema v3 snapshot still requires successful KSP build |
| LIB-06 | Re-tap active Songs/Videos destination scrolls to top without breaking saved tab state | AppNavGraph and library screens | IMPLEMENTED — active Songs/Videos tab re-tap emits scroll-to-top event; verification pending |
| LIB-07 | Right-side fast scroller with position indicator for long Songs, Browse, Videos and playlist lists | reusable component and screens | IMPLEMENTED — Songs, Videos, Browse folders, History and ordinary playlist detail; bounded target-index tests added; verification pending |
| LIB-08 | Complete ordinary playlist basics: create/rename/delete, add/remove, play/shuffle, play next/add queue, duplicate handling, empty states and safe confirmation | playlists, player and tests | IMPLEMENTED — existing core actions retained; bulk remove/add, sorting and persisted custom reorder integrated; duplicate media rows remain disallowed by existing Room key |
| LIB-09 | Regression tests, docs/changelog, build/device acceptance and handoff | tests and project docs | IMPLEMENTED — focused sort, bulk DAO, queue, fast-scroller and History migration tests added; Android build/test/device verification pending |

**Single umbrella task:** [#20 — Local library and playlist management UX](https://github.com/Arjunmkandhan/drop-andriod-music-app/issues/20). Target remains `feat/batch-dynamic-playlists`; no branch creation, push, or merge to main. Ordinary playlist removal must only remove playlist-track relations; remote dynamic-playlist ORDERED/CUSTOM/SYNC/ARCHIVE/PURGE contracts remain separate. See issue #20 for full acceptance criteria.

**Initial state (2026-12-02):** IN_PROGRESS. Repository Markdown review and baseline branch inspection completed; implementation not yet started. No build/tests/device checks run in this session.


## Phase 10 progress checkpoint — 2026-12-03

- **Implemented in branch:** ordinary playlist multi-select with select-all/deselect-all and bulk playlist-only removal; video Artist sort option; active ordinary-playlist queue reconciliation; animated wavy expanded-player seek line; Room v3 playback-history data model, DAO, migration, playback transition capture, day-grouped History destination under More, and clear-history confirmation; reusable fast scroller in shared Songs/Videos media list, Browse folders, and History.
- **Still open:** main Songs/Videos list multi-select; video and ordinary playlist Custom sort + persisted manual order; playlist sort selector options; re-tap active Songs/Videos tabs to top; fast scroller for playlist detail and other long lists; History migration schema export and tests; duplicate occurrence queue semantics; full unit/instrumentation/device checks.
- Existing ordinary playlist create/rename/delete/add/remove/play/shuffle/manual reorder behavior was already present before this task.
- Current task status: **IN_PROGRESS — verification pending**. No local Android build/test or device run was executed by the remote GitHub workflow in this session.
- Issue: #20. Branch: `feat/batch-dynamic-playlists`. No new branch or main-branch changes.
## Phase 10 implementation update — 2026-12-03 12:17 IST

- Fixed the reported FastScroller compiler error: drag state is now Boolean-backed with mutableStateOf(false); the incorrect Float state was removed. Fix commit: 0c706da.
- Added main Songs/Videos multi-select, select all/deselect all, clear selection and bulk add-to-playlist. The DAO appends a deduplicated selection transactionally; it does not delete media files.
- Added Videos Artist and Custom sorting. Custom order is persisted in app-private SharedPreferences and can be changed using accessible up/down controls; custom mode disables the ascending/descending toggle. Reordering is disabled while search is active so hidden items cannot be lost.
- Added all requested sort choices to ordinary playlist detail. Custom order is the Room-persisted playlist position order; drag reordering is enabled only in Custom mode. Play All and Shuffle use the selected displayed order.
- Added Songs/Videos bottom-tab re-tap scroll-to-top events.
- Added fast scrolling to ordinary playlist detail; existing Songs/Videos, Browse and History integrations remain.
- Hardened playlist queue reconciliation to prefer Media3 next/previous timeline indices (including shuffle) when the current item was removed; starting a non-playlist queue clears stale playlist ownership. Added queue policy tests.
- Added focused tests for video/playlist sorting, fast-scroller bounds, transactional bulk playlist append, queue fallback and Room v2→v3 History migration/DAO behavior.
- Current source head: 0c9bbc759425aea54d82c2c490b3f3d82047f535. Implementation is IN_PROGRESS / VERIFICATION PENDING. KSP-generated app/schemas/com.example.musicplayer.data.local.AppDatabase/3.json is not committed yet; generate it with a successful KSP build and review the diff.
- Android CI run 47054079873 was observed running against earlier implementation commit 16aef2f; it is not evidence for the latest source head. No local Gradle build, JVM test suite, instrumentation run, or device test has been executed in this session.

## FastScroller Compose compiler correction — 2026-12-03

- Fixed the reported `FastScroller.kt:77` composable-context error by resolving Material 3 theme colours in the enclosing `@Composable` function and capturing plain `Color` values in the `Canvas` draw lambda.
- Status: source correction prepared; build verification remains pending until the user rebuilds or CI is run.


## PlaylistDetailScreen Kotlin compiler correction — 2026-12-03

- Fixed the reported `PlaylistDetailScreen.kt:236` error by making the `dragModifier` conditional an explicit `if/else` expression. Drag input is attached only when Custom sorting is active and selection mode is off; otherwise the row receives `Modifier`.
- Root cause: `.takeIf { !isSelectionMode } ?: Modifier` was parsed as a postfix operation on the `Modifier.pointerInput(...)` then-branch, not as an `else` branch for the surrounding `if`. Kotlin therefore rejected the expression.
- Implementation pushed in commit `b0af6712ad44aaf6fee9120a7befd957723e7c7b`. No build or CI was run at the user's request. Status remains IMPLEMENTED — VERIFICATION PENDING.


## Phase 9: CI coverage and verification

| ID | Ticket | Target Files | Depends On | Status |
| :--- | :--- | :--- | :--- | :--- |
| **CI-01** | **Hosted Android build verification** — Run all JVM unit tests, compile the Android instrumentation test APK without launching an emulator, lint, debug/release APK builds, and Room/serialization dependency alignment. Emulator/device test execution is performed locally by the user. | `.github/workflows/android-ci.yml`, `app/src/test/**`, `app/src/androidTest/**`, relevant compile fixes, `TASKS.md`, `SHARED.md`, `LOGS.md` | Existing feature implementation | `IN_PROGRESS — emulator jobs removed; hosted workflow commit 9ef9360; runs #407/#408 executing` |

**Coverage boundary:** CI executes the full checked-in JVM unit-test suite and compiles the complete Android instrumentation-test source set into the test APK. It does **not** launch an emulator or execute instrumentation tests. The suite includes scanner/reconciliation, parsers, YouTube matching, download/job state, Room migrations, dynamic-playlist sync/archive, sorting/queue behavior, media filtering, FastScroller bounds, and Compose screen tests. Emulator/device execution, provider/network smoke tests, permissions, and full end-to-end user journeys are left to local testing and manual acceptance.


## CI-01 emulator runner correction — 2026-12-03

- Runs #401 (push) and #402 (pull_request), both on source commit `df797ad103892f687a13fb9a2764effc6ff6fc64`, completed with JVM tests, lint, debug assembly and release assembly **passing**.
- Both instrumentation matrix jobs failed before running tests. Emulator log explicitly reported: `Software CPU emulation (-accel off) is not supported. A hardware CPU accelerator is required (or set ANDROID_I_WANT_MY_TCG=yes to force TCG software emulation).`
- This is a workflow runner configuration defect, not an app assertion/test failure. Add `ANDROID_I_WANT_MY_TCG: "yes"` to the emulator-runner step environment so Linux hosted runners can use the supported TCG fallback when KVM is unavailable.
- Next acceptance gate: fresh push and pull-request runs on the corrected commit; verify API 35 and API 36 emulators boot, then verify the complete instrumentation suite executes and passes. Keep CI-01 and LIB-01..LIB-09 verification pending until then.


**Latest CI handoff (2026-12-03 13:40 IST):** The emulator TCG opt-in correction is committed as `1f0fef3fdb893feb3206de6d0eb38cd09ec6a1fd`. Fresh runs #403 (push) and #404 (pull_request) are executing against that SHA. Both are currently in the JVM/build job; instrumentation matrix jobs are gated on that job succeeding.


## CI-01 instrumentation compile failure — 2026-12-03

- Latest branch HEAD at inspection: `40a0ab1b3943804f62eb9297aed42485f4599798` (documentation-only `[skip ci]`); implementation SHA monitored: `1f0fef3fdb893feb3206de6d0eb38cd09ec6a1fd`.
- Runs #403 (push, `47064181331`) and #404 (pull_request, `47064189357`) deduplicated by implementation SHA. JVM tests, lint, debug APK and release APK builds passed in both.
- API 35 and API 36 emulators successfully booted with TCG. Instrumentation did not execute because `:app:compileDebugAndroidTestKotlin` failed. Exact compiler diagnostic: `app/src/androidTest/java/com/example/musicplayer/ui/more/MoreScreenTest.kt:26:21 No value passed for parameter 'onHistoryClick'.`
- Corrected the Compose test invocation with the required no-op `onHistoryClick` callback. This is a test-source compile defect, not transient infrastructure; emulator startup is now working.
- Validation pending fresh push and pull_request CI for this correction. Existing test suite is not exhaustive; physical-device permission, provider/network, full navigation/player lifecycle and manual acceptance gaps remain. Preserve LIB-01..LIB-09 and CI-01 locks.


## CI-01 — hosted workflow without emulator execution (2026-12-03)

- Per the user's direction, remove the Android emulator matrix from GitHub Actions; emulator startup and instrumentation execution are not reliable on hosted runners and will be tested locally by the user.
- Keep CI useful by running the complete JVM unit-test suite, lint, debug/release APK builds, Room/serialization runtime alignment, and `:app:assembleDebugAndroidTest` so Android instrumentation test sources still compile into a test APK.
- No connected-device task, emulator action, API-level matrix, or TCG fallback remains in hosted CI.
- CI-01 remains IN_PROGRESS until fresh hosted CI runs pass. Physical-device/emulator execution remains a separate local acceptance step owned by the user.


## Phase 10: Drop 3.0.0-beta release integration — 2026-12-03

| ID | Task | Status |
|---|---|---|
| V3-01 | Set Android versionName to `3.0.0-beta` and versionCode to 4 | IMPLEMENTED — final hosted CI pending |
| V3-02 | Commit generated Room schema v3 for playback-history migration | IMPLEMENTED — snapshot sourced from successful hosted build artifact #407 |
| V3-03 | Reconcile README, context, task/lock records, changelog, release notes and agent handoff docs | IMPLEMENTED — final hosted CI pending |
| V3-04 | Merge feature branch to main as authorized beta integration | MERGED — PR #19 squash-merged as bbb1cccee6dad4197a306161c583bfa6693717e9; post-merge hosted CI #415 pending; local device acceptance remains pending |

**Release boundary:** User authorized a beta merge before local emulator/device acceptance. Keep LIB-01..LIB-09 as IMPLEMENTED / LOCAL VERIFICATION PENDING; do not call this stable or device-verified. CI-01 is complete for hosted scope only: JVM tests, lint, debug/release assembly, dependency alignment and Android instrumentation APK compilation. Emulator boot and connected instrumentation execution remain excluded by user decision.


## QUALITY-01
IMPLEMENTED / VERIFICATION PENDING: mini-player accessibility, EditorConfig and CI guardrails. TODO: full UI/lifecycle audit, Kotlin-specific static analysis compatibility, targeted regression tests. Next: inspect hosted CI and run local device acceptance.

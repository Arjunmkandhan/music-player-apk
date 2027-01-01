# Current tasks
| ID | Scope | Status |
|---|---|---|
| DL-03 | Reduce wait and transfer overhead for songs | 3.4.1-beta (11) prepared. 49 focused tests and controlled timing checks passed. Hosted CI and device checks pending. |
| DL-02 | Expose source audio formats | 3.4.0-beta (10) published at 502d192, Android CI 53155133700 passed. Device checks pending. |
| DL-01 | Faster and more reliable transfers with live statistics | 3.3.0-beta (9) published at 521bc76, Android CI 53126221689 passed. Device verification pending. |
| REL-320 | Drop 3.2.0-beta (build 8) | Signed APK and SHA-256 assets listed on GitHub. Device and policy checks remain open. |
| YT-02 | Drop local watch history and home topic | Source on main at 046c3ae; combined CI 52743990111 passed; device verification pending. |
| YT-03 | Official account library, incremental edits and remembered-channel restore | Source on main at 979b15c; CI 52743990111 passed. Physical-device acceptance and policy review before wider OAuth availability remain pending; native history/recommendations out of scope. |
| REL-310 | Drop 3.1.0-beta, build 7 | Release prepared. Verify the signed APK and checksum on the [release page](https://github.com/Arjunmkandhan/music-player-apk/releases/tag/v3.1.0-beta). Device checks pending. |
| YT-01 | YouTube sign-in, browsing and player | Merged in #26. Android CI 52713462005 passed on 06934cc. Device verification pending. |
| CONTEXT-01 | Memory-first docs, task map and cleanup | IMPLEMENTED; context-map gate passed at 74fd4b2; new head CI pending |
| CONTEXT-02 | 114 Kotlin ownership headers and bounded symbol mapper | IMPLEMENTED; context map and full hosted gate passed at 74fd4b2; new head CI pending |
| QUALITY-01 | Mini-player accessibility, CI guardrails | IMPLEMENTED / VERIFICATION PENDING |
| QUALITY-02 | Full UI/lifecycle audit, Kotlin analyzer compatibility, regression tests | PARTIAL: lifecycle collection and settings semantics implemented; new CI/device checks, remaining adaptive/accessibility audit and analyzer trial pending |
| LIB-01..09 | Local library/playlist/player beta acceptance | LOCAL DEVICE VERIFICATION PENDING |
| BATCH-00..13 | Remote playlist and batch flow | IMPLEMENTED; device/provider acceptance pending |
| BATCH-14 | Abandoned scope | OUT OF SCOPE |
| CI-01 | Hosted build scope | Passed run 48773101207 at 74fd4b2; quality changes require a fresh head run |
| STARTUP-01 | Crash immediately after opening the app | Startup safeguards and device smoke tests added. Verify the reported crash on a device and check hosted CI on the fix commit. |

Never infer current CI success from a prior SHA. Historical task boards: docs/HISTORY.md.

## Remote playlist and Browse plan

Branch `work/remote-playlists-and-browse`, based on `main` at `18cf1727ae408f6bdfa041bedfd7b3f03352f2a8`. Phases 1 and 2 have separate commits. Phases 3–5 share the final feature commit.

| Phase | Deliverable | Status |
|---|---|---|
| 1 | Reliable remote playlist downloads | Implemented; device verification pending |
| 2 | Track-first remote playlist detail | Implemented; device verification pending |
| 3 | Browse accessible storage | Implemented; device verification pending |
| 4 | File and folder management | Implemented; device verification pending |
| 5 | Video playback and Play as audio | Implemented; device verification pending |

### Findings from current `main`

- Spotify imports public playlist metadata, then uses `YouTubeTrackMatcher` to find a source for each song. Low-confidence matches enter `AWAITING_SELECTION` and require a choice. YouTube and YouTube Music entries resolve their own track URLs. Each path can fail at a different stage.
- `PlaylistBatchWorker` handles HTTP 429, 408 and 5xx explicitly. It treats other unsuccessful media responses such as 403 as generic I/O failures, and existing classification can make them terminal. Reproduce the distinction between expired stream URLs and genuinely unavailable media. Item retry deadlines and WorkManager backoff can both delay recovery. An app-level provider cooldown can remain in force when a job is resumed. Completion also updates the sync timestamp without checking manifest completeness.
- `BatchJobRepository.reconcileSyncManifest` gives additions the default audio format even when the playlist was downloaded with a different choice.
- `DynamicPlaylistDetailScreen` and `RemotePlaylistDownloadsScreen` show actions for the latest job only. A newer sync job can hide failures or pending matches from the initial import. The detail also puts maintenance, settings and job cards above the tracks.
- `BrowseScreen` gets its folders from media rows grouped by path in `SongsViewModel`. This excludes empty folders and folders containing only other file types. Browse playback uses the service-backed queue. The local route supplies audio-style controls and has no video surface.
- These are source findings. The user's live failure still needs a reproduction with public Spotify and YouTube inputs or a sanitized job error that identifies the failing stage.

### Phase 1 — Reliable remote playlist downloads

- Trace `SourceUrlClassifier` and provider parsers through `BatchJobRepository`, `PlaylistBatchWorker`, `DownloadFilePublisher` and Room registration. Reproduce one Spotify playlist and one YouTube playlist with downloadable media. Use deterministic fixtures for Spotify embed parsing, YouTube/YouTube Music pagination, Spotify match/review, stream selection and transfer errors.
- Fix evidenced failures where they originate. Verify bounded retries, `Retry-After`, fresh stream resolution when a URL has expired, cancellation and process restart. Distinguish network/cooldown, unavailable track or format, pending match, and missing or unwritable storage. Preserve staged publication, successful files, duplicate occurrences, existing single-item downloads and the 100-occurrence limit. Check that a successful transfer from a partial manifest does not advance the full-sync timestamp or archive absent tracks.
- Fix download and retry actions in the existing UI, including failed tracks and pending matches from earlier jobs. Make queueing missing tracks valid across jobs. Guard against double-enqueue and concurrent sync. Retain manual matching for ambiguous results and preserve the format chosen for the operation where it remains available.
- Verify public import, matching, interrupted transfer, rate limit, explicit retry, restart and playable output. Compare provider calls, retries and time to the first playable track for the same input. A retry must leave existing successful outputs usable and avoid duplicate files or partial media in the library.

**Phase 1 results.** The fixture for a rejected media URL uses two resolutions and transfers the complete file after the second. A repeated signed URL does not trigger a second transfer. Fixtures also cover `Retry-After`, incomplete or cancelled transfers, compatible formats, and YouTube pagination. Local verification passed with 127 JVM tests, Android lint, and debug and instrumentation APK builds. Live public probes returned a complete 16-track YouTube playlist and stream options for a public video. Spotify's sample embed supplied 50 tracks with an unknown total, so the app treats it as a partial import. End-to-end download and playback timing remains a device check.

### Phase 2 — Track-first remote playlist detail

- Use the local playlist detail as the interaction reference. Open on the playlist title, horizontal sort chips and track list. Tapping a downloaded track starts playback from that occurrence in the visible order. Keep imported tracks visible, with compact status and relevant row actions.
- Put a labelled top-left three-dot menu next to Back. Include **Sync now**, **Play downloaded tracks**, **Download missing tracks**, **Retry downloads**, and entry points for download status, settings and archive/folder repair. Make per-track match, download and retry actions reachable, including when a newer batch exists. Keep progress and errors in row status or the downloads view, with confirmation for purge.
- Match existing chip styling. Support source/custom order, Recent, Title, Album, Artist and Duration, with direction where applicable. Use available metadata and sort missing values consistently. Define Recent with a real date, such as a downloaded file's library date or a reliably stored occurrence-added time. Preserve complete, persisted custom reorder via a dedicated mode, with accessible move actions. Metadata sorting is a view and leaves custom order intact.
- Verify row tap and menu playback, sort and queue order with duplicate occurrences, reorder after reopen, and all enabled menu actions. Check a narrow screen, large text, TalkBack labels, and loading/empty states.

**Phase 2 results.** The track list opens directly, with playlist actions in the top-left overflow. Metadata sorts leave both stored orders intact. Recent uses the library date for downloaded files, and items without a value sort last in either direction. Custom reorder saves the full list of occurrence IDs. Playback starts at the tapped occurrence and preserves duplicates. All 129 JVM tests, Android lint, and debug and instrumentation APK builds passed. The compiled Compose test covers menu discovery, row playback, and custom order after reopening. Device execution, narrow-screen layout, large text and TalkBack checks are pending.

### Phase 3 — Browse accessible storage

- Give Browse its own directory state and enumerate accessible storage one level at a time off Main. Show empty folders, folders with non-media content and accessible files, including supported removable volumes. Add navigation by storage root, breadcrumb and Back. Retain search, sort, refresh, and the explicit library scan as appropriate to Browse.
- Keep indexed media actions working and make a newly discovered playable file accessible without a full-library scan. Files outside supported audio/video types appear as entries for management. Respect Android shared-storage permissions and provide an in-context way to grant access or use the indexed media view when full folder access is unavailable. See [Android shared storage access](https://developer.android.com/training/data-storage/manage-all-files).
- Verify a nested tree with empty, document-only and mixed folders, removable storage if available, `.nomedia`, large directories, permission denial/revocation and existing media actions. Opening or refreshing Browse must not require a full-library scan.

### Phase 4 — File and folder management

- Add a visible Select action and long-press selection with individual deselection, Select all in the current view, Deselect all and exit selection. Provide create folder, rename file or folder, copy/move to a chosen destination, confirmed deletion, and details. Use the Android Sharesheet for shareable files. Keep non-media files available for these actions.
- Handle name collisions, read-only roots, removable storage, cross-volume copy/move, cancellation and partial results. Prevent moving a folder into itself or a descendant. Preserve originals until a cross-volume copy completes. Reconcile the affected library paths, playlist references and managed download state while preserving IDs for files that were moved or renamed. Coordinate with active downloads and keep errors actionable.
- Verify single and bulk operations with media and documents, refresh after each mutation, file count and scope in delete confirmation, and recovery after failure or interruption. Confirm that playlists still resolve moved media and Browse reflects the actual result of every mutation.

### Phase 5 — Video playback and Play as audio

- Route a normal Browse video tap to a local Media3 video surface with picture, sound, play/pause, seeking and fullscreen controls. Attach the surface to the existing playback session and coordinate its lifecycle with the mini-player. Keep ordinary audio playback and local library queues working.
- Offer **Play as audio** in the Browse video long-press menu and its accessible row action, alongside Select. Use the item's audio track with video rendering disabled for that playback. Restore video for later normal playback and retain the original file and library type. Report videos without a playable audio track.
- Verify normal video, audio-only video, subsequent normal video, audio and video queue transitions, Back, rotation, background/foreground and playback history on-device. Run the final regression across all five phases.

**Phases 3–5 results.** Browse lists one directory at a time and supports indexed media when full file access is unavailable. File actions use selection, destination navigation and confirmed deletion. Copies stage before becoming visible. Moves update indexed file paths, playlist references, download output paths, and history while preserving media IDs. Managed download folders stay in place, and files in an active playlist download are protected. Browse opens video in the existing Media3 session, with an audio-only action scoped to the selected video. Device verification remains open.

### Verification and push cadence

- The reference toolchain is Temurin JDK 21, Android SDK 36 and Gradle 9.5.0. The checked-in wrapper points to a local Windows ZIP, so use installed Gradle. Android CI [run #526](https://github.com/Arjunmkandhan/music-player-apk/actions/runs/48350446224) passed on the branch base. The local context map and Gradle configuration smoke check (`gradle :app:tasks --all`) passed with the pinned toolchain and the workspace's HTTP proxy settings.
- Use local context-map, whitespace and relevant tests for implementation checks. The combined Phases 3–5 receive one initial hosted CI run. Hosted CI compiles instrumentation tests. Run `gradle :app:connectedDebugAndroidTest` on a device or emulator for runtime coverage.
- Phases 3–5 ship together. The final push enables this branch in the existing [Android CI workflow](https://github.com/Arjunmkandhan/music-player-apk/actions/workflows/android-ci.yml). Any correction is verified against its own pushed commit.
- The final run checks the context map, JVM tests, lint, debug/release APKs and the instrumentation APK with `gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest`. Check the outcome against the exact final commit.

## Browse playlists and VLC-style video playback

| Task | Scope | Status |
|---|---|---|
| 1 | Add selected media to a local playlist or create and add in one transaction | Implemented |
| 2 | Share the video route and map VLC for Android 3.7.2 controls to Media3 1.11.1 | Implemented |
| 3 | Fullscreen player controls, layout, and gestures | Implemented |
| 4 | Tracks, subtitles, and playback tools | Implemented for supported inputs. See capability limits below. |
| 5 | Device-dependent features and regression checks | Implemented for supported devices. See capability limits below. |

### Tasks 1–2 behavior

- Browse keeps the current selection when the picker is cancelled. It resolves supported audio and video files in Browse sort order on save. It skips folders, other files, and unavailable media. Existing playlists retain their order and ignore duplicate membership. A failed create-and-add rolls back both the playlist and its memberships.
- The shared route uses the existing service-backed player and its queue. Explicit video starts from Browse, Videos, and playlist detail open the video route. The mini-player reattaches to the active video. Once the route has shown a video, a transition to audio returns to its caller while playback continues. Browse uses the existing index to include known neighboring files and always resolves a newly discovered tapped file.
- Local verification passed with 136 JVM tests and debug and instrumentation APK builds. The new Room regression test compiled. Device execution and UI acceptance remain open. This update skips hosted CI.

### VLC capability inventory

The reference is [VLC for Android 3.7.2](https://github.com/videolan/vlc-android/tree/3.7.2) on phones. The current baseline is Drop's Media3 1.11.1 session and Android API 26–36.

| VLC control group | Implementation boundary for later tasks |
|---|---|
| Fullscreen, visibility, control and orientation locks, fit modes, seek, brightness, volume, pinch, hold-to-speed-up, and gesture tips | Video UI, window lifecycle, and Media3 commands. Keep gestures separate from the surface and restore temporary overrides when leaving it. [VLC controls](https://docs.videolan.me/vlc-user/android/3.X/en/video/video_player.html) |
| Transport, playback speed, jump, repeat, shuffle, sleep timer, A–B repeat, resume, bookmarks, and save to playlist | Public player commands handle transport and playback parameters. Range looping and timers need app scheduling. Resume and bookmarks need local persistence. Reuse the playlist picker and DAO. [Media3 player commands](https://developer.android.com/reference/kotlin/androidx/media3/common/Player) |
| Audio and subtitle tracks, file subtitles, subtitle search and history, audio/subtitle delay, video details, and chapters | Media3 provides track selection and side-loaded formats. Subtitle search needs a provider integration. Delay controls and chapter extraction need playback or container-specific validation before feature parity can be claimed. [Track selection](https://developer.android.com/media/media3/exoplayer/track-selection) · [Supported formats](https://developer.android.com/media/media3/exoplayer/supported-formats) |
| Picture-in-Picture, background or audio-only video playback, frame capture, equalizer, volume boost, passthrough, external displays, casting, 360° playback, and PIN lock | The activity and session can support native PiP on eligible devices. Audio effects bind to a supported audio session. Frame capture, remote output, passthrough, spherical rendering, and PIN behavior each need their own capability and lifecycle checks. Codec availability depends on the platform decoders. [Android PiP](https://developer.android.com/design/ui/mobile/guides/home-screen/picture-in-picture) · [Android audio effects](https://developer.android.com/reference/android/media/audiofx/AudioEffect) |


### Tasks 3–5 behavior and verification

- The shared video route has immersive controls, a seek bar, transport, aspect-fit modes, control and orientation locks, jump-to-time, brightness and volume adjustments, and gesture tips. Tap, double-tap seeking, swipe, pinch-to-fit, and temporary fast playback use a separate gesture layer. Buttons cover those playback and display adjustments.
- The video tools include audio and subtitle tracks, sidecar discovery, a document picker, subtitle history, SRT timing offsets, browser subtitle search, speed, resume position, bookmarks, reported chapter markers, A–B repeat, sleep timer, repeat, shuffle, and saving the current video to a playlist. The video session owns the timer, range loop, audio-only switch, EQ, and volume boost.
- Android devices with Picture-in-Picture support can open a PiP window from the video menu. Background audio uses the existing Media3 session. Video and audio switching preserves the queue and playhead. Frame export uses PixelCopy and the Android document picker.
- Capability limits include in-app online subtitle search, live audio delay, timing offsets for formats other than external SRT, arbitrary container chapter parsing, selectable digital passthrough, independent secondary-display or Cast playback, 360° projection, and PIN lock. Track availability, frame capture, and audio effects depend on the active decoder and output. A failed supported action reports an error.
- The full Android CI run covers JVM tests, lint, debug and release APKs, instrumentation APK compilation, and dependency alignment. Focused tests cover loop bounds, time input, gesture classification, subtitle shifting, and a real Media3 video/audio switch. Check physical-device controls, outputs and form factors separately.

## Remote playlist playback and controls follow-up

Implement in order on `work/remote-playlists-and-browse`. Each task has its own acceptance check.

| Task | Change | Acceptance |
|---|---|---|
| 1. Play downloaded Spotify matches | Trace the selected YouTube match through batch publication, Room registration and Media3 playback. Validate downloaded audio, handle previously unusable files and preserve exact local paths. | A selected match plays offline from the tapped occurrence, including titles containing URI punctuation. Unusable output offers a retry. Verify the shared YouTube path as well. |
| 2. Live remote download progress | Report throttled byte progress from the batch transfer per occurrence. Show a bar and percentage in remote downloads and track detail, with matching, transfer, processing, retry and terminal states. | Concurrent tracks advance independently. Unknown totals show bytes and an indeterminate bar. Cancellation, retry and reopening show the current state. |
| 3. Local and remote playlist sections | Put local playlists on the left and remote playlists on the right. Adapt the layout to phone widths, keep create/import reachable and show only the name and song count on each playlist row. | Tapping either kind opens its songs. Counts follow membership changes and both sections work with empty lists and large text. |
| 4. Reorder from the Custom chip | Expose the existing order editor directly in Custom on remote playlist detail and verify the equivalent path in local playlists. Provide discoverable move, save and cancel controls. | Move first, middle and last songs. Saved order survives reopening, cancel restores the previous order, duplicate occurrences stay distinct and source order is preserved. |
| 5. Video player controls and settings | Group the existing video tools by playback, display, audio and subtitles. Keep frequent transport actions on the overlay and show active settings and device-dependent availability. | Verify all existing supported actions remain reachable in portrait and landscape, with large text and TalkBack, and preserve the queue and playhead while changing settings. |

**Task 1 implemented, device verification pending.** A Spotify occurrence keeps its selected YouTube match on retry. Remote batches request direct files, require an audio sample before registration, and atomically replace an invalid managed output after a successful retry. Detail and download counts use the same audio check. Previously invalid tracks offer **Download again**. Media3 receives an encoded local file URI and reports playback errors.

Local checks passed with 141 JVM tests, debug app and instrumentation APK builds, and Android lint (0 errors, 64 warnings). The offline instrumentation regression exercises Room registration and Media3 playback from a path containing `#` and `%`. No device was connected to execute it.

**Tasks 2–4 implemented, device verification pending.**

- Remote download cards show active transfers by default and let users expand all track statuses. Playlist detail and track actions also show live progress. A known length gives a percentage. An unknown length gives bytes and an indeterminate bar. Separate video and audio transfers show their own progress before processing. Room continues to own durable job and retry state.
- Playlists shows Local on the left and Remote on the right on wide layouts, with tabs at narrower widths. Rows display the playlist name and current song count. Remote counts include active imported occurrences, including tracks awaiting download.
- The Custom chip opens a reorder draft on both detail screens when there are at least two tracks. Move controls edit the draft. Save commits the complete order, and Cancel restores the previous view. Remote duplicates retain their occurrence IDs and the provider's source order is preserved.

**Task 5 implemented.** Video settings are grouped under Playback, Display, Audio and Subtitles. The video overlay keeps direct transport, fullscreen and subtitle controls. Settings show the current speed, repeat and shuffle modes, brightness, volume, selected tracks, active sleep timer and audio effects. Unsupported actions show an availability reason where the current video or device can determine one.

The Media3 session retains ownership of the queue and runtime settings. The Android instrumentation regression exercises settings navigation and verifies that changing display fit and speed preserves the queue and position. The full Android CI workflow verifies the branch with JVM tests, lint, dependency alignment, and debug, release and instrumentation APK builds.

## Quality-02 lifecycle and accessibility pass (2026-12-11)

- Migrated remaining directly collected UI flows in 14 root/screen/player files to lifecycle-aware collection. Mini/full player position polling and remote retry countdown suspend below STARTED; the background Media3 session, playback history collector and WorkManager jobs remain independent of UI visibility.
- Settings theme options expose a single radio action and switches expose a single labelled toggle action with minimum 48dp rows. Added a Compose regression for theme selection, stopped collection and restart catch-up.
- Prior head `74fd4b2`: [Android CI run 48773101207](https://github.com/Arjunmkandhan/music-player-apk/actions/runs/48773101207) passed all hosted steps. Lifecycle commit `587687f` triggered [run 48785226609](https://github.com/Arjunmkandhan/music-player-apk/actions/runs/48785226609); it was in progress at inspection. New final commit needs its own hosted check.
- Device/provider tests, physical video/audio controls, narrow/large-text and TalkBack sweeps, and a compatible additional Kotlin analyzer trial remain open. Do not treat a compiled instrumentation APK as executed coverage or reopen historical/out-of-scope release gates.

## UI design branch integration (2026-12-11)

Source `fix/-ui-design` at `171821e`; target baseline `main` at `c9f0708`. Integrated on `fix/ui-design-integration` by porting changes into the newer architecture, not replacing main with the older branch.

| ID | Integration scope | Status |
|---|---|---|
| UIX-01 | Persisted, reorderable sort chips and direction; retain current custom reorder contracts | Implemented; CI and device validation pending |
| UIX-02 | Long-press selection across library, playlist lists/details, and Browse; keep visible select actions and video actions | Implemented; CI and device validation pending |
| UIX-03/04 | Narrow swipeable playlist pager, wide two-column layout, optional grid, real artwork mosaics, remote actions, safe deletion and section Back handling | Implemented; CI and device validation pending |
| UIX-05/06 | Full-screen Now Playing dialog with header swipe and shared animated progress; retain video route, service queue and lifecycle collection | Implemented; CI and device validation pending |
| UIX-07/08 | Additive Room v3→v4 metadata, video resolution, modified timestamps, DAO artwork and transactional deletion; focused tests | Implemented; CI/schema export and device validation pending |

The old branch's documentation history remains in its original ref. Existing remote progress, playback recovery, storage operations, Custom order editor and all video settings stay on the newer main architecture. CI serializes Room KSP work to avoid a v4 schema-export race. Device acceptance remains open.

## APK distribution
- See [current downloads](README.md#download-apk) and the [release procedure](docs/RELEASING.md). Android CI signs eligible main builds with the persistent certificate. Physical device checks remain pending.

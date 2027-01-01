# Engineering log
Earlier chronological entries are unchanged in Git at ea0da78dd9c2c1ebe9869b21f0451507933727da; see docs/HISTORY.md. Append short entries here, not raw logs.

## 2026-12-09 IST | ChatGPT GPT-6.2 | CONTEXT-01
- Branch: fix/engineering-quality-and-ui; commit: this documentation/mapping commit.
- Changes: compact startup, memory files, task map skill/script, current task/lock boards, historical index; retired duplicate documents.
- Verification: inspected Git tree and relevant documentation; mapping/Gradle runtime checks pending.
- Next: python scripts/context_map.py --check; inspect current CI; continue comment-only source mapping and QUALITY-02.

## 2026-12-09 IST | ChatGPT GPT-6.2 | CONTEXT-02
- Branch: fix/engineering-quality-and-ui; comment commits 29dcb7a, 2d303ae, 851478e, 27092d0, 5d3da82, d321c20, 14bbf07, d67fa8c.
- Changes: ownership header in every tracked Kotlin file (83 production, 21 JVM, 10 instrumentation); preserve existing comments and executable source. Enhanced scripts/context_map.py, memory, task skill, CI and quality docs.
- Verification: Git tree inventory comparison confirmed all 114 Kotlin files updated, no other Android files changed; per-file insertion reversal equals original fetched text. Python mapper compiled and passed synthetic Git checkout positive/negative stale-map tests; full repository CI/device execution pending.
- Next: run context map check in real checkout; review CI and continue targeted QUALITY-02 work.

## 2026-12-09 IST | Codex GPT-6 | Remote playlists and Browse planning

- Branch `work/remote-playlists-and-browse` from `main` at `18cf172`. Added the five-phase plan in TASKS.md and updated coordination and handoff.
- Reviewed the current Markdown, source paths, tests and Android CI triggers. The base context-map check passed and existing hosted run #526 succeeded for `18cf172`.
- Verified the matching Temurin JDK 21, Gradle 9.5.0 and Android SDK 36 toolchain with `gradle :app:tasks --all`. The workspace proxy settings resolved Gradle's dependency access. The smoke check listed tasks without running an Android build.
- Live provider failure still needs reproduction. Implementation is pending the user's instruction to continue.

## 2026-12-09 IST | Codex GPT-6 | Remote playlists and Browse phase 1

- Branch `work/remote-playlists-and-browse`, Phase 1 commit. Updated provider import, batch transfer and recovery, playlist download actions, and their tests.
- Passed `python3 scripts/context_map.py --check`, `git diff --cached --check`, and Gradle `:app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` with 127 JVM tests and zero failures. A concurrent lint attempt hit a Kotlin analysis error. The final bounded-worker run passed.
- Public probes returned 16 YouTube tracks, available YouTube video/audio streams, and a partial 50-track Spotify embed. Device instrumentation, real download and playback, and time to the first playable track are pending. Hosted CI is deferred until phase 5.

## 2026-12-09 IST | Codex GPT-6 | Remote playlists and Browse phase 2

- Branch `work/remote-playlists-and-browse`, Phase 2 commit. Added the track-first remote detail, top-left playlist actions, metadata sorting, persisted reorder, and regression coverage.
- Passed `python3 scripts/context_map.py --check`, `git diff --cached --check`, and Gradle `:app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` with 129 JVM tests and zero failures.
- Device execution of Compose tests, narrow layouts, large text and TalkBack remain pending. Hosted CI is deferred until phase 5.

## 2026-12-10 IST | Codex GPT-6 | Remote playlists and Browse phases 3–5

- Branch `work/remote-playlists-and-browse`, combined implementation commit. Added directory browsing, file and folder operations, protected download paths, Media3 video and per-item audio-only playback.
- Local context mapping, whitespace checks, 136 JVM tests and the debug APK passed. The final push runs Android CI for lint, debug and release APKs, and instrumentation compilation.
- Device checks include removable storage, permission changes, playback mode transitions and rotation.

## 2026-12-10 IST | Codex GPT-6 | Startup crash investigation

- Branch `work/remote-playlists-and-browse`, startup fix after `069ce6c`. Registered a concrete Browse file-sharing provider, deferred Browse initialization until navigation, and handled media index read failures in Browse. Added launcher, recreation and provider instrumentation checks.
- `python3 scripts/context_map.py --check` and `git diff --cached --check` passed. Hosted Android CI verifies the fix commit. The reported device crash had no runtime trace to identify the failing component.

## 2026-12-10 IST | Codex GPT-6 | Browse playlists and video route tasks 1–2

- Branch `work/remote-playlists-and-browse`, combined implementation after `f419570`. Added the Browse playlist picker, atomic create-and-add, shared video routing, and the VLC capability inventory.
- Passed `python3 scripts/context_map.py --check`, `git diff --cached --check`, and local Gradle `:app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest` with 136 JVM tests and zero failures. Verified available controls against the installed Media3 1.11.1 classes.
- The new Room rollback test compiled. Device testing remains open. Hosted CI is skipped for this commit at the user's request.


## 2026-12-10 IST | Codex GPT-6 | VLC-style video tasks 3–5

- Branch `work/remote-playlists-and-browse`, combined implementation after `de7a1ec`. Added immersive video controls, track and subtitle tools, switchable playback modes, device outputs supported by the current engine, and focused coverage.
- Local debug and instrumentation APKs built and 140 JVM tests passed. The pushed commit runs the full Android CI workflow. The test fixture contains a generated eight-second MP4 with audio and video.
- See TASKS.md for capability limits and per-device checks.

## 2026-12-11 IST | Codex GPT-6 | Remote playlist follow-up task 1

- Branch `work/remote-playlists-and-browse`, implementation following plan commit `c462cc3`. Changes cover the batch worker, publisher, registration, remote UI, Media3 file URIs, and playback error feedback.
- `python3 scripts/context_map.py --check` and `git diff --cached --check` passed. Local Gradle 9.5.0 passed `:app:testDebugUnitTest :app:assembleDebugAndroidTest :app:assembleDebug :app:lintDebug` with 141 JVM tests and 0 lint errors (64 warnings). The initial Gradle daemon exited during dexing. A single-worker rerun completed.
- Hosted CI skipped by request. No device was connected for the Spotify offline playback regression. Task 2 is per-track live download progress.

## 2026-12-11 IST | Codex gpt-6.2-sol | Remote playlist follow-up tasks 2–4

- Branch `work/remote-playlists-and-browse`. Task 2 (`791a35a`) streams per-item WorkManager progress into remote download and track screens. Task 3 (`663c873`) consolidates the playlist overview with live Room counts. Task 4 (this commit) opens the custom-order editor from both playlist details.
- `python3 scripts/context_map.py --check` and `git diff --cached --check` passed. Local Gradle 9.5.0 passed `:app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` with 143 JVM tests, both debug APKs, and 0 lint errors (68 warnings).
- No Android device was connected. Instrumentation coverage for playlist navigation, counts, and order changes compiled. Hosted CI is skipped by request. Task 5 is the remaining video player UI work.

## 2026-12-11 IST | Codex gpt-6.2-sol | Remote playlist follow-up task 5

- Branch `work/remote-playlists-and-browse`, video settings implementation commit after `f8829f1`. Grouped the video controls, added accessible setting rows and level sliders, and read active options through the Media3 session.
- `python3 scripts/context_map.py --check` and `git diff --cached --check` passed. Android CI is enabled for this commit. Added real-session sleep timer checks and a Compose settings regression for queue and playhead preservation.

- Android CI run #530 passed on `b3ce17f`, including JVM tests, lint, dependency alignment and all APK builds. A separate API 35 emulator run exposed continuous settings recomposition while the sleep timer was off. Refreshed Media3 settings on changes, limited countdown updates to the timer UI and made the device test scroll each settings row into view. The follow-up commit triggers a full CI run.

- Android CI run #531 passed on `1122fdc`. The emulator also exposed a race in the playback regression fixture. Both video tests now observe a ready, paused player and a completed seek before measuring whether settings preserve the playhead.

- Android CI run #532 passed on `6ed69f8`. The API 35 emulator passed the portrait settings regression. The targeted playback regression then isolated an audio-only restoration failure. The controller now uses the Media3 renderer's disabled video-track state for the video surface and when replacing the active file path. Playback and CI are rerun for this commit.

## 2026-12-11 IST | ChatGPT GPT-6.2 | QUALITY-02 lifecycle pass
- Branch `work/remote-playlists-and-browse`; ownership claim `f8877c8`, lifecycle code `587687f`, settings semantics and regression in this commit. Migrated 14 files; preserved playback history, session and download ownership.
- Read all 26 Markdown paths for task/status evidence; prior exact head `74fd4b2` passed hosted run 48773101207 (context map, whitespace, dependency alignment, JVM tests, lint and all APK builds). New lifecycle run 48785226609 was in progress at inspection; final commit needs fresh CI. Source edits checked for expected replacements; no local Gradle or Android runtime execution in this connector session.
- Remaining: execute device/provider acceptance; audit adaptive layouts and remaining accessibility, trial Kotlin analyzer with pinned toolchain. No main changes, no force push.

## 2026-12-11 IST | ChatGPT GPT-6.2 | UIX integration
- Main baseline `c9f0708`; actual UI source branch `fix/-ui-design` at `171821e` (127 unique commits). Integration commits `9c5d0f1`, `618bff2`, `d9e84c2`, `aa4565d` and this commit port the branch's UI and metadata changes into current main. No old screen replacement, no force push.
- Preserve direct-file Browse, shared Media3 video and remote track progress, existing occurrence identities and local Custom editor. Use additive v3→v4 migration and serialized CI; new and existing regression sources retained. Hosted full run triggered by this final integration commit; no local Android SDK or emulator in connector environment. Device/provider acceptance remains pending.

## 2026-12-11 IST | ChatGPT GPT-6.2 | APK release distribution
- Baseline main `7024ce0` CI run 48789181993 passed. Repository had no GitHub Releases. Add top-of-README download/version links, current beta notes, historical release distinction and a main-only publication job after full CI. Sign exact CI APK, verify checksum/version, preserve previous assets. Persistent signing secrets recommended; first beta permits one-time key with reinstall warning. New workflow verification pending.

- 2026-12-29 IST | Codex GPT-6 | YT-01 | feature/youtube-account-player, parent dcf575e, commit pending | ui/youtube, data/youtube, Gradle catalog/app, tests, docs and index. Added Play services authorization for read-only channel access and AndroidX Browser for independent account access. Existing versions, download workers and shared models unchanged. Inventory, context map, 7 index tests and staged whitespace checks passed. Android CI pending. Native OAuth registration, provider and device checks remain open.
- 2026-12-29 IST | Codex GPT-6 | YT-01 | feature/youtube-account-player, 8f225ee passed Android CI 52549537330 (JVM, lint, debug, release and instrumentation APK). Follow-up pending on ui/youtube and YouTubeVideoCardTest: no profile image caching, lifecycle and consent cancellation, local audio pause on actual playback. Inventory, context map, 7 index tests and whitespace passed. Rerun CI on final head. OAuth registration and device checks remain open.
- 2026-12-30 IST | Codex GPT-6 | YT-01 integration | feature/youtube-account-player e1bc2f9 + local-sync e3a8057 | Verified identical local-sync and cad5a2b trees and a clean merge with no app changes relative to e1bc2f9. Updated task, lock and handoff. Android CI 52551097802 passed on e1bc2f9. See PR #26 and main for merged CI. OAuth and device checks remain open.
- 2026-12-30 IST | Codex GPT-6 | REL-310 | prepare/3.1.0-beta, parent 06934cc | Prepared build 7 for the compatible YouTube feature update. Updated Gradle metadata, README, release notes, versioning guide, task records and inventory. Index, context map, seven index tests and whitespace checks passed. Verify main CI and signed release assets on GitHub. Device upgrade and OAuth checks remain open.

## 2026-12-30 IST | ChatGPT GPT-6.2 | YT-02 and YT-03
- Branch: main; local discovery 046c3ae, account and documentation changes in this commit. User explicitly authorized direct main work.
- Added local SQLite history and chosen home topic; documented account library/paged uploads, playlist writes, subscriptions, ratings, remembered-channel verification and token renewal. Focused tests and exact source-blob inventory updated. OAuth setup guide and README development status updated; release 3.1.0-beta assets preserved.
- Validation: inspected source, official API documentation, existing release and workflow. Shell clone DNS failed; no local Gradle/Android SDK. Android CI 52741708080 started for 046c3ae; exact final-head CI and physical-device OAuth not yet verified.
- Next: inspect full CI at final head, run connected tests, resolve YouTube API developer-policy conflict with legacy extraction/download path and verify OAuth before version bump/public release (proposed 3.2.0-beta build 8).

## 2026-12-30 IST | ChatGPT GPT-6.2 | REL-320
- Branch main; user explicitly requested beta release. Version 3.2.0-beta, code 8; README and account/release docs, index and task records updated; no app logic or signing workflow changes.
- Evidence: feature CI run 52743990111 on 979b15c completed successfully; its publishing step skipped existing version 3.1.0-beta. New release commit requires its own CI, signature and asset checks. Real device OAuth/upgrade and policy review are unresolved; no public OAuth approval claimed.

## 2027-01-01 IST | Codex GPT-6 | DL-01
- main based on 4bb57af, feat(downloads) for 3.3.0-beta (9). Workers, direct formats, progress UI, tests, release docs and index. No schema, dependency, signing or permission changes.
- Four recovery cases failed on the old transfer path. The final isolated Kotlin/JUnit run passed 38 tests including cancellation, range validation and 100-entry dispatch. The harness used the app user-agent constant without the NewPipe bridge. Seven index tests, inventory, parser, context map and whitespace gates passed. Android CI, signed assets and device/provider acceptance require separate verification.

## 2027-01-01 IST | Codex GPT-6 | DL-02
- main based on 521bc76, feat(downloads) for 3.4.0-beta (10). Audio stream mapping, file types, playlist checks, format UI, tests, release documentation and index.
- Local Kotlin/JUnit run with NewPipe 0.26.5 passed 44 tests. Seven index tests, inventory, context map and whitespace checks passed. Hosted Android CI and device/provider verification tracked separately.

## 2027-01-01 IST | Codex GPT-6 | DL-03
- main based on 502d192, perf(downloads) for 3.4.1-beta (11). Transfer and worker code, cleanup, tests, release metadata, docs and index.
- 49 focused JVM tests passed. The controlled per-response timing check in BATCH_ARCHITECTURE.md verified byte equality. Hosted Android CI and physical device checks tracked separately.

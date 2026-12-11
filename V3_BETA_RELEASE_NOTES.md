# Drop 3.0.0-beta — Release Notes

- **Android version name:** `3.0.0-beta`
- **Android version code:** `4`
- **Release channel:** Beta / private-use sideload
- **Database schema:** Room v4 (current integration; earlier v3 history below)
- **Stability:** Not a stable release; local emulator/device acceptance is pending.

## Highlights

### Remote and dynamic playlists
- Public YouTube, YouTube Music and Spotify playlist import without provider sign-in.
- Manifest preview, download configuration, ranked YouTube matching for Spotify tracks, per-item progress and manual candidate selection.
- Durable batch jobs with bounded transfers, serialized extraction, retry/backoff, provider cooldown, cancellation and restart recovery.
- Separate source order, custom order and metadata sorting; playback queues follow the displayed playlist occurrence sequence.
- Explicit remote sync, safe archive handling, confirmation-based purge and folder-integrity recovery.

### Local library and playback
- Bulk selection and add-to-playlist for Songs and Videos; playlist membership removal does not delete media files.
- Persisted sorting/custom ordering, shuffle-aware queue reconciliation and accessible fast scrolling.
- Audio/video playback history, grouped by day, with clear-history support.
- Existing local scanning, background playback, YouTube browsing and single-item download behavior retained.

## Database migration

Room schema v3 adds `playback_history` and indexes through additive `MIGRATION_2_3`. The generated snapshot is checked in at `app/schemas/com.example.musicplayer.data.local.AppDatabase/3.json`.

## Hosted CI and manual verification

Hosted CI runs JVM unit tests, lint, debug/release APK builds, Room/serialization dependency alignment and Android instrumentation APK compilation. It does not launch emulators or execute connected instrumentation tests. Runs #407/#408 passed on the preceding workflow commit; the final beta commit requires fresh hosted CI.

The user will install the APK and perform emulator/device testing locally. Verify first launch and Room upgrade from v2, storage permissions/scanning, playback/queue behavior, remote playlist import/sync/download/retry/cancel/archive flows, playback history and navigation. Report defects before considering a stable release.

**Historical beta merge note:** this was not stable-release certification. Current distribution is documented below.


## Integration status — 2026-12-03

PR #19 was squash-merged into `main` as commit `bbb1cccee6dad4197a306161c583bfa6693717e9`. Main-branch hosted CI run #415 is pending. The user authorized this beta merge before local emulator/device acceptance; those checks remain outstanding. Do not treat the merge as stable-release certification.

## Current downloadable beta — 2026-12-11

See [current release notes](docs/releases/3.0.0-beta.md) and [GitHub Releases](https://github.com/Arjunmkandhan/music-player-apk/releases). The current integration adds Room v4 video metadata and playlist timestamps, the UI overhaul, and expanded Browse/video/remote progress features. Main run 48789181993 passed; release publication requires its own passing CI and signature checks. Device acceptance remains pending.

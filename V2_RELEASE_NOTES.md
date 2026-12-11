# MusicPlayer2 v2.0.0 — Candidate Notes

Private-use v2.0.0 candidate for local build/device validation before the user merges it into main.

## Library scanning

- Pull down on Songs, Browse, or Videos to run Quick Scan over common folders: Music, Podcasts, Ringtones, Alarms, Notifications, Audiobooks, Recordings, Sounds, Download, Movies, DCIM, and known WhatsApp/Telegram media locations.
- Tap the refresh icon or Full Scan action to recursively scan all accessible shared storage, including custom and .nomedia folders.
- Quick scan never deletes database entries outside its partial scope.
- Full scan only removes missing entries for media types the current permission state allowed it to scan. Existing files in skipped/unreadable directories are retained.
- When Scan on Startup is enabled, the first successful startup scan is full; subsequent automatic startup scans are quick. Explicit Full Scan always performs a full scan.

## Reliability and data

- Downloads are staged in hidden temporary files and become visible under final filenames only after successful transfer/mux.
- Interrupted/cancelled transfers do not publish partial media. Transient network failures receive bounded automatic retries.
- Old abandoned temporary download files are cleaned after seven days.
- Room schema export is enabled and the generated v1 schema baseline is committed under app/schemas/com.example.musicplayer.data.local.AppDatabase/1.json.
- Backup includes only durable app settings. Device-specific media paths, playlist database state, and transient signed retry URLs are excluded.
- Playlist reorder validates the complete track permutation before changing positions.
- PlayerController releases pending MediaController connections and reconstructs the queue from the service timeline after reconnecting.

## Build and verification

- App version: 2.0.0, versionCode 2.
- GitHub Actions runs JVM tests, lint, debug assembly, and release assembly using Gradle 9.5.0 installed directly in CI.
- The checked-in Gradle wrapper local file URL is intentionally unchanged per user instruction.
- This is not yet a certified stable release: CI and the user's local build/device acceptance must pass first.


---

## Historical status — superseded by Drop 3.0.0-beta

These notes describe the earlier v2.0.0 stabilization candidate and are retained as historical release documentation. The current branch's beta release is documented in `V3_BETA_RELEASE_NOTES.md`, with Android versionName `3.0.0-beta`, versionCode 4 and Room schema v3. Do not treat this v2 note as the current app version.

No historical v2 APK is published in this repository at the time of release-process introduction. See [all published releases](https://github.com/Arjunmkandhan/music-player-apk/releases) for available binaries.

# Handoff
- Goal: improve remote playlist downloads and detail, then add storage browsing, file management and video playback.
- Completed: Phase 1 on `work/remote-playlists-and-browse`. Batch transfers refresh rejected URLs once, respect cooldowns, and recover missing tracks. Playlist actions resolve the latest job item for each occurrence across jobs.
- Verification: 127 JVM tests, lint, debug and instrumentation APK builds passed. Public YouTube playlist and stream extraction worked. Spotify embed supplied a partial manifest. Android device playback, lifecycle recovery and throughput acceptance remain open.
- Constraints: keep the app working after each phase. Dispatch the full hosted run after phase 5. Preserve Room schema, scanner, single-download and unrelated playback behavior.
- Next: Phase 2 uses TASKS.md to move playlist actions into the top-left menu and make the track list, sorting and reorder the primary interaction.

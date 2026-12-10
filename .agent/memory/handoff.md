# Handoff
- Goal: restore reliable launch after the five remote playlist and Browse phases on `work/remote-playlists-and-browse`.
- Completed: Browse sharing uses an app-owned FileProvider. Browse initializes on route entry and handles media index read failures in the indexed fallback. AppStartupTest covers launcher resume, recreation, and a Sharesheet URI read.
- Constraints: preserve the Room schema and existing playlist, playback, and shared-storage contracts. Preserve the provider authority and private URI grants.
- Open checks: the reported device crash had no stack trace. Check Android CI against the fix commit and run AppStartupTest on a device or emulator. Other phase acceptance checks remain in TASKS.md.
- Next: if the crash persists on the fix commit, capture `adb logcat -b crash -d` immediately after launch and inspect the first application frame and exception cause.

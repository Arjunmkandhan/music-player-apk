# Handoff

- Goal: five remote playlist and video UI improvements on `work/remote-playlists-and-browse`. Scope and acceptance checks are in the final section of TASKS.md.
- Implemented task 1: batch downloads request direct files, validate local audio before reuse and publication, and can replace invalid legacy outputs on retry. The player encodes file paths and reports playback errors.
- Local verification: the JVM suite passed 141 tests. The debug app and instrumentation APKs built. Runtime acceptance for manually matched Spotify and existing YouTube downloads needs an Android device.
- Keep the existing Room schema, explicit sync and selected-match retry behavior. Hosted CI is deferred at the user's request.
- Next: task 2. Trace byte counts from BatchMediaTransfer through PlaylistBatchWorker into the remote download and detail screens. Exercise concurrent downloads and unknown content length.

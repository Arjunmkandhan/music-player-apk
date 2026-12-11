# Handoff

- Goal: ship the five playlist and video UI improvements on `work/remote-playlists-and-browse`.
- All five tasks are implemented. Video settings are grouped by Playback, Display, Audio and Subtitles. The Media3 session reports its active settings, and the video overlay keeps direct transport and subtitle controls.
- Keep Room migrations, playlist occurrence identities, the existing playback session and explicit remote sync. See TASKS.md and the Android CI workflow for checks.
- Verify the latest branch commit in Android CI. Device checks cover playback, concurrent remote downloads and retry, accessibility at larger text sizes, and hardware-dependent PiP, capture and audio effects.
- Next: for any failing run, inspect the failing job and exact SHA, reproduce locally, then rerun the patched head.

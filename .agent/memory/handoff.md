# Handoff

- Goal: five playlist and video UI improvements on `work/remote-playlists-and-browse`. Acceptance checks are in the final section of TASKS.md.
- Tasks 1–4 are implemented. Live remote progress comes from WorkManager with Room for durable state. Playlists has adaptive Local and Remote sections. Both detail screens open a draft editor from Custom, with transactional save and cancel.
- Keep Room migrations, playlist occurrence identities, the existing playback session and explicit remote sync. Hosted CI was skipped at the user's request.
- On-device checks pending: Spotify match playback, concurrent remote downloads and retry, wide and narrow layouts at larger font sizes, and reorder with TalkBack. See LOGS.md for local verification.
- Next: Task 5, when requested. Trace the current video menu, overlays, dialogs and active settings from LocalVideoScreen.kt. Group controls by playback, display, audio and subtitles and retain device-dependent features.

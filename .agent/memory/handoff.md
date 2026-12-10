# Handoff
- Goal: add Browse playlist saving and a shared video player without changing ownership of the playback session.
- Completed: tasks 1–2 on `work/remote-playlists-and-browse`. Browse saves selections with PlaylistPicker and PlaylistDao. AppNavGraph opens LocalVideoScreen for video playback from Browse, Videos, and playlists. It continues using the service-backed player.
- Constraints: preserve Room schemas, the startup fix, Browse permission and provider behavior, and existing playback and download contracts.
- Open checks: device acceptance for playlist picking and route transitions. TASKS.md records the Media3 1.11.1 capability inventory and remaining VLC-style tasks.
- Next authorized task when requested: Task 3, fullscreen player controls and gestures on the shared route.

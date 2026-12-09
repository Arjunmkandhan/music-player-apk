# Remote playlists and batch downloads
Entry: ui/linkimport, ui/dynamicplaylists. Map: .agent/memory/project-map.md.
Flow: SourceUrlClassifier -> provider manifest parser -> BatchJobRepository -> Room BatchJobDao/DynamicPlaylistDao -> PlaylistBatchWorker -> DownloadFilePublisher -> BatchMediaRegistrationRepository.
Spotify tracks use YouTubeTrackMatcher; candidate resolution/expiring streams happen just in time. Single-file downloads remain separate.
Sync, archive/purge and integrity recovery have separate repositories. See gotchas for non-destructive partial-manifest behavior, explicit sync and ordering invariants.
Use corresponding parser/matcher/publisher JVM tests and download/migration instrumentation tests. BATCH-00..13 implemented; BATCH-14 out of scope. Device verification remains pending.
Full persistence tables, state transitions and decision history: docs/HISTORY.md.

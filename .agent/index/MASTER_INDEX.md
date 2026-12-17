# Drop repository intelligence index

Read one relevant feature file, then verify actual source. Never load all JSON or historical audits. Test and dependency candidates are not verified coverage or resolved calls.

| Feature | Map |
| --- | --- |
| Startup, permissions and navigation | [startup](features/startup.json) |
| Local library, scanning and songs | [library](features/library.json) |
| Browse and file operations | [browse](features/browse.json) |
| Ordinary playlists and ordering | [playlists](features/playlists.json) |
| Live folder-backed playlists | [local-sync](features/local-sync.json) |
| Audio playback, queue and history | [playback](features/playback.json) |
| Local video playback and controls | [video](features/video.json) |
| YouTube browsing and playback | [youtube](features/youtube.json) |
| Public link and playlist import | [import](features/import.json) |
| Single and batch downloads | [downloads](features/downloads.json) |
| Remote playlist synchronization and recovery | [remote-playlists](features/remote-playlists.json) |
| Room persistence and migrations | [database](features/database.json) |
| Settings, theme and common UI | [settings-ui](features/settings-ui.json) |
| Build, resources, CI and signing | [build-release](features/build-release.json) |
| Agent instructions and engineering workflow | [agent-workflow](features/agent-workflow.json) |

- [Complete file/directory inventory and source fingerprints](FILE_INDEX.json)
- [Commands, maintenance and limitations](README.md)
- [Architecture](../../ARCHITECTURE.md), [constraints](../memory/gotchas.md), [handoff](../memory/handoff.md)
- Query: python3 scripts/repository_index.py feature local-sync
- Before completing changes, update affected feature contracts, regenerate inventory, and run index checks.

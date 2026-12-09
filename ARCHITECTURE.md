# Architecture
Current feature ownership and entry points: [.agent/memory/project-map.md](.agent/memory/project-map.md).
Compose -> ViewModel/state owner -> repository/controller -> Room, Media3, provider adapters or WorkManager. Source is authoritative.
- Local scanning and media persistence are separate from playback and download execution.
- Playback service owns Media3; controller exposes state and queue operations.
- Remote import parses manifests, matches tracks, persists durable jobs and delegates bounded execution to batch worker.
- UI feature directories own routes/screens; reusable components and theme are shared.
For detailed original architecture/contract diagrams see [history](docs/HISTORY.md). For batch invariants read [BATCH_ARCHITECTURE.md](BATCH_ARCHITECTURE.md).

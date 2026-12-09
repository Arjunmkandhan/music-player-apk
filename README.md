# Drop — Android Music Player
Native Kotlin/Jetpack Compose music and video player for private sideloading. Version 3.0.0-beta (code 4), Android 8+ (API 26); compile/target API 36. Beta, not stable.
## Features
- Local audio/video library, folder browsing, search/sort, Quick and Full Scan.
- Background Media3 playback, queue, shuffle/repeat, playlists and history.
- YouTube browse, playback and multi-format downloads; public link import and durable dynamic playlist batch jobs.
- Explicit remote sync, safe archive/purge and recovery; provider support is best-effort.
## Build
Clone the repository, open in Android Studio, use JDK 21 and Android SDK 36. The checked-in wrapper intentionally uses a machine-local Windows ZIP; configure that locally or use installed Gradle 9.5.0.
```sh
gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
gradle :app:assembleRelease :app:assembleDebugAndroidTest
```
Install the debug APK from app/build/outputs/apk/debug/. Allow storage access as needed; Quick Scan does not delete out-of-scope rows. Full Scan includes accessible custom folders. Connected tests run on your local device only.
## Navigation for contributors
- [AGENTS.md](AGENTS.md): memory-first agent workflow.
- [Project map](.agent/memory/project-map.md): entry points and ownership.
- [Architecture](ARCHITECTURE.md) / [batch](BATCH_ARCHITECTURE.md): subsystem overview.
- [Quality gates](docs/ENGINEERING_QUALITY.md) / [history](docs/HISTORY.md): verification and prior decisions.
## Verification
Hosted CI runs JVM tests, lint, debug/release and instrumentation APK compilation; device/provider acceptance remains pending. No stable release certification. Use media only when authorized.

# Drop — Android Music Player

## Download APK

**Upcoming beta:** [3.0.1-beta (build 5)](docs/releases/3.0.1-beta.md) — includes the playlist removal and startup compatibility fixes. Check [GitHub Releases](https://github.com/Arjunmkandhan/music-player-apk/releases) for the signed APK once CI publishes it; the existing 3.0.0-beta download remains available below.

[![Download Drop 3.0.0-beta APK](https://img.shields.io/badge/Download_APK-3.0.0--beta-2E7D32?style=for-the-badge&logo=android&logoColor=white)](https://github.com/Arjunmkandhan/music-player-apk/releases/download/v3.0.0-beta/drop.apk)

**[Download current beta APK](https://github.com/Arjunmkandhan/music-player-apk/releases/download/v3.0.0-beta/drop.apk)** · [All releases and older APKs](https://github.com/Arjunmkandhan/music-player-apk/releases) · [Release notes](docs/releases/3.0.0-beta.md)

| Version | Android requirement | Channel | Download |
| --- | --- | --- | --- |
| 3.0.1-beta (build 5) | Android 8.0+ (API 26) | Beta | [Release page (when published)](https://github.com/Arjunmkandhan/music-player-apk/releases/tag/v3.0.1-beta) · [Notes](docs/releases/3.0.1-beta.md) |
| 3.0.0-beta (build 4) | Android 8.0+ (API 26) | Beta | [APK](https://github.com/Arjunmkandhan/music-player-apk/releases/download/v3.0.0-beta/drop.apk) · [SHA-256](https://github.com/Arjunmkandhan/music-player-apk/releases/download/v3.0.0-beta/drop.apk.sha256) |
| 2.0.0 | Historical candidate | Source/notes only | [Notes](V2_RELEASE_NOTES.md) |

APK downloads become available when the corresponding GitHub Release is published by CI. If a direct link returns 404, check [Releases](https://github.com/Arjunmkandhan/music-player-apk/releases) or [Android CI](https://github.com/Arjunmkandhan/music-player-apk/actions/workflows/android-ci.yml). Previous published APKs remain in their individual release pages; historical notes do not imply a downloadable binary.

### Install on Android

1. Download **drop.apk** from the release page (not Source code.zip or the CI reports).
2. Open the APK. If prompted, allow your browser or file manager to install unknown apps.
3. Install Drop, open it and grant only the storage/media permissions you need.
4. You can turn off the unknown-app installation permission afterward.

Verify the checksum against the release's `drop.apk.sha256` file if desired. If Android rejects an upgrade because the signing certificate differs (including older local/debug builds), back up your app data and playlists before uninstalling; uninstalling may erase local app data. Older APKs may not be able to read a newer database.

## About

Native Kotlin/Jetpack Compose music and video player for Android. Current source version: **3.0.1-beta**, version code **5**, Room schema **4**, compile/target API 36. Beta quality; not certified stable.

## Features

- Local audio/video library, storage browsing and file management, search/sort, Quick and Full Scan.
- Background Media3 playback, playlists, queue, shuffle/repeat, history and full-screen Now Playing.
- Playlist artwork, grid/list views, persisted sort controls, multi-select and video resolution sorting.
- Local video controls and playback settings.
- YouTube browse and multi-format downloads; public link import, Spotify/YouTube remote playlist jobs, live transfer progress, retry and cancellation.
- Explicit remote sync, safe archive/purge and recovery; provider support is best-effort.

## Build from source

Clone and open in Android Studio with JDK 21, Android SDK 36 and Gradle 9.5.0. The checked-in wrapper uses a machine-local Windows ZIP; configure it locally or use installed Gradle.

```sh
gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest --no-parallel --max-workers=1
```

The debug APK is in `app/build/outputs/apk/debug/`. The release build is unsigned until signed by the release workflow or the maintainer.

## Release history and contributors

- [GitHub Releases](https://github.com/Arjunmkandhan/music-player-apk/releases) — permanent APK downloads and release history.
- [Release process and signing](docs/RELEASING.md) — maintainer instructions.
- [V3 beta notes](V3_BETA_RELEASE_NOTES.md) · [V2 historical notes](V2_RELEASE_NOTES.md).
- [AGENTS.md](AGENTS.md) · [Project map](.agent/memory/project-map.md) · [Architecture](ARCHITECTURE.md) · [Batch architecture](BATCH_ARCHITECTURE.md).
- [Quality gates](docs/ENGINEERING_QUALITY.md) · [Engineering history](docs/HISTORY.md).

Hosted CI runs JVM tests, lint, debug/release builds and instrumentation APK compilation. Device/provider testing remains pending. Use media only when authorized.

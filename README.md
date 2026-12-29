# Drop — Android Music Player

## Download APK

**New beta: 3.0.2-beta (build 6)** — live local folder playlists, persistent exclusions and normal playlist editing. The signed APK is available after the main-branch CI and publishing job succeed.

[![Download Drop 3.0.2-beta APK](https://img.shields.io/badge/Download_APK-3.0.2--beta-2E7D32?style=for-the-badge&logo=android&logoColor=white)](https://github.com/Arjunmkandhan/music-player-apk/releases/download/v3.0.2-beta/drop-3.0.2-beta.apk)

**[Download Drop 3.0.2-beta APK](https://github.com/Arjunmkandhan/music-player-apk/releases/download/v3.0.2-beta/drop-3.0.2-beta.apk)** · [All releases and older APKs](https://github.com/Arjunmkandhan/music-player-apk/releases) · [Release notes](docs/releases/3.0.2-beta.md)

| Version | Android requirement | Channel | Download |
| --- | --- | --- | --- |
| 3.0.2-beta (build 6) | Android 8.0+ (API 26) | Beta | [APK](https://github.com/Arjunmkandhan/music-player-apk/releases/download/v3.0.2-beta/drop-3.0.2-beta.apk) · [SHA-256](https://github.com/Arjunmkandhan/music-player-apk/releases/download/v3.0.2-beta/drop-3.0.2-beta.apk.sha256) |
| 3.0.1-beta (build 5) | Android 8.0+ (API 26) | Beta | [APK](https://github.com/Arjunmkandhan/music-player-apk/releases/download/v3.0.1-beta/drop.apk) · [SHA-256](https://github.com/Arjunmkandhan/music-player-apk/releases/download/v3.0.1-beta/drop.apk.sha256) |
| 3.0.0-beta (build 4) | Android 8.0+ (API 26) | Beta | [APK](https://github.com/Arjunmkandhan/music-player-apk/releases/download/v3.0.0-beta/drop.apk) · [SHA-256](https://github.com/Arjunmkandhan/music-player-apk/releases/download/v3.0.0-beta/drop.apk.sha256) |
| 2.0.0 | Historical candidate | Source/notes only | [Notes](V2_RELEASE_NOTES.md) |

APK downloads become available when CI publishes the corresponding GitHub Release. If the new link is not available yet, use the previous published beta above or check [Android CI](https://github.com/Arjunmkandhan/music-player-apk/actions/workflows/android-ci.yml).

### Install on Android

1. Download **drop-3.0.2-beta.apk** (or the APK for your selected version) from the release page (not Source code.zip or the CI reports).
2. Open the APK. If prompted, allow your browser or file manager to install unknown apps.
3. Install Drop, open it and grant only the storage/media permissions you need.
4. You can turn off the unknown-app installation permission afterward.

Verify the checksum against the matching `.apk.sha256` file if desired. If Android rejects an upgrade because the signing certificate differs (including older local/debug builds), back up your app data and playlists before uninstalling; uninstalling may erase local app data. Older APKs may not be able to read a newer database.

## About

Native Kotlin/Jetpack Compose music and video player for Android. Current source version: **3.0.2-beta**, version code **6**, Room schema **6**, compile/target API 36. Beta quality; not certified stable.

## Features

- Local audio/video library, storage browsing and file management, search/sort, Quick and Full Scan.
- Background Media3 playback, playlists, queue, shuffle/repeat, history and full-screen Now Playing.
- Playlist artwork, grid/list views, persisted sort controls, multi-select and video resolution sorting.
- Live local-sync playlists: long-press a Browse folder, automatically import its audio files, and preserve manual removals, additions and custom ordering.
- Local video controls and playback settings.
- YouTube search, full-screen playback, [optional account setup](docs/youtube-account.md) and multi-format downloads. Also includes public link import, Spotify/YouTube remote playlist jobs, live transfer progress, retry and cancellation.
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

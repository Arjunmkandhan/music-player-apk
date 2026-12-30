# APK releases

Public users download `drop-<versionName>.apk` (older releases use `drop.apk`) from [GitHub Releases](https://github.com/Arjunmkandhan/music-player-apk/releases); releases are separate from short-lived CI artifacts. Each release is immutable in the workflow: it retains its APK, checksum and tag.

## Choose the version

Compare the changes with the last published APK. Use the highest applicable increment and reset the fields to its right to zero.

| Change | Example from 3.0.2-beta |
| --- | --- |
| Patch for compatible fixes or small refinements | `3.0.3-beta` |
| Minor for new features compatible with existing installations | `3.1.0-beta` |
| Major for incompatible changes to supported behavior or data | `4.0.0-beta` |

Keep the beta suffix while device acceptance is pending. Increment Android's integer `versionCode` for every APK update, including promotion to stable. A documentation-only edit needs no new APK. The published tag and asset names must match the Gradle version exactly.

## Prepare a release

1. Set a new unique `versionName` and increment `versionCode` in `app/build.gradle.kts`. Use a name such as `3.0.1-beta` or `3.1.0`.
2. Add `docs/releases/<versionName>.md` with version, changes, requirements, migration and verification notes. Update the current README direct APK/checksum links and version row, retaining a link to all releases.
3. Merge into main. Android CI must pass before its publishing job signs the release APK and creates the GitHub Release. Manual **Run workflow** on main is also supported.
4. Check the version, APK signature, SHA-256 file and install/upgrade behavior on a real device. Do not label a beta as stable.

The workflow skips versions without release notes or already published complete assets. A partial/draft release or conflicting pre-existing tag must be examined by a maintainer; the workflow never overwrites an existing release or tag.

## Persistent Android signing (required for future versions)

Configure repository Actions secrets in **Settings → Secrets and variables → Actions**:

| Secret | Value |
| --- | --- |
| DROP_SIGNING_KEYSTORE_BASE64 | Base64 of a private release keystore |
| DROP_SIGNING_STORE_PASSWORD | Keystore password |
| DROP_SIGNING_KEY_ALIAS | Signing key alias |
| DROP_SIGNING_KEY_PASSWORD | Key password |

Generate and retain a private release keystore offline, for example:

```sh
keytool -genkeypair -keystore drop-release.jks -alias drop -keyalg RSA -keysize 3072 -validity 10000
base64 -w0 drop-release.jks
```

On macOS, use `base64 -i drop-release.jks | tr -d '\n'` instead. Never commit the key, passwords or decoded key. Keep a secure offline backup. Use the same certificate for future updates.

For the first `3.0.0-beta` only, if all signing secrets are absent, CI may use a randomly generated one-time certificate to make a downloadable beta. The key is deleted after signing and cannot be used again; subsequent versions require persistent signing secrets. Users of the one-time beta must back up data and reinstall when moving to a differently signed build. If any signing secret is present but the set is incomplete, publishing fails rather than silently falling back.

The release job signs the actual CI-produced unsigned release APK, verifies its signature, and attaches a matching `drop-<versionName>.apk.sha256` digest. It runs only for trusted main pushes or manual main runs after CI passes. Versions containing a hyphen are marked prerelease; the README uses an explicit beta tag because GitHub's latest-release endpoint omits prereleases.

## Older versions

No GitHub release existed when this process was introduced. The v2 notes are historical; no old APK is claimed to exist. Published releases remain downloadable from their tag-specific pages. Do not rebuild an old version and present it as an original historical binary.

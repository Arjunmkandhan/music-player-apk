# Handoff

## Goal
Publish user-authorized compatible beta 3.2.0-beta (build 8).

## Completed
- Feature source at 979b15c; full hosted CI 52743990111 passed.
- Version bump, release notes, README, OAuth guide and inventory prepared in this release commit. Previous signed releases preserved.

## Verification and risks
- Check exact release-head CI and GitHub release v3.2.0-beta assets (APK and SHA-256), certificate and version. Do not claim publication before verifying assets.
- Hosted CI compiles device tests only. Physical-device consent, writes, restore, history and upgrade remain pending.
- OAuth remains in Testing; review existing downloader/extraction compatibility with YouTube policies before wider OAuth availability. No Google approval claimed.

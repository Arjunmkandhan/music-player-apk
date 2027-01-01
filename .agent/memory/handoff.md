# Handoff

## Goal
Improve single and playlist downloads on main for Drop 3.3.0-beta (9).

## Completed
- Shared direct-file validation, one in-attempt range recovery, single URL refresh, bounded queue, duplicate reuse, progress and speed displays. Added deterministic tests, release notes and guide.
- 38 focused JVM tests passed locally using the Kotlin compiler and the production user-agent constant in isolation. Index and context checks passed. Build 8 assets are listed on GitHub.

## Constraints and risks
- Preserve separate worker inputs, Room schema 6, public-only metadata matching and the 100-occurrence cap. A speed sample covers the current stream only.
- Physical-device playback, network/provider, signing upgrade and OAuth acceptance remain outstanding. Review provider policy before wider OAuth availability.

## Next step
Check Android CI for the release commit and the v3.3.0-beta assets. Follow the device checklist in BATCH_ARCHITECTURE.md.

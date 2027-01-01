# Handoff

## Goal
Expose audio choices based on the direct files supplied for a track in Drop 3.4.0-beta (10).

## Completed
- Single picker, WebM audio naming, shared suffix recognition, playlist coverage, explicit fallback and legacy retries. Release metadata and regression tests added.
- 44 focused JVM tests passed with the pinned NewPipe extractor. Inventory and context checks passed. Previous release 3.3.0-beta passed Android CI 53126221689.

## Constraints and risks
- Use only identified direct source audio. Spotify choices come from a matched recording. Format checks are optional and stop on provider cooldown. No conversion or new Room schema.
- Device codec support, real provider availability and upgrade testing remain open.

## Next step
Check the build 10 Android CI and signed release assets. Verify audio options, library rescan and mixed playlist choices on a device.

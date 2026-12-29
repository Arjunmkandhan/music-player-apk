# Handoff

- Main includes Drop 3.0.2-beta with local-sync folder playlists. Use actual source and CI for release state; device/provider acceptance remains unverified.
- Start at ../index/MASTER_INDEX.md and validate inventory after changes.
- Prior branch-specific handoffs remain in Git history; do not treat old branch names as current instructions.

## YT-01
- The feature branch adds channel consent, discovery and a Media3 watch screen. Downloads still consume public manifests.
- Register the Android client for the installed certificate and run the device checklist in docs/youtube-account.md. Check Android CI for this branch before integration.

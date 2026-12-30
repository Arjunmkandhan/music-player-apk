# Handoff

## Goal
Expand supported YouTube account features and local discovery; leave unsupported native history/recommendations untouched.

## Completed
- Published v3.1.0-beta APK and checksum confirmed present.
- Local history/home topic source at 046c3ae. Official account library/write/session source, tests, docs and index added in this commit.

## Decisions and constraints
- No Room migration or new dependency. Account tokens in memory; remembered channel ID excluded by existing backup allowlist. Account library opens media on official YouTube, not extraction.
- Consent is incremental; no automatic write replay. Native history and recommendations remain unsupported. Existing downloader unchanged.
- Do not bump version or label APK as released until full CI, device OAuth and API policy review.

## Open risks and next step
- Shell clone failed DNS; Gradle/SDK not available here. Inspect Android CI for exact final head, then run connected tests and manual OAuth/write/restore acceptance.
- Register signed APK SHA-1 and test accounts in Google Cloud. Resolve provider-policy conflicts before wider OAuth availability/publication. Proposed next compatible beta: 3.2.0-beta (build 8).

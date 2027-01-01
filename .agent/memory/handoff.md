# Handoff

## Goal
Reduce song transfer time in Drop 3.4.1-beta (11) while preserving source choices and recovery.

## Completed
- Buffered writes, bounded directory scans, asynchronous progress and one optional verified range for slow individual songs.
- 49 focused JVM tests passed. A loopback test limited each response separately. Five measured 4 MiB runs per build gave medians of 5.53 s for build 10 and 3.62 s for build 11.

## Decisions and constraints
- Keep the original request alive until the extra bytes are ready and validated. Retain five total media slots, provider cooldown and the single recovery attempt.
- Metered connections, playlist jobs and videos skip the extra range. No schema, permission or dependency changes.

## Open risks
Actual speed depends on provider support and shared bandwidth. The extra request can consume redundant bytes. Android device and live source checks are pending.

## Next step
Verify build 11 Android CI and signed assets, then compare authorized downloads with build 10 on a device, including metered mode and cancellation.

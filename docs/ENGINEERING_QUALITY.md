# Engineering quality

Reference [agent-skills](https://github.com/Arjunmkandhan/agent-skills): mobile-android-compose, mobile-android-ui-ux, workflow-safe-refactoring, workflow-ci-triage. Use native Android semantics rather than web ARIA; Oxlint is not a Kotlin tool.

Preserve pinned dependencies, local wrapper and local-only emulator testing. Hosted gate: `gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest`. Never hide failures with lint suppression. Local device: `gradle :app:connectedDebugAndroidTest`.

Mini-player acceptance: play/pause, next, expand, no-track hidden state, progress, TalkBack action labels, 48dp controls, large fonts, narrow width, rotation and background/foreground. Pending device verification.

Further work: audit all screens for lifecycle-aware collection, loading/empty/error states, adaptive layouts, design tokens and touch targets. Characterize behavior before refactoring; profile before optimizing. Evaluate Kotlin formatter/static analyzer compatibility before introducing it. Preserve existing playback, storage and migration contracts.

Agent checks: `python scripts/context_map.py --check` before Android setup in CI. Use Python 3.9+ and Git. Query `python scripts/context_map.py playback --scope main --limit 15` or `python scripts/context_map.py --file PlayerController.kt` for bounded navigation; candidate tests/imports are not a complete call graph.


2026-12-11 lifecycle pass: use `collectAsStateWithLifecycle` for direct screen flows, retaining the service/worker as authority. UI-only polling uses `repeatOnLifecycle(STARTED)`; playback history is not a visibility-only stream. Settings theme and switch rows use one accessible action and 48dp minimum height. Instrumentation: `SettingsScreenTest` checks selection and stopped/restarted collection. Existing Android lint remains the enforced analyzer; a separate Kotlin formatter/analyzer needs a pinned-toolchain trial before enabling a new gate.

Repository intelligence gate: use scripts/index-requirements.txt in a virtual environment, run repository_index.py update, stage .agent/index/FILE_INDEX.json, run repository_index.py check and python3 -m unittest discover -s scripts -p 'test_repository_index.py'. See .agent/index/README.md. Dependency/test candidates are not verified semantic coverage.

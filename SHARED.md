# Ownership and coordination
| Task | Owner | Paths | Status |
|---|---|---|---|
| DL-03 | Codex GPT-6 | Transfer performance, download workers, tests and release docs | Implementation lock released. Focused tests passed. Hosted CI and device checks pending. |
| DL-02 | Codex GPT-6 | Source format mapping, download selection, playlist options, tests, docs and version | Lock released. Android CI passed. Device checks pending. |
| DL-01 | Codex GPT-6 | download/, download UI, transfer tests, release metadata, docs and index | Implementation lock released. Local checks passed, CI and device acceptance pending. |
| YT-02 local discovery | ChatGPT GPT-6.2 | YouTubeScreen, YouTubeViewModel, YouTubePlayerView, local discovery store and tests, account docs, task records and inventory | Local feature source at 046c3ae; combined CI passed at 979b15c; device checks pending; lock released |
| YT-03 account library | ChatGPT GPT-6.2 | YouTube account state/consent, official API library, account menu, watch screen, tests, docs and index | Source implemented at 979b15c; CI passed; device OAuth acceptance and policy review pending; lock released |
| REL-320 | ChatGPT GPT-6.2 | app/build.gradle.kts, README, release notes, account guide, records and inventory | Release metadata prepared; lock released; exact-head CI and assets pending |
| REL-310 | Codex GPT-6 | app/build.gradle.kts, README, release docs, workflow records and index | Lock released. Device checks pending. |
| YT-01 integration | Codex GPT-6 | SHARED.md, TASKS.md, LOGS.md, handoff and inventory | Lock released. PR #26 tracks integration checks. |
| YT-01 | Codex GPT-6 | YouTube UI/data, account dependency, focused tests, docs and index | Implementation lock released, verification pending |
| CONTEXT-02 | ChatGPT GPT-6.2 | 114 comment-only Kotlin ownership labels and mapper | IMPLEMENTED / FULL CI PENDING; implementation lock released |
| CONTEXT-01 | ChatGPT GPT-6.2 | agent memory/docs/mapping | IMPLEMENTED / VERIFICATION PENDING; implementation lock released |
| QUALITY-01 | ChatGPT GPT-6.2 | MiniPlayerBar, strings, CI, quality docs | IMPLEMENTED / VERIFICATION PENDING |
| LIB-01..09 | User device acceptance | library/playlist/player | LOCAL VERIFICATION PENDING; coordinate related changes |
| Remote playlists and Browse preparation | Codex | TASKS.md, SHARED.md, LOGS.md, .agent/memory/handoff.md | PLAN READY; planning lock released |
| Remote playlists and Browse phase 1 | Codex | Batch worker and repository, remote download UI, focused tests and workflow docs | IMPLEMENTED; implementation lock released; device checks pending |
| Remote playlists and Browse phase 2 | Codex | Remote playlist detail, ordering, verification and workflow docs | IMPLEMENTED; implementation lock released; device checks pending |
| Remote playlists and Browse phases 3–5 | Codex | Browse UI and storage, file mutations, local video, targeted tests and final CI | IMPLEMENTED; implementation lock released; device checks pending |
| Startup crash | Codex | App startup wiring, Browse provider, launch tests, and verification docs | IMPLEMENTED; implementation lock released; runtime verification tracked in STARTUP-01 |
| Browse playlists and video route tasks 1–2 | Codex | Browse selection, playlist picker and DAO, local video and navigation, focused verification | IMPLEMENTED. Local build and test checks passed. Implementation lock released. |

| VLC-style video tasks 3–5 | Codex | Video route, video session actions and preferences, PiP, scoped tests and verification | IMPLEMENTED for supported capabilities. Implementation lock released. |

| Remote playlist follow-up 1 | Codex GPT-6 | Remote batch transfer, local playback, recovery UI, focused tests and protocol docs | Implemented. Lock released. Device playback verification pending. |

| Remote playlist follow-up 2–4 | Codex GPT-6.2 | Batch progress, Playlists overview, playlist reorder, focused tests and protocol docs | Implemented. Lock released. Device verification pending. |

| Remote playlist follow-up 5 | Codex GPT-6.2 | Video settings, session settings readout, focused tests and protocol docs | Implemented. Lock released. Verification tracked in Android CI and device tests. |

| QUALITY-02 lifecycle pass | ChatGPT GPT-6.2 | UI screen flow collection, player UI timers, settings semantics, regression test and verification docs | IMPLEMENTED FOR THIS PASS; lock released; CI/device and remaining QUALITY-02 audit pending |

Claim an explicit path lock here before edits; one owner for memory. Do not change shared model, Room, playback or worker contracts without coordination and a breaking-change record. Original frozen contracts and lock history: docs/HISTORY.md. Current handoff: .agent/memory/handoff.md.

| UIX integration | ChatGPT GPT-6.2 | UI layer, additive Room metadata and migration tests, CI serialization | Integration source committed on `fix/ui-design-integration`; verification pending; no active edit lock |

| APK distribution | ChatGPT GPT-6.2 | README, release notes and Android CI release publishing | Source implemented; publication verification pending; no active lock |

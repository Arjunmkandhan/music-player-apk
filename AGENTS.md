# Drop: agent entry point

## Start here
1. Confirm branch/status; preserve unrelated work. Use scoped branches by default; direct main commits only when explicitly authorized. Never force-push.
2. Read [master index](.agent/index/MASTER_INDEX.md), one relevant feature file and [gotchas](.agent/memory/gotchas.md). Read handoff only for ongoing work.
3. Select a task in [TASKS](TASKS.md); check and claim ownership in [SHARED](SHARED.md) before editing. Read [protocol](AGENT_PROTOCOL.md) for coordination details only when needed.
4. Read the shared [SKILLS_INDEX](https://github.com/Arjunmkandhan/agent-skills/blob/main/SKILLS_INDEX.md) once; load 1–3 relevant skills. Shared skills are read-only. Use workflow-context-budget at startup, workflow-session-retrospective at exit.
5. Map task -> feature -> symbols -> tests with `python3 scripts/repository_index.py feature <query>`; use symbol, file, impact and tests. See [.agent/index/README.md](.agent/index/README.md). Add one short Context header for new Kotlin files. Read source slices <=250 lines; search exact symbols; never dump full logs, binaries or generated schemas.
6. Source/tests override stale memory. Review changes, run relevant checks, preserve exit codes. Record exact outcomes; do not mark DONE without evidence.
7. Stage new/deleted paths, run `python3 scripts/repository_index.py update`, update affected feature contracts, stage FILE_INDEX.json, and run repository_index.py check plus context_map.py --check. Index-only work must not publish APKs. Update memory with one writer; keep map <=100, gotchas <=80, handoff <=40 lines. Append one concise LOGS entry with date/agent/model/branch/commit/paths/checks/blockers. Update tasks and locks. Commit scoped Conventional Commits; push/merge only when authorized.

## Non-negotiable
- Kotlin under com.example.musicplayer; Material 3, Coil 3, Media3, Room, WorkManager.
- AGP built-in Kotlin: no Kotlin Android plugin or legacy kotlinOptions. No dependency bumps without verified need and a logged breaking-change decision.
- Preserve local Gradle wrapper, keep rules, scanner/permission semantics, database migrations, player/worker contracts. No FFmpeg.
- No blocking IO on Main, secrets, generated outputs or destructive Git operations.
- Hosted CI compiles instrumentation APK only; device testing remains local.
- Historical records are indexed in [docs/HISTORY.md](docs/HISTORY.md), not startup context.

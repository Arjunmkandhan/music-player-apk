# Agent protocol (load on demand)

- Startup and limits: AGENTS.md + .agent/index/MASTER_INDEX.md + relevant feature/constraints. Use the task-to-source mapping playbook.
- Before editing: inspect Git status, remote/base SHA, task dependencies and SHARED.md; claim non-overlapping paths. Do not overwrite user work.
- Plan acceptance criteria; inspect actual callers, contracts and tests. Preserve API/schema signatures or explicitly coordinate a breaking change.
- Commit one logical unit with Conventional Commit; no main commit/merge or release without authorization; never force-push.
- Validation: focused tests, lint/build and relevant local device acceptance. Record commands and results; hosted CI compiles instrumentation, not execution.
- Finish: regenerate and validate inventory and update affected feature contracts in the same commit. Update TASKS.md, SHARED.md, LOGS.md and memory together. Include exact model identifier, date/timezone, branch, commit (or pending), paths, verification, blockers, next step. Release implementation ownership; unverified work stays IMPLEMENTED / VERIFICATION PENDING.
- No copied transcripts/raw logs; one memory writer; preserve history in Git. See docs/HISTORY.md.

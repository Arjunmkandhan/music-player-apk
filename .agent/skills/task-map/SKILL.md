---
name: task-map
description: Locate the smallest source and test working set before editing Drop.
---
# Task mapping
1. Read three memory files; classify task as UI, playback, library, persistence, import, downloads, or build.
2. Use `python scripts/context_map.py <feature-or-symbol>` (default path inventory). Narrow with exact filenames; inspect no more than 250 lines per read. Do not scan history.
3. Trace entry point -> state owner -> repository/service -> DAO/worker -> focused tests. Record only relevant paths and one acceptance criterion.
4. Check SHARED ownership and claim before editing. Use one to three shared skills. Run focused checks first, then hosted gates if applicable.
5. Update only changed boundaries/gotchas and overwrite handoff. Run `python scripts/context_map.py --check` and append a short LOGS entry.

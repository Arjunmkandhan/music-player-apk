---
name: task-map
description: Locate the smallest source and test working set before editing Drop.
---
# Task mapping
1. Read master index, relevant feature and gotchas; classify task as UI, playback, library, persistence, import, downloads, or build.
2. Locate using repository_index.py feature, symbol, impact and tests; legacy: `python scripts/context_map.py <feature-or-symbol> --scope main --limit 20`; use `--file PlayerController.kt` to see internal imports, symbols and candidate tests. Map output is heuristic, not a compiler call graph. Read <=250 source lines per slice; do not scan history.
3. Trace: entry point -> state owner -> repository/service -> DAO/worker -> focused tests. Confirm actual callers with exact-symbol search; record only relevant paths and one acceptance criterion.
4. Check SHARED ownership and claim before editing. Use one to three shared skills. Run focused checks first, then hosted gates if applicable.
5. Maintain: give each new Kotlin file one concise `// Context: ...` ownership label near the package declaration. Document non-obvious contracts only; do not paraphrase every line. Update only changed boundaries/gotchas and overwrite handoff. Run repository_index.py update, stage FILE_INDEX.json, update contracts, run repository_index.py check and `python scripts/context_map.py --check` and append a short LOGS entry.

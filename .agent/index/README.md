# Index operations

The committed inventory includes all tracked paths and directories, including assets and historical files as metadata only. App/build input blob fingerprints detect changes even when paths remain valid. Feature JSON maps intent to implementation and candidate tests; it is hand-maintained and source is authoritative. Each production Kotlin path must be covered.

Run from the root:

    python3 scripts/repository_index.py feature local-sync
    python3 scripts/repository_index.py file PlaylistDao.kt
    python3 scripts/repository_index.py symbol removeTracks
    python3 scripts/repository_index.py callers removeTracks
    python3 scripts/repository_index.py dependencies PlayerController.kt
    python3 scripts/repository_index.py reverse-deps PlaylistDao.kt
    python3 scripts/repository_index.py impact AppDatabase.kt
    python3 scripts/repository_index.py tests local-sync
    python3 scripts/repository_index.py search permission
    python3 scripts/repository_index.py changed
    python3 scripts/repository_index.py update
    python3 scripts/repository_index.py check
    python3 scripts/repository_index.py stats

Use --json, --scope main/test/androidTest/all, --limit (default 20). Install pinned optional syntax parser in a virtual environment using python3 -m pip install -r scripts/index-requirements.txt. CI requires it. Without it Kotlin uses a labeled approximate regex fallback; Python uses built-in AST. XML, JSON, Gradle, resources and binaries are inventoried; Gradle Kotlin scripts also get syntax indexing.

Cache is local/ignored, per file, keyed by content hash and index implementation; stale and removed entries are refreshed automatically. Stage new/deleted paths before update. The inventory is deterministic and committed; generated caches are not. CI uploads the detailed cache for agents without a shell. No network is required for queries after installation. Never index secrets or untracked source content.

Tree-sitter is syntactic, not a compiler call graph. References and dependencies are lexical/import candidates. Overloads, dynamic dispatch, DI, Room and navigation require actual source inspection. Parse errors are reported; fallback is incomplete. Qualified names and signatures are navigation IDs, line spans are hints. Test mappings are candidates, not coverage claims. Index check cannot verify prose or runtime behavior. Source and tests override summaries.

Maintenance: update affected feature contracts with behavior changes; stage paths; run update; stage FILE_INDEX.json; run check and legacy context_map.py --check; run focused tests. Never modify the app solely for indexing. Index-only commits run validation/build but do not publish APKs.

Benchmark: compare original context_map.py vs this tool on identical local-sync, playback and remote-download tasks, cold and warm caches. Record retrieved context tokens if available, file reads, calls, time, test outcomes and regressions. No measured token savings yet.

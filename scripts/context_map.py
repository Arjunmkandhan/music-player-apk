#!/usr/bin/env python3
"""On-demand path/symbol map; no dependencies, generated files, or network."""
import argparse
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MEMORY = { "project-map.md": 100, "gotchas.md": 80, "handoff.md": 40 }
SOURCE = re.compile(r"^app/src/(main|test|androidTest)/.*\.kt$")
SYMBOL = re.compile(r"^\s*(?:(?:public|private|internal|protected|data|sealed|enum|annotation|abstract|open|override|suspend|inline|tailrec|operator|infix|external|actual|expect)\s+)*(?:class|interface|object|fun)\s+(\w+)")

def tracked():
    output = subprocess.check_output(["git", "ls-files", "-z"], cwd=ROOT)
    return [p.decode("utf-8") for p in output.split(b"\0") if p]

def check(paths):
    total = 0
    failed = False
    for name, cap in MEMORY.items():
        path = ROOT / ".agent" / "memory" / name
        if not path.is_file():
            print(f"Missing memory: {name}")
            failed = True
            continue
        count = len(path.read_text(encoding="utf-8").splitlines())
        total += count
        print(f"{name}: {count}/{cap} lines")
        failed |= count > cap
    print(f"Total: {total}/220 lines")
    failed |= total > 220
    for name in ("AGENTS.md", "TASKS.md", "SHARED.md", "docs/HISTORY.md", ".agent/skills/task-map/SKILL.md"):
        if name not in paths:
            print(f"Missing tracked entry: {name}")
            failed = True
    return int(failed)

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("query", nargs="?", default="", help="path or declaration name")
    parser.add_argument("--check", action="store_true", help="enforce startup memory budgets")
    parser.add_argument("--limit", type=int, default=40, help="maximum matches to print")
    args = parser.parse_args()
    if args.limit < 1:
        parser.error("--limit must be positive")
    paths = tracked()
    if args.check:
        return check(paths)
    query = args.query.casefold()
    results = []
    for path in paths:
        if not SOURCE.match(path):
            continue
        if not query or query in path.casefold():
            results.append(path)
            continue
        for number, line in enumerate((ROOT / path).read_text(encoding="utf-8").splitlines(), 1):
            match = SYMBOL.match(line)
            if match and query in match.group(1).casefold():
                results.append(f"{path}:{number}: {match.group(1)}")
    for result in results[:args.limit]:
        print(result)
    print(f"{min(len(results), args.limit)}/{len(results)} matches; narrow query before reading source.")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())

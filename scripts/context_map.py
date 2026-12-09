#!/usr/bin/env python3
"""Bounded Kotlin path, ownership and symbol map; no network or dependencies."""
import argparse
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MEMORY = {"project-map.md": 100, "gotchas.md": 80, "handoff.md": 40}
SOURCE = re.compile(r"^app/src/(main|test|androidTest)/.*\.kt$")
PREFIX = {"P": "app/src/main", "T": "app/src/test", "I": "app/src/androidTest"}
PACKAGE = "/java/com/example/musicplayer/"
SYMBOL = re.compile(r"^\s*(?:(?:public|private|internal|protected|data|sealed|enum|annotation|abstract|open|override|suspend|inline|tailrec|operator|infix|external|actual|expect)\s+)*(?:class|interface|object|fun)\s+(\w+)")
MAP_REF = re.compile(r"\b([PTI])/([\w/.-]*\{[\w,]+\}[\w/.-]*|[\w/.-]+)")


def tracked():
    output = subprocess.check_output(["git", "ls-files", "-z"], cwd=ROOT)
    return [p.decode("utf-8") for p in output.split(b"\0") if p]


def read(path):
    return (ROOT / path).read_text(encoding="utf-8").splitlines()


def owner(lines):
    return next((line.removeprefix("// Context: ") for line in lines[:15]
                 if line.startswith("// Context: ")), "")


def expand_ref(prefix, value):
    value = value.rstrip("./")
    match = re.search(r"\{([^}]+)\}", value)
    items = [value] if not match else [value[:match.start()] + item + value[match.end():]
                                      for item in match.group(1).split(",")]
    return [PREFIX[prefix] + PACKAGE + item for item in items]


def check(paths):
    total = 0
    errors = []
    for name, cap in MEMORY.items():
        path = ".agent/memory/" + name
        if path not in paths or not (ROOT / path).is_file():
            errors.append(f"Missing memory: {name}")
            continue
        count = len(read(path))
        total += count
        print(f"{name}: {count}/{cap} lines")
        if count > cap:
            errors.append(f"Over budget: {name}")
    print(f"Total: {total}/220 lines")
    if total > 220:
        errors.append("Total memory exceeds 220 lines")
    for name in ("AGENTS.md", "TASKS.md", "SHARED.md", "docs/HISTORY.md", ".agent/skills/task-map/SKILL.md"):
        if name not in paths:
            errors.append(f"Missing tracked entry: {name}")
    map_path = ".agent/memory/project-map.md"
    if map_path in paths:
        refs = {ref for line in read(map_path) for prefix, value in MAP_REF.findall(line)
                for ref in expand_ref(prefix, value)}
        for ref in sorted(refs):
            if not any(p == ref or p.startswith(ref + "/") for p in paths):
                errors.append(f"Stale map path: {ref}")
        print(f"Map references checked: {len(refs)}")
    sources = [p for p in paths if SOURCE.match(p)]
    for path in sources:
        if not owner(read(path)):
            errors.append(f"Missing Context header: {path}")
    print(f"Kotlin ownership headers checked: {len(sources)}")
    for error in errors:
        print(error)
    return int(bool(errors))


def find(paths, query, scope):
    query = query.casefold()
    results = []
    for path in paths:
        match = SOURCE.match(path)
        if not match or (scope != "all" and match.group(1) != scope):
            continue
        lines = read(path)
        context = owner(lines)
        if not query or query in path.casefold() or query in context.casefold():
            results.append(f"{path} | {context}")
            continue
        for number, line in enumerate(lines, 1):
            symbol = SYMBOL.match(line)
            if symbol and query in symbol.group(1).casefold():
                results.append(f"{path}:{number}: {symbol.group(1)}")
    return results


def detail(paths, name):
    matches = [p for p in paths if SOURCE.match(p) and (p == name or Path(p).name == name)]
    if len(matches) != 1:
        raise ValueError("Use an exact tracked Kotlin path or unique filename")
    path = matches[0]
    lines = read(path)
    results = [f"{path} | {owner(lines)}"]
    for number, line in enumerate(lines, 1):
        if line.startswith("import com.example.musicplayer."):
            results.append(f"{number}: {line}")
        elif SYMBOL.match(line):
            results.append(f"{number}: {SYMBOL.match(line).group(1)}")
    stem = Path(path).stem
    package = path.split(PACKAGE, 1)[-1].rsplit("/", 1)[0]
    tests = [p for p in paths if SOURCE.match(p) and not p.startswith("app/src/main/")
             and (stem in Path(p).stem or ("/" in path.split(PACKAGE, 1)[-1]
                                          and PACKAGE + package + "/" in p))]
    return results + [f"Related test candidate: {p}" for p in tests]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("query", nargs="?", default="", help="path, context label or declaration name")
    parser.add_argument("--file", help="exact Kotlin path or unique filename; show imports/symbols/test candidates")
    parser.add_argument("--scope", choices=("all", "main", "test", "androidTest"), default="all")
    parser.add_argument("--check", action="store_true", help="enforce memory budgets and map/header validity")
    parser.add_argument("--limit", type=int, default=40, help="maximum matches to print")
    args = parser.parse_args()
    if args.limit < 1:
        parser.error("--limit must be positive")
    paths = tracked()
    if args.check:
        return check(paths)
    try:
        results = detail(paths, args.file) if args.file else find(paths, args.query, args.scope)
    except ValueError as error:
        parser.error(str(error))
    for result in results[:args.limit]:
        print(result)
    print(f"{min(len(results), args.limit)}/{len(results)} matches; narrow query before reading source.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

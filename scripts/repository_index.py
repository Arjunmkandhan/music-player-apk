#!/usr/bin/env python3
"""Bounded repository navigation and deterministic inventory."""
import argparse
import ast
import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
INDEX = ROOT / ".agent/index"
CACHE = ROOT / ".agent/index-cache"
MANIFEST = INDEX / "FILE_INDEX.json"
SCHEMA = 1
SECRET = re.compile(r"(^|/)(\.env(?:\..*)?|local\.properties|keystore\.properties|signing\.properties|google-services\.json)$|\.(?:jks|keystore|pem|key|p12|pfx)$", re.I)
DECL = re.compile(r"^\s*(?:(?:public|private|internal|protected|data|sealed|enum|annotation|abstract|open|override|suspend|inline|tailrec|operator|infix|external|actual|expect|const|lateinit|companion|value)\s+)*(class|interface|object|fun|typealias|val|var)\s+(.+)")
WORD = re.compile(r"[A-Za-z_][A-Za-z_0-9]*")
try:
    from tree_sitter import Language, Parser
    import tree_sitter_kotlin
    PARSER = Parser(Language(tree_sitter_kotlin.language()))
except (ImportError, TypeError, ValueError):
    PARSER = None

def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT)

def tracked():
    return sorted(set(p.decode() for p in git("ls-files", "-z").split(b"\0") if p))

def category(p):
    for prefix, label in (("app/src/main/java/", "production"), ("app/src/test/", "unit-test"),
                          ("app/src/androidTest/", "instrumentation"), ("app/src/main/res/", "resource"),
                          ("app/schemas/", "schema-snapshot"), (".agent/", "agent"), ("docs/", "documentation"),
                          (".github/", "ci"), ("scripts/", "tooling"), ("gradle/", "build")):
        if p.startswith(prefix): return label
    if p.endswith(".md"): return "documentation"
    if p.endswith(".gradle.kts") or p.startswith("gradlew") or p == "gradle.properties": return "build"
    return "configuration"

def fingerprinted(p):
    return p.startswith(("app/", "gradle/")) or p in ("build.gradle.kts","settings.gradle.kts","gradle.properties","gradlew","gradlew.bat",".github/workflows/android-ci.yml")

def blob(data):
    return hashlib.sha1(b"blob " + str(len(data)).encode() + b"\0" + data).hexdigest()

def work_blob(p, expected):
    f = ROOT / p
    if f.is_symlink(): return blob(str(f.readlink()).encode())
    value = blob(f.read_bytes())
    if expected and value != expected:
        return git("hash-object", "--path=" + p, p).decode().strip()
    return value

def load(p):
    return json.loads(p.read_text(encoding="utf-8"))

def dump(p, value):
    p.parent.mkdir(parents=True, exist_ok=True)
    text = json.dumps(value, ensure_ascii=False, indent=2, sort_keys=True) + "\n"
    if not p.exists() or load(p) != value:
        tmp = p.with_suffix(p.suffix + ".tmp")
        tmp.write_text(text, encoding="utf-8")
        tmp.replace(p)

def inventory(paths):
    staged = {}
    for entry in git("ls-files", "-s", "-z").split(b"\0"):
        if entry:
            meta, name = entry.decode().split("\t", 1)
            if meta.split()[2] == "0": staged[name] = meta.split()[1]
    present = sorted(p for p in paths if (ROOT/p).is_file() or (ROOT/p).is_symlink())
    dirs = sorted({parent.as_posix() for p in present for parent in Path(p).parents if str(parent) != "."})
    return {"schema": SCHEMA, "files": present, "directories": dirs,
            "source_blobs": {p:work_blob(p, staged.get(p)) for p in present if fingerprinted(p) and not SECRET.search(p)}}

def features():
    return {p.stem:load(p) for p in sorted((INDEX/"features").glob("*.json"))}

def covered(p, refs):
    return any(p == r.rstrip("/") or p.startswith(r.rstrip("/")+"/") for r in refs)

def feature_matches(fs,q):
    q=q.casefold().replace("-", " ")
    def rank(f):
        title=(f["id"]+" "+f["title"]).casefold().replace("-", " ")
        hay=title+" "+" ".join(f["aliases"]).casefold()
        if q==f["id"].replace("-"," "): return 100
        if q in title: return 50
        return len(q.split()) if all(w in hay for w in q.split()) else 0
    return sorted((f for f in fs.values() if rank(f)), key=lambda f:(-rank(f),f["id"]))

def kotlin_symbols(data):
    text=data.decode("utf-8")
    rows, refs=[],set()
    if PARSER is None:
        for i,line in enumerate(text.splitlines(),1):
            m=DECL.match(line)
            if not m: continue
            kind,rest=m.groups()
            name=re.search(r"([A-Za-z_]\w*)$",rest.split("(",1)[0].strip()) if kind=="fun" else re.match(r"([A-Za-z_]\w*)",rest)
            if name:
                n=name.group(1)
                rows.append(dict(name=n,qualified=n,kind=kind,line=i,end=i,signature=line.strip()[:240]))
        return rows,sorted(set(WORD.findall(text))),"regex-fallback",False
    root=PARSER.parse(data).root_node
    kinds={"class_declaration":"class","object_declaration":"object","companion_object":"object",
           "function_declaration":"fun","property_declaration":"property","type_alias":"typealias",
           "enum_entry":"enum-entry","class_parameter":"parameter","secondary_constructor":"constructor"}
    identifiers=("identifier","simple_identifier","type_identifier")
    def s(n): return data[n.start_byte:n.end_byte].decode("utf-8",errors="replace")
    def walk(node,parents=()):
        kind=kinds.get(node.type)
        next_parents=parents
        if node.type in identifiers: refs.add(s(node))
        if kind:
            name_node=node.child_by_field_name("name")
            if name_node is None:
                name_node=next((c for c in node.named_children if c.type in identifiers),None)
            if name_node is None and kind=="property":
                var=next((c for c in node.named_children if c.type=="variable_declaration"),None)
                if var: name_node=next((c for c in var.named_children if c.type in identifiers),None)
            name=s(name_node) if name_node else ("Companion" if node.type=="companion_object" else "constructor" if kind=="constructor" else "")
            if name:
                body=next((c for c in node.named_children if c.type in ("function_body","class_body","enum_class_body","block","getter","setter")),None)
                end=body.start_byte if body else node.end_byte
                if kind in ("property","parameter"):
                    eq=next((c for c in node.children if c.type=="="),None)
                    if eq: end=min(end,eq.start_byte)
                signature=" ".join(data[node.start_byte:end].decode("utf-8",errors="replace").split())[:320]
                rows.append(dict(name=name,qualified=".".join((*parents,name)),kind=kind,line=node.start_point.row+1,end=node.end_point.row+1,signature=signature))
                if kind in ("class","object","fun"): next_parents=(*parents,name)
        for child in node.named_children: walk(child,next_parents)
    walk(root)
    return rows,sorted(refs),"tree-sitter-kotlin",root.has_error

def python_symbols(data):
    text=data.decode("utf-8")
    try: root=ast.parse(text)
    except SyntaxError: return [],[],"python-ast",True
    rows=[]
    def walk(node,parents=()):
        if isinstance(node,(ast.FunctionDef,ast.AsyncFunctionDef,ast.ClassDef)):
            parents=(*parents,node.name)
            rows.append(dict(name=node.name,qualified=".".join(parents),kind=type(node).__name__,line=node.lineno,end=node.end_lineno,signature=text.splitlines()[node.lineno-1].strip()[:320]))
        for child in ast.iter_child_nodes(node): walk(child,parents)
    walk(root)
    return rows,sorted(set(WORD.findall(text))),"python-ast",False

def scan(paths):
    records,keep=[],set()
    implementation=blob(Path(__file__).read_bytes())
    for p in paths:
        f=ROOT/p
        if SECRET.search(p) or f.is_symlink() or not f.is_file() or not p.endswith((".kt",".kts",".py")): continue
        data=f.read_bytes()
        dest=CACHE/(hashlib.sha256(p.encode()).hexdigest()+".json")
        keep.add(dest)
        digest=blob(data)
        backend="python-ast" if p.endswith(".py") else "tree-sitter-kotlin" if PARSER else "regex-fallback"
        try: cached=load(dest)
        except (OSError,ValueError): cached={}
        if cached.get("fingerprint")==digest and cached.get("implementation")==implementation and cached.get("backend")==backend:
            records.append(cached)
            continue
        text=data.decode("utf-8")
        pkg=re.search(r"(?m)^\s*package\s+([\w.]+)",text)
        package=pkg.group(1) if pkg else ""
        imports=re.findall(r"(?m)^\s*import\s+([\w.*]+)",text)
        owner=next((s[12:] for s in text.splitlines()[:15] if s.startswith("// Context: ")),"")
        symbols,refs,backend,error=python_symbols(data) if p.endswith(".py") else kotlin_symbols(data)
        for s in symbols: s["id"]=(package+"." if package else "")+s["qualified"]+"|"+s["signature"]
        record=dict(path=p,fingerprint=digest,implementation=implementation,backend=backend,parse_error=error,package=package,imports=imports,owner=owner,symbols=symbols,references=refs)
        dump(dest,record)
        records.append(record)
    if CACHE.exists():
        for p in CACHE.glob("*.json"):
            if p not in keep: p.unlink()
    return records

def stale(paths):
    now=inventory(paths)
    try: old=load(MANIFEST)
    except (OSError,ValueError): old={}
    before,after=set(old.get("files",[])),set(now["files"])
    rows=[dict(kind="added",path=p) for p in sorted(after-before)]
    rows += [dict(kind="deleted",path=p) for p in sorted(before-after)]
    rows += [dict(kind="modified",path=p) for p in sorted(set(now["source_blobs"])&set(old.get("source_blobs",{}))) if now["source_blobs"][p]!=old["source_blobs"][p]]
    if old!=now and not rows: rows.append(dict(kind="inventory-metadata",path=str(MANIFEST.relative_to(ROOT))))
    return now,rows

def validate(paths,fs):
    now,drift=stale(paths)
    errors=["Stale inventory: "+x["kind"]+" "+x["path"] for x in drift]
    master=(INDEX/"MASTER_INDEX.md").read_text(encoding="utf-8")
    for key,f in fs.items():
        if f.get("id")!=key or not f.get("contracts") or not f.get("paths"): errors.append("Invalid feature "+key)
        if "features/"+key+".json" not in master: errors.append("Missing master link "+key)
        for ref in f["paths"]+f["test_candidates"]:
            if not any(covered(p,[ref]) for p in now["files"]): errors.append("Invalid path "+key+": "+ref)
    for p in now["files"]:
        if p.startswith("app/src/main/java/") and p.endswith(".kt") and not any(covered(p,f["paths"]) for f in fs.values()):
            errors.append("Unmapped production Kotlin: "+p)
    for p in git("ls-files","--others","--exclude-standard","-z").split(b"\0"):
        if p: errors.append("Untracked nonignored path; stage or ignore intentionally: "+p.decode())
    return errors

def candidates(records,q):
    q=q.casefold()
    exact=[r for r in records if q in (r["path"].casefold(),Path(r["path"]).name.casefold())]
    return exact or [r for r in records if q in r["path"].casefold()]

def graph(records):
    result={r["path"]:set() for r in records}
    names,fq={},{}
    for r in records:
        for s in r["symbols"]:
            names.setdefault(s["name"],set()).add(r["path"])
            fq.setdefault((r["package"]+"."+s["qualified"]).strip("."),set()).add(r["path"])
    for r in records:
        target=result[r["path"]]
        for imp in r["imports"]:
            target.update(fq.get(imp,()))
            if imp.endswith(".*"): target.update(x["path"] for x in records if x["package"]==imp[:-2])
        for ref in r["references"]:
            found=names.get(ref,())
            if len(found)==1: target.update(found)
        target.discard(r["path"])
    return result

def output(rows,args):
    total=len(rows)
    rows=rows[:args.limit]
    if args.json: print(json.dumps(dict(total=total,results=rows),ensure_ascii=False,indent=2))
    else:
        for row in rows: print(json.dumps(row,ensure_ascii=False))
        print(f"{len(rows)}/{total} results; narrow query before reading source.")

def main():
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument("command",choices="feature file symbol callers dependencies reverse-deps impact tests search changed update check stats".split())
    ap.add_argument("query",nargs="?",default="")
    ap.add_argument("--limit",type=int,default=20)
    ap.add_argument("--scope",choices=("all","main","test","androidTest"),default="all")
    ap.add_argument("--json",action="store_true")
    ap.add_argument("--require-parser",action="store_true")
    args=ap.parse_args()
    if args.limit<1: ap.error("--limit must be positive")
    if args.require_parser and PARSER is None: ap.error("Install scripts/index-requirements.txt")
    paths,fs=tracked(),features()
    cmd,q=args.command,args.query
    if cmd=="changed": output(stale(paths)[1],args); return 0
    if cmd=="update":
        dump(MANIFEST,inventory(paths))
        print(f"Inventory updated; {len(scan(paths))} source files indexed. Review feature contracts and stage inventory.")
        return 0
    if cmd=="check":
        errors=validate(paths,fs)
        for error in errors: print(error,file=sys.stderr)
        if errors: return 1
        print("Repository inventory and feature paths valid.")
        return 0
    if cmd=="feature": output(feature_matches(fs,q),args); return 0
    if cmd=="tests":
        output([dict(feature=f["id"],path=p,confidence="candidate") for f in feature_matches(fs,q) for p in paths if covered(p,f["test_candidates"])],args); return 0
    records=scan(paths)
    scoped=[r for r in records if args.scope=="all" or r["path"].startswith("app/src/"+args.scope+"/")]
    if cmd=="stats":
        counts={}
        for p in paths: counts[category(p)]=counts.get(category(p),0)+1
        output([dict(files=len(paths),categories=counts,features=len(fs),indexed_sources=len(records),symbols=sum(len(r["symbols"]) for r in records),parser="tree-sitter-kotlin" if PARSER else "regex-fallback",parse_error_files=[r["path"] for r in records if r["parse_error"]],stale=len(stale(paths)[1]))],args); return 0
    if not q: ap.error("query required")
    if cmd=="file":
        rows=[dict(path=r["path"],owner=r["owner"],backend=r["backend"],parse_error=r["parse_error"],imports=r["imports"],symbol_count=len(r["symbols"])) for r in candidates(scoped,q)]
        rows += [dict(path=r["path"],**s) for r in candidates(scoped,q) for s in r["symbols"]]
        if not rows: rows=[dict(path=p,category=category(p)) for p in paths if q.casefold() in p.casefold()]
    elif cmd=="symbol":
        rows=[dict(path=r["path"],backend=r["backend"],**s) for r in scoped for s in r["symbols"] if q.casefold() in (s["name"]+" "+s["qualified"]).casefold()]
        rows.sort(key=lambda s:(s["name"].casefold()!=q.casefold(),s["path"],s["line"]))
    elif cmd=="callers":
        rows=[dict(path=r["path"],confidence="lexical reference candidate; not resolved caller") for r in scoped if q.rsplit(".",1)[-1] in r["references"]]
    elif cmd in ("dependencies","reverse-deps","impact"):
        g=graph(records)
        targets={r["path"] for r in candidates(scoped,q)}
        deps=set().union(*(g[t] for t in targets)) if targets else set()
        reverse={p for p,edges in g.items() if edges&targets}
        rows=[dict(path=p,relationship="dependency candidate") for p in sorted(deps)] if cmd=="dependencies" else [dict(path=p,relationship="dependent candidate") for p in sorted(reverse)]
        if cmd=="impact": rows += [dict(feature=f["id"],test_candidates=f["test_candidates"]) for f in fs.values() if any(covered(p,f["paths"]) for p in targets|reverse)]
    else:
        rows=[dict(path=p,category=category(p)) for p in paths if q.casefold() in p.casefold()]
        rows += [dict(feature=f["id"],title=f["title"]) for f in feature_matches(fs,q)]
        rows += [dict(path=r["path"],owner=r["owner"]) for r in scoped if q.casefold() in r["owner"].casefold()]
        rows += [dict(path=r["path"],**s) for r in scoped for s in r["symbols"] if q.casefold() in s["name"].casefold()]
    output(rows,args)
    return 0

if __name__=="__main__":
    raise SystemExit(main())

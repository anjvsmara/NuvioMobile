"""Review-bound, target-independent tree assembly. Never checks out or publishes code."""
import argparse
from collections import Counter, defaultdict
import fnmatch
import hashlib
import json
from pathlib import Path
import tempfile
import time

from replay_v3 import SHA, canonical, feature_order, git, plan, tree


def digest(value):
    return hashlib.sha256(canonical(value)).hexdigest()


def safe_path(path):
    if (not isinstance(path, str) or not path or "\\" in path or
            any(ord(c) < 32 or ord(c) == 127 for c in path) or
            any(p.lower() in ("", ".", "..", ".git") for p in path.split("/"))):
        raise ValueError("invalid path")
    return path


def queue(path):
    parts = path.split("/")
    if path.startswith(".github/") or path.startswith("androidApp/") or path.endswith((".gradle.kts", ".toml")):
        return "build-distribution"
    if path.startswith("iosApp/") or "/iosMain/" in path or "/iosTest/" in path:
        return "ios-review"
    if path.startswith("docs/") or path.startswith("tools/"):
        return "documentation-tooling"
    for marker in ("features", "core"):
        if marker in parts and len(parts) > parts.index(marker) + 2:
            return "/".join(parts[parts.index(marker):parts.index(marker)+2])
    if "composeResources" in parts or "res" in parts:
        return "resources"
    return "shared-platform-review"


def rename_hints(old, new):
    """Only unique exact object+mode moves; modified/ambiguous renames need review."""
    removed, added = defaultdict(list), defaultdict(list)
    for path in old.keys() - new.keys():
        removed[tuple(old[path])].append(path)
    for path in new.keys() - old.keys():
        added[tuple(new[path])].append(path)
    return [dict(old=removed[k][0], new=added[k][0]) for k in sorted(removed.keys() & added.keys())
            if len(removed[k]) == len(added[k]) == 1]


def review_plan(repo, pins, catalog, additional=()):
    if set(pins) != {"base", "upstream", "extra"}:
        raise ValueError("three input pins required; target forbidden")
    base_plan = plan(repo, pins, catalog)
    trees = {k: tree(repo, v) for k, v in pins.items()}
    features, _ = feature_order(catalog)
    rows = {r["path"]: r for r in base_plan["rows"]}
    for path in additional:
        safe_path(path)
        if path in rows:
            raise ValueError("duplicate additional path")
        owners = sorted(k for k, f in features.items() if any(
            fnmatch.fnmatchcase(path, p) for p in f["paths"] + f["hooks"]))
        rows[path] = dict(path=path, objects={k: t.get(path) for k, t in trees.items()},
                          classification="explicit-additional", owners=owners,
                          group=owners[0] if len(owners) == 1 else "shared-review" if owners else "unmapped-review",
                          protected=True, disposition="unresolved", review="required")
    for path, row in rows.items():
        safe_path(path)
        row["queue"] = queue(path)
        row["suggestion"] = {"upstream-only": "upstream", "extra-only": "extra", "converged": "upstream"}.get(row["classification"], "manual")
    return dict(schema=1, pins=pins, catalog_sha256=base_plan["catalog_sha256"],
                additional=sorted(additional), rows=[rows[k] for k in sorted(rows)],
                rename_hints={k: rename_hints(trees["base"], trees[k]) for k in ("upstream", "extra")},
                approval="required")


def draft_ledger(prepared):
    decisions = []
    for row in prepared["rows"]:
        choice = row["suggestion"]
        decisions.append(dict(path=row["path"], choice=choice,
                              result=row["objects"].get(choice), reason=""))
    return dict(schema=1, plan_sha256=digest(prepared), decisions=decisions)


def historical_ledger(repo, pins, catalog, target):
    """Export decisions from an existing accepted tree; never infer future approval."""
    observed = plan(repo, dict(pins, target=target), catalog)
    independent = review_plan(repo, pins, catalog)
    existing = {r["path"] for r in independent["rows"]}
    additional = [r["path"] for r in observed["rows"] if r["path"] not in existing]
    prepared = review_plan(repo, pins, catalog, additional)
    target_objects = tree(repo, target)
    decisions = []
    for row in prepared["rows"]:
        value = target_objects.get(row["path"])
        choice = next((k for k in ("upstream", "extra", "base") if value == row["objects"][k]), "resolved")
        decisions.append(dict(path=row["path"], choice=choice, result=value,
                              reason="historical-tree-replay"))
    return prepared, dict(schema=1, plan_sha256=digest(prepared), decisions=decisions)


def assemble(repo, prepared, ledger, catalog, admitted_sha):
    """Explicit hash admission is an input binding, not proof of human approval."""
    if git(repo, "rev-parse", "--is-bare-repository").strip() != b"true":
        raise ValueError("disposable bare repository required")
    if prepared != review_plan(repo, prepared["pins"], catalog, prepared["additional"]):
        raise ValueError("plan mismatch")
    if set(ledger) != {"schema", "plan_sha256", "decisions"} or ledger["schema"] != 1 or ledger["plan_sha256"] != digest(prepared) or digest(ledger) != admitted_sha:
        raise ValueError("ledger binding mismatch")
    rows = {r["path"]: r for r in prepared["rows"]}
    decisions = {}
    resolved_blobs = set()
    for d in ledger["decisions"]:
        if set(d) != {"path", "choice", "result", "reason"} or d["path"] not in rows or d["path"] in decisions or not isinstance(d["reason"], str) or not d["reason"].strip():
            raise ValueError("invalid or duplicate decision")
        row, value = rows[d["path"]], d["result"]
        if value is not None and (not isinstance(value, list) or len(value) != 2 or value[0] not in ("100644", "100755", "120000", "160000") or not isinstance(value[1], str) or not SHA.fullmatch(value[1])):
            raise ValueError("invalid result object")
        if d["choice"] in row["objects"]:
            if value != row["objects"][d["choice"]]:
                raise ValueError("choice does not match pinned input")
        elif d["choice"] != "resolved" or (value is not None and value[0] == "160000"):
            raise ValueError("unrecognized choice or unpinned gitlink")
        if d["choice"] == "resolved" and value is not None:
            resolved_blobs.add(value[1])
        decisions[d["path"]] = value
    if resolved_blobs:
        checked = git(repo, "cat-file", "--batch-check=%(objectname) %(objecttype)",
                      data=("\n".join(sorted(resolved_blobs)) + "\n").encode()).decode().splitlines()
        if checked != [oid + " blob" for oid in sorted(resolved_blobs)]:
            raise ValueError("resolved object is missing or not a blob")
    if set(decisions) != set(rows):
        raise ValueError("incomplete decisions")
    upstream = tree(repo, prepared["pins"]["upstream"])
    desired = dict(upstream)
    for path, value in decisions.items():
        if value is None:
            desired.pop(path, None)
        else:
            desired[path] = value
    for path in desired:
        parts = path.split("/")
        if any("/".join(parts[:i]) in desired for i in range(1, len(parts))):
            raise ValueError("file-directory conflict")
    changed = sorted(p for p in set(upstream) | set(desired) if upstream.get(p) != desired.get(p))
    def entry(path, value):
        mode, oid = value or ("0", "0" * 40)
        return f"{mode} {oid}\t{path}".encode() + b"\0"
    with tempfile.TemporaryDirectory(prefix="extra-ledger-index-") as tmp:
        index = Path(tmp) / "index"
        git(repo, "read-tree", prepared["pins"]["upstream"], index=index)
        for remove in (True, False):
            data = b"".join(entry(p, None if remove else desired[p]) for p in changed if p in (upstream if remove else desired))
            if data:
                git(repo, "update-index", "-z", "--index-info", data=data, index=index)
        result = git(repo, "write-tree", index=index).decode().strip()
        actual = {}
        for record in git(repo, "ls-tree", "-rz", "--full-tree", result).split(b"\0"):
            if record:
                info, path = record.split(b"\t", 1)
                mode, _, oid = info.decode().split()
                actual[path.decode()] = [mode, oid]
        if actual != desired:
            raise ValueError("assembled entries mismatch")
    git(repo, "diff", "--check", prepared["pins"]["extra"], result, "--")
    return dict(tree=result, changed=len(changed), decisions=len(decisions),
                queues=dict(Counter(queue(p) for p in changed)), diff_check="pass",
                approval="external-review-required")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--repo", type=Path, required=True)
    p.add_argument("--catalog", type=Path, required=True)
    p.add_argument("--pins", type=Path, required=True)
    p.add_argument("--output", type=Path, required=True)
    p.add_argument("--historical-target")
    p.add_argument("--additional-paths", type=Path)
    p.add_argument("--ledger", type=Path)
    p.add_argument("--admit-sha256")
    args = p.parse_args()
    pins, catalog = (json.loads(f.read_text()) for f in (args.pins, args.catalog))
    if set(pins) != {"base", "upstream", "extra"}:
        raise ValueError("three input pins required")
    start = time.monotonic()
    if args.additional_paths and (args.historical_target or args.ledger):
        raise ValueError("additional paths only for planning")
    additional = json.loads(args.additional_paths.read_text()) if args.additional_paths else []
    if not isinstance(additional, list):
        raise ValueError("additional paths must be a list")
    prepared = review_plan(args.repo, pins, catalog, additional)
    summary = dict(mode="plan-only", review_required=True)
    ledger = None
    if args.historical_target:
        if args.ledger or args.admit_sha256:
            raise ValueError("historical and reviewed input modes are exclusive")
        prepared, ledger = historical_ledger(args.repo, pins, catalog, args.historical_target)
        result = assemble(args.repo, prepared, ledger, catalog, digest(ledger))
        expected = git(args.repo, "rev-parse", args.historical_target + "^{tree}").decode().strip()
        if result["tree"] != expected:
            raise ValueError("historical comparison mismatch")
        summary.update(mode="historical-replay", expected=expected, exact_tree=True, result=result)
    elif args.ledger:
        bundle = json.loads(args.ledger.read_text())
        if set(bundle) != {"plan", "ledger"} or bundle["plan"]["pins"] != pins:
            raise ValueError("invalid review bundle")
        prepared, ledger = bundle["plan"], bundle["ledger"]
        summary.update(mode="reviewed-input", result=assemble(args.repo, prepared, ledger, catalog, args.admit_sha256))
    elif args.admit_sha256:
        raise ValueError("ledger required")
    summary.update(plan_sha256=digest(prepared), paths=len(prepared["rows"]),
                   queues=dict(Counter(r["queue"] for r in prepared["rows"])),
                   rename_hints={k: len(v) for k, v in prepared["rename_hints"].items()},
                   elapsed_seconds=round(time.monotonic()-start, 3))
    args.output.mkdir(parents=True, exist_ok=False)
    (args.output / "plan.json").write_bytes(canonical(prepared))
    if ledger is not None:
        summary["ledger_sha256"] = digest(ledger)
        (args.output / "review-bundle.json").write_bytes(canonical(dict(plan=prepared, ledger=ledger)))
    else:
        (args.output / "draft-bundle.json").write_bytes(canonical(dict(plan=prepared, ledger=draft_ledger(prepared))))
    (args.output / "summary.json").write_bytes(canonical(summary))
    print(json.dumps(summary, sort_keys=True))


if __name__ == "__main__":
    main()

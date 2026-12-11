"""Read-only planner and explicit known-target replay in a disposable bare Git repo."""
import argparse
import fnmatch
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import time

SHA = re.compile(r"[0-9a-f]{40}\Z")


def git(repo, *args, data=None, index=None):
    env = {k: v for k, v in os.environ.items() if not k.startswith("GIT_")}
    env.update(GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=os.devnull,
               GIT_NO_REPLACE_OBJECTS="1", GIT_TERMINAL_PROMPT="0", LC_ALL="C")
    if index is not None:
        env["GIT_INDEX_FILE"] = str(index)
    result = subprocess.run(["git", "-C", str(repo), *args], input=data,
                            stdout=subprocess.PIPE, stderr=subprocess.PIPE, env=env)
    if result.returncode:
        raise ValueError(f"git {args[0]} failed (exit {result.returncode})")
    return result.stdout


def tree(repo, pin):
    if not isinstance(pin, str) or not SHA.fullmatch(pin):
        raise ValueError("full commit SHA required")
    if git(repo, "rev-parse", "--verify", pin + "^{commit}").decode().strip() != pin:
        raise ValueError("commit mismatch")
    result = {}
    for row in git(repo, "ls-tree", "-rz", "--full-tree", pin).split(b"\0"):
        if not row:
            continue
        info, raw = row.split(b"\t", 1)
        mode, kind, oid = info.decode("ascii").split()
        path = raw.decode("utf-8", errors="strict")
        if (any(ord(c) < 32 or ord(c) == 127 for c in path) or
                any(p.lower() in ("", ".", "..", ".git") for p in path.split("/")) or
                path in result or not SHA.fullmatch(oid) or
                (mode, kind) not in {("100644", "blob"), ("100755", "blob"),
                                     ("120000", "blob"), ("160000", "commit")}):
            raise ValueError("unsupported tree entry")
        result[path] = [mode, oid]
    return result


def canonical(value):
    return (json.dumps(value, sort_keys=True, ensure_ascii=True, separators=(",", ":")) + "\n").encode()


def feature_order(catalog):
    features = {f["id"]: f for f in catalog["features"]}
    if len(features) != len(catalog["features"]) or set(features) & {"shared-review", "unmapped-review"}:
        raise ValueError("duplicate feature")
    order = []
    while len(order) < len(features):
        ready = sorted(k for k, f in features.items() if k not in order and
                       set(f["depends_on"]) <= set(order))
        if not ready:
            raise ValueError("unresolved feature dependency")
        order.extend(ready)
    return features, order


def plan(repo, pins, catalog):
    if set(pins) not in ({"base", "upstream", "extra"}, {"base", "upstream", "extra", "target"}):
        raise ValueError("unexpected pin keys")
    trees = {key: tree(repo, pin) for key, pin in pins.items()}
    for child in ("upstream", "extra"):
        git(repo, "merge-base", "--is-ancestor", pins["base"], pins[child])
    if "target" in pins:
        for parent in ("upstream", "extra"):
            git(repo, "merge-base", "--is-ancestor", pins[parent], pins["target"])
    features, order = feature_order(catalog)
    rows = []
    for path in sorted(set().union(*(set(t) for t in trees.values()))):
        objects = {k: t.get(path) for k, t in trees.items()}
        old, new, extra = (objects[k] for k in ("base", "upstream", "extra"))
        if old == new == extra and ("target" not in objects or objects["target"] == old):
            continue
        classification = ("unchanged-input" if old == new == extra else
                          "upstream-only" if old == extra else "extra-only" if old == new else
                          "converged" if new == extra else "overlap")
        owners = sorted(k for k, f in features.items() if any(
            fnmatch.fnmatchcase(path, pattern) for pattern in f["paths"] + f["hooks"]))
        group = owners[0] if len(owners) == 1 else "shared-review" if owners else "unmapped-review"
        disposition = "unresolved"
        if "target" in objects:
            disposition = ("matches-upstream" if objects["target"] == new else
                           "retains-extra" if objects["target"] == extra else "adapted")
        rows.append(dict(path=path, objects=objects, classification=classification, owners=owners,
                         group=group, protected=not owners or any(features[k]["protected"] for k in owners),
                         disposition=disposition, review="required"))
    return dict(schema=1, mode="known-target" if "target" in pins else "planning-only",
                pins=pins, catalog_sha256=hashlib.sha256(canonical(catalog)).hexdigest(),
                feature_order=order + ["shared-review", "unmapped-review"], rows=rows)


def replay_known(repo, manifest, catalog):
    if manifest != plan(repo, manifest["pins"], catalog) or manifest["mode"] != "known-target":
        raise ValueError("manifest mismatch or target absent")
    if git(repo, "rev-parse", "--is-bare-repository").strip() != b"true":
        raise ValueError("replay requires disposable bare repository")
    pins = manifest["pins"]
    changes = [r for r in manifest["rows"] if r["objects"]["upstream"] != r["objects"]["target"]]
    def record(row, value):
        mode, oid = value if value else ("0", "0" * 40)
        return f"{mode} {oid}\t{row['path']}".encode() + b"\0"
    with tempfile.TemporaryDirectory(prefix="extra-replay-index-") as tmp:
        index = Path(tmp) / "index"
        git(repo, "read-tree", pins["upstream"], index=index)
        # Remove all changed old entries first: handles file/directory transitions.
        removed = [r for r in changes if r["objects"]["upstream"] is not None]
        if removed:
            git(repo, "update-index", "-z", "--index-info", data=b"".join(record(r, None) for r in removed), index=index)
        groups = {}
        for group in manifest["feature_order"]:
            rows = [r for r in changes if r["group"] == group]
            if not rows:
                continue
            added = [r for r in rows if r["objects"]["target"] is not None]
            if added:
                git(repo, "update-index", "-z", "--index-info", data=b"".join(record(r, r["objects"]["target"]) for r in added), index=index)
            groups[group] = len(rows)
        actual = git(repo, "write-tree", index=index).decode().strip()
    expected = git(repo, "rev-parse", pins["target"] + "^{tree}").decode().strip()
    if actual != expected or sum(groups.values()) != len(changes):
        raise ValueError("reconstructed tree mismatch")
    git(repo, "diff", "--check", pins["extra"], pins["target"], "--")
    return dict(tree=actual, expected=expected, changed=len(changes), groups=groups,
                additions=sum(r["objects"]["upstream"] is None for r in changes),
                deletions=sum(r["objects"]["target"] is None for r in changes),
                exact_tree=True, integration_diff_check="pass", approval="not-implied")


def version_check(repo, target, expected):
    root = "composeApp/src/"
    paths = {"ui": root + "commonMain/kotlin/com/nuvio/app/features/settings/AboutSettingsPage.kt",
             "test": root + "androidHostTest/kotlin/com/nuvio/app/core/ui/SelectivePolishTest.kt",
             "workflow": ".github/workflows/extra26-signed-candidate.yml"}
    label, base, code = (expected[k] for k in ("label", "version_name", "version_code"))
    if not re.fullmatch(r"Nuvio Extra \d+\.\d+", label) or not re.fullmatch(r"\d+\.\d+\.\d+-beta\.\d+", base) or not isinstance(code, int) or code <= 0:
        raise ValueError("invalid release expectation")
    def read(k):
        return git(repo, "show", target + ":" + paths[k]).decode()
    ui, test, workflow = (read(k) for k in ("ui", "test", "workflow"))
    if (re.findall(r'text\s*=\s*"(Nuvio Extra \d+\.\d+)"', ui) != [label] or
            re.findall(r'onNodeWithText\("(Nuvio Extra \d+\.\d+)"\)\.assertIsDisplayed\(\)', test) != [label] or
            'onNodeWithText("Upstream", substring = true).assertDoesNotExist()' not in test or
            re.findall(r"-Pnuvio\.app\.versionName=([\w.\-]+)", workflow) != [base, base] or
            re.findall(r'-Pnuvio\.extra\.versionCode="?(\d+)', workflow) != [str(code), str(code)] or
            set(re.findall(r"extra-(\d{5,})(?!\d)", workflow)) != {"100040", str(code)} or
            f"versionCode='{code}' versionName='{base}'" not in workflow or "--draft --title" not in workflow):
        raise ValueError("release version contract mismatch")
    return "pass"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", required=True, type=Path)
    parser.add_argument("--pins", required=True, type=Path)
    parser.add_argument("--catalog", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--replay-known-target", action="store_true")
    parser.add_argument("--version", type=Path)
    args = parser.parse_args()
    started = time.monotonic()
    pins, catalog = (json.loads(p.read_text()) for p in (args.pins, args.catalog))
    manifest = plan(args.repo, pins, catalog)
    args.output.mkdir(parents=True, exist_ok=False)
    raw = canonical(manifest)
    (args.output / "plan.json").write_bytes(raw)
    report = {"manifest_sha256": hashlib.sha256(raw).hexdigest(), "paths": len(manifest["rows"]),
              "review_required": True, "mode": manifest["mode"], "replay": "not-requested"}
    if args.replay_known_target:
        report["replay"] = replay_known(args.repo, manifest, catalog)
    if args.version:
        report["version_preflight"] = version_check(args.repo, pins["target"], json.loads(args.version.read_text()))
    report["elapsed_seconds"] = round(time.monotonic() - started, 3)
    (args.output / "summary.json").write_bytes(canonical(report))
    print(json.dumps(report, sort_keys=True))


if __name__ == "__main__":
    main()

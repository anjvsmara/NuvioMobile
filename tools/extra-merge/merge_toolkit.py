#!/usr/bin/env python3
"""Audit precisely pinned Git commits using a disposable object database."""

import argparse
from collections import defaultdict
from dataclasses import asdict, dataclass
from fnmatch import fnmatchcase
from html import escape
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile


OID = re.compile(r"(?:[0-9a-f]{40}|[0-9a-f]{64})\Z")
FULL_GATES = (
    "Review exact diff and protected invariants",
    "Full Android host tests before integration or candidate",
    "Android debug packaging at final integration validation",
    "Signed-candidate verification and device acceptance when authorized",
)


def git(repo, *args, allowed=(0,)):
    env = {key: value for key, value in os.environ.items() if not key.startswith("GIT_")}
    env.update(GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=os.devnull,
               GIT_CONFIG_SYSTEM=os.devnull, GIT_NO_REPLACE_OBJECTS="1",
               GIT_NO_LAZY_FETCH="1", GIT_OPTIONAL_LOCKS="0", LC_ALL="C")
    result = subprocess.run(["git", "-C", str(repo), *args], env=env,
                            capture_output=True, check=False)
    if result.returncode not in allowed:
        # Git diagnostics can contain a repository path, URL or source excerpt.
        raise ValueError(f"Git {args[0]} failed (exit {result.returncode}); check local objects and Git version")
    return result


def fields(data):
    return data.decode("utf-8", "surrogateescape").rstrip("\0").split("\0") if data else []


@dataclass(frozen=True)
class Change:
    status: str
    old_path: str | None
    new_path: str | None
    old_mode: str
    new_mode: str
    old_oid: str
    new_oid: str

    @property
    def paths(self):
        return {path for path in (self.old_path, self.new_path) if path is not None}


def changes(repo, base, tip):
    raw = git(repo, "diff", "--raw", "-z", "--no-abbrev", "--find-renames=50%",
              "-l0", "--no-ext-diff", "--no-textconv", base, tip, "--").stdout
    tokens = iter(fields(raw))
    result = []
    for header in tokens:
        old_mode, new_mode, old_oid, new_oid, status = header[1:].split()
        path = next(tokens)
        old_path = None if status == "A" else path
        new_path = next(tokens) if status.startswith(("R", "C")) else path
        if status == "D":
            new_path = None
        result.append(Change(status, old_path, new_path, old_mode, new_mode, old_oid, new_oid))
    return result


def is_dependency(path):
    name = path.rsplit("/", 1)[-1]
    return (name.endswith((".gradle", ".gradle.kts", ".versions.toml", ".lockfile", ".podspec"))
            or name in {".gitmodules", "gradle.properties", "gradle-wrapper.properties",
                        "Package.swift", "Package.resolved", "Podfile", "Podfile.lock",
                        "project.pbxproj", "gradle.lockfile", "verification-metadata.xml",
                        "package.json", "package-lock.json", "yarn.lock", "pnpm-lock.yaml"})


def matches(path, patterns):
    return any(fnmatchcase(path, pattern) for pattern in patterns)


def change_flags(change):
    flags = set()
    if change.status.startswith("R"):
        flags.add("rename")
    if change.status == "D":
        flags.add("deletion")
    if change.status == "T":
        flags.add("type-change")
    if change.old_mode == "160000" or change.new_mode == "160000":
        flags.update(("gitlink", "dependency"))
    if any(is_dependency(path) for path in change.paths):
        flags.add("dependency")
    if any(path.startswith(".github/") for path in change.paths):
        flags.add("automation")
    if any(path.rsplit("/", 1)[-1] == ".gitattributes" for path in change.paths):
        flags.add("merge-policy")
    return flags


def load_features(path):
    catalog = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(catalog, dict) or catalog.get("schema_version") != 1:
        raise ValueError("feature catalog requires schema_version 1")
    features = catalog.get("features")
    if not isinstance(features, list) or not features:
        raise ValueError("feature catalog must contain a nonempty features list")
    seen = set()
    for feature in features:
        if not isinstance(feature, dict):
            raise ValueError("feature entries must be objects")
        name = feature.get("id")
        if not isinstance(name, str) or not re.fullmatch(r"[a-z][a-z0-9-]{0,63}", name) or name in seen:
            raise ValueError("feature IDs must be unique lowercase slugs")
        seen.add(name)
        if type(feature.get("protected")) is not bool:
            raise ValueError("feature protected flag must be boolean")
        for key in ("paths", "hooks", "invariants", "targeted_checks", "depends_on"):
            value = feature.get(key)
            if not isinstance(value, list) or not all(isinstance(item, str) and item.strip() for item in value):
                raise ValueError(f"{name}.{key} must be a list of nonempty strings")
        for key in ("invariants", "targeted_checks"):
            if not feature[key]:
                raise ValueError(f"{name}.{key} must be nonempty")
        if not feature["paths"] and not feature["hooks"]:
            raise ValueError(f"{name} must define a path or hook")
    if any(set(f["depends_on"]) - (seen - {f["id"]}) for f in features):
        raise ValueError("depends_on must refer to other feature IDs")
    return sorted(features, key=lambda f: f["id"])


def same_result(left, right):
    return (left.old_path, left.new_path, left.new_mode, left.new_oid) == (
        right.old_path, right.new_path, right.new_mode, right.new_oid)


def inventory(upstream, extra, features, conflicts, candidate):
    rows = [{"side": side, **asdict(change), "flags": sorted(change_flags(change)),
             "matches": {}, "overlaps": []}
            for side, entries in (("upstream", upstream), ("extra", extra), ("candidate", candidate))
            for change in entries]
    upstream_paths = defaultdict(set)
    for i, change in enumerate(upstream):
        for path in change.paths:
            upstream_paths[path].add(i)

    for i, change in enumerate(extra, start=len(upstream)):
        for index in sorted(set().union(*(upstream_paths[path] for path in change.paths))):
            rows[i]["overlaps"].append({"change": index, "identical_result": same_result(change, upstream[index])})
            rows[index]["overlaps"].append({"change": i, "identical_result": same_result(change, upstream[index])})

    for row, change in zip(rows, upstream + extra + candidate):
        flags = set(row["flags"])
        for feature in features:
            points = sorted(path for path in change.paths if matches(path, feature["hooks"]))
            owned = sorted(path for path in change.paths if matches(path, feature["paths"]))
            if points or owned:
                row["matches"][feature["id"]] = {"feature_paths": owned, "integration_points": points}
                if feature["protected"]:
                    flags.add("protected")
        if row["side"] != "candidate" and change.paths & conflicts:
            flags.add("textual-conflict")
        if row["overlaps"]:
            flags.add("shared-path")
        if not row["matches"]:
            flags.add("unmapped-" + row["side"])
        row["flags"] = sorted(flags)
        if row["side"] == "candidate":
            row["review_route"] = "review-exact-candidate-change"
        elif row["side"] == "upstream":
            row["review_route"] = "review-shared-upstream" if row["overlaps"] else "review-original-first"
        elif row["overlaps"] and all(item["identical_result"] for item in row["overlaps"]):
            row["review_route"] = "check-upstream-equivalence"
        elif flags & {"shared-path", "textual-conflict", "protected", "dependency", "merge-policy"}:
            row["review_route"] = "review-three-way-and-invariants"
        elif not row["matches"]:
            row["review_route"] = "assign-feature-ownership"
        else:
            row["review_route"] = "review-extra-adaptation"
    return rows


def manifests(rows, features, pins, disposition):
    report = {}
    disposition_rows = disposition["rows"] if disposition else []
    for feature in features:
        name = feature["id"]
        indices = [i for i, row in enumerate(rows) if name in row["matches"]]
        disposition_indices = [i for i, row in enumerate(disposition_rows) if name in row["feature_ids"]]
        if not indices and not disposition_indices:
            continue
        changes_by_side = {side: [i for i in indices if rows[i]["side"] == side]
                           for side in ("extra", "upstream", "candidate")}
        report[name] = {
            **feature, "pins": pins, "changes": changes_by_side,
            "disposition_indices": disposition_indices,
            "risk_flags": sorted({flag for i in indices for flag in rows[i]["flags"]}),
            "review_status": "pending",
            "rollback": "Discard the proposed adaptation before integration; seek approval for a forward revert after integration.",
        }
    return report


def verification_plan(rows, features, manifest, conflicts, checks):
    affected = set(manifest)
    while True:
        expanded = affected | {
            f["id"] for f in features if set(f["depends_on"]) & affected
        }
        if expanded == affected:
            break
        affected = expanded
    reasons = sorted({flag for row in rows for flag in row["flags"]
                      if flag in {"protected", "dependency", "automation", "unmapped-extra", "unmapped-candidate",
                                  "deletion", "rename", "type-change", "shared-path", "merge-policy"}})
    if conflicts:
        reasons.append("textual-conflict")
    if "fail" in checks.values():
        reasons.append("diff-check-failed")
    if any(row["side"] == "upstream" and not row["matches"] for row in rows):
        reasons.append("unmapped-upstream")
    return {
        "affected_features": sorted(affected),
        "targeted_checks": sorted({check for f in features if f["id"] in affected for check in f["targeted_checks"]}),
        "early_full_android_reasons": sorted(set(reasons)),
        "batching": "Consolidate duplicate checks and batch independently reviewed low-risk changes for local iteration.",
        "required_gates": list(FULL_GATES),
        "test_status": "not-run",
    }


WHITESPACE = {
    b"trailing whitespace": "trailing-whitespace",
    b"space before tab in indent": "space-before-tab",
    b"tab in indent": "tab-in-indent",
    b"indent with spaces": "space-indent",
    b"new blank line at EOF": "blank-line-at-eof",
    b"leftover conflict marker": "conflict-marker",
}
DIAGNOSTIC = re.compile(rb"(.*):([0-9]{1,12}): ([a-zA-Z ,.-]+)\Z", re.DOTALL)


def diagnostic_rows(output, paths, exit_code):
    """Accept only Git diagnostic headers for known paths and fixed categories."""
    paths = {path.encode("utf-8", "surrogateescape") for path in paths}
    multiline = defaultdict(list)
    for path in sorted(paths, key=len, reverse=True):
        if b"\n" in path:
            multiline[path.split(b"\n", 1)[0]].append(path)
    lines = output.split(b"\n")
    diagnostics = []
    i = 0
    while i < len(lines):
        line = lines[i]
        i += 1
        for path in multiline.get(line, ()):
            tail = path.split(b"\n")[1:]
            count = len(tail)
            if lines[i:i + count - 1] == tail[:-1] and i + count <= len(lines):
                last = lines[i + count - 1]
                if last.startswith(tail[-1] + b":"):
                    line = path + last[len(tail[-1]):]
                    i += count
                    break
        match = DIAGNOSTIC.fullmatch(line)
        if not match or match[1] not in paths:
            continue
        reasons = match[3].rstrip(b".").split(b", ")
        matched = [WHITESPACE[reason] for reason in reasons if reason in WHITESPACE]
        categories = matched if len(matched) == len(reasons) else matched + ["unclassified-git-diagnostic"]
        for category in categories:
            diagnostics.append({"path": match[1].decode("utf-8", "surrogateescape"),
                                "line": int(match[2]), "category": category, "exit_code": exit_code})
        # Git prints one added-source line after a whitespace finding with a final period.
        if (i < len(lines) and match[3].endswith(b".") and b"new blank line at EOF" not in reasons
                and lines[i].startswith(b"+")):
            i += 1
    if exit_code and not diagnostics:
        diagnostics.append({"path": None, "line": None, "category": "unclassified-git-diagnostic",
                            "exit_code": exit_code})
    return diagnostics


def check_diff(repo, left, right, known_paths):
    result = git(repo, "diff", "--check", "--no-ext-diff", "--no-textconv",
                 left, right, "--", allowed=(0, 2))
    if result.returncode and known_paths is None:
        known_paths = set().union(*(c.paths for c in changes(repo, left, right)))
    diagnostics = diagnostic_rows(result.stdout + result.stderr, known_paths or (), result.returncode)
    return {"from": left, "to": right, "status": "fail" if result.returncode else "pass",
            "exit_code": result.returncode, "diagnostics": diagnostics}


def tree_entries(repo, ref):
    entries = {}
    for record in fields(git(repo, "ls-tree", "-r", "-z", ref).stdout):
        header, path = record.split("\t", 1)
        mode, _, oid = header.split()
        entries[path] = {"mode": mode, "oid": oid}
    return entries


def candidate_dispositions(repo, pins, upstream_changes, features, ledger):
    relevant_pins = {name: pins[name] for name in ("base", "upstream", "integration")}
    decisions = {}
    if ledger is not None:
        if (not isinstance(ledger, dict) or ledger.get("schema_version") != 1
                or ledger.get("pins") != relevant_pins or not isinstance(ledger.get("entries"), list)):
            raise ValueError("deferred ledger must use schema 1 and match base, upstream and integration pins")
        for entry in ledger["entries"]:
            if (not isinstance(entry, dict) or not isinstance(entry.get("path"), str)
                    or not entry["path"] or entry["path"] in decisions):
                raise ValueError("deferred ledger paths must be nonempty and unique")
            if any(not isinstance(entry.get(key), str) or not re.fullmatch(r"[A-Za-z0-9._-]{1,100}", entry[key])
                   for key in ("reason", "approval_ref", "test_ref")):
                raise ValueError("deferred entries require reason, approval_ref and test_ref identifiers")
            decisions[entry["path"]] = {key: entry[key] for key in ("reason", "approval_ref", "test_ref")}

    base, upstream, prior, candidate = (tree_entries(repo, pins[name])
                                        for name in ("base", "upstream", "integration", "candidate"))
    upstream_paths = set().union(*(row.paths for row in upstream_changes))
    compared_paths = upstream_paths | {path for path in base.keys() | prior.keys() | candidate.keys()
                                       if base.get(path) != prior.get(path) or prior.get(path) != candidate.get(path)}
    rows = []
    counts = {}
    for path in sorted(compared_paths | decisions.keys()):
        incoming, before, after = upstream.get(path), prior.get(path), candidate.get(path)
        is_upstream = path in upstream_paths
        if is_upstream and after == incoming:
            status = "exact"
        else:
            status = "retained" if after == before else "adapted"
        decision = decisions.get(path)
        if decision and is_upstream and status == "retained":
            status = "deferred"
        ledger_status = ("applied" if status == "deferred" else "needs-review") if decision else None
        origin = ("upstream-delta" if is_upstream else "outside-upstream-delta") if path in compared_paths else "ledger-only"
        feature_ids = [feature["id"] for feature in features
                       if matches(path, feature["paths"]) or matches(path, feature["hooks"])]
        rows.append({"path": path, "origin": origin, "disposition": status,
                     "base": base.get(path), "upstream": incoming, "integration": before, "candidate": after,
                     "feature_ids": feature_ids, "review_status": "unreviewed",
                     "deferred_record": decision, "ledger_status": ledger_status})
        origin_counts = counts.setdefault(origin, dict.fromkeys(("exact", "adapted", "retained", "deferred"), 0))
        origin_counts[status] += 1
    return {"baseline": pins["integration"], "candidate": pins["candidate"], "counts_by_origin": counts,
            "rows": rows, "ledger_review_needed": sum(row["ledger_status"] == "needs-review" for row in rows)}


def analyze(source, pins, features, ledger=None):
    if ("integration" in pins) != ("candidate" in pins):
        raise ValueError("integration and candidate pins must be supplied together")
    if ledger is not None and "candidate" not in pins:
        raise ValueError("a deferred ledger requires the integration and candidate pins")
    if not all(OID.fullmatch(pin) for pin in pins.values()):
        raise ValueError("use full lowercase commit IDs for all pins")
    if git(source, "rev-parse", "--is-shallow-repository").stdout.strip() != b"false":
        raise ValueError("complete available ancestry is required; shallow repositories are unsupported")
    fmt = git(source, "rev-parse", "--show-object-format").stdout.decode().strip()
    object_dir = git(source, "rev-parse", "--path-format=absolute", "--git-path", "objects").stdout
    if object_dir.count(b"\n") != 1:
        raise ValueError("Git object directory with a newline is unsupported")
    with tempfile.TemporaryDirectory(prefix="extra-merge-") as temp:
        repo = Path(temp)
        git(repo, "init", "--bare", f"--object-format={fmt}", "--template=")
        (repo / "objects/info/alternates").write_bytes(object_dir)
        for pin in pins.values():
            resolved = git(repo, "rev-parse", "--verify", "--end-of-options", pin + "^{commit}")
            if resolved.stdout.decode().strip() != pin:
                raise ValueError("each pin must identify a commit directly")
        base, upstream, extra = (pins[name] for name in ("base", "upstream", "extra"))
        bases = git(repo, "merge-base", "--all", extra, upstream, allowed=(0, 1))
        if bases.stdout.decode().splitlines() != [base]:
            raise ValueError("base pin must be the unique actual common merge base")
        candidate = pins.get("candidate")
        if candidate:
            for left, right in (("base", "integration"), ("integration", "candidate")):
                if git(repo, "merge-base", "--is-ancestor", pins[left], pins[right],
                       allowed=(0, 1)).returncode:
                    raise ValueError(f"{left} pin must be an ancestor of {right}")
        upstream_changes, extra_changes = (changes(repo, base, tip) for tip in (upstream, extra))
        simulated = git(repo, "merge-tree", "--write-tree", "--name-only", "--no-messages", "-z",
                        extra, upstream, allowed=(0, 1))
        tree, *paths = fields(simulated.stdout)
        if not OID.fullmatch(tree) or bool(paths) != bool(simulated.returncode):
            raise ValueError("unexpected merge-tree output; check Git version")
        conflicts = set(paths)
        details = {
            "upstream": check_diff(repo, base, upstream, set().union(*(c.paths for c in upstream_changes))),
            "extra": check_diff(repo, base, extra, set().union(*(c.paths for c in extra_changes))),
            "simulation": {"from": base, "to": None, "status": "not-applicable",
                           "exit_code": None, "diagnostics": []} if conflicts else check_diff(repo, base, tree, None),
        }
        disposition = None
        candidate_changes = []
        if candidate:
            integration = pins["integration"]
            candidate_changes = changes(repo, integration, candidate)
            details["integration_to_candidate"] = check_diff(
                repo, integration, candidate, set().union(*(c.paths for c in candidate_changes)))
            disposition = candidate_dispositions(repo, pins, upstream_changes, features, ledger)
    checks = {name: detail["status"] for name, detail in details.items()}
    rows = inventory(upstream_changes, extra_changes, features, conflicts, candidate_changes)
    grouped = manifests(rows, features, pins, disposition)
    return {
        "schema_version": 2,
        "execution_status": "completed",
        "candidate_diff_gate": checks.get("integration_to_candidate", "not-requested"),
        "pins": pins,
        "counts": {"upstream": len(upstream_changes), "extra": len(extra_changes),
                   "upstream_paths": len(set().union(*(c.paths for c in upstream_changes))),
                   "candidate_entries": len(candidate_changes),
                   "unmapped_candidate_entries": sum("unmapped-candidate" in row["flags"] for row in rows),
                   "shared_upstream_entries": sum(bool(row["overlaps"]) for row in rows if row["side"] == "upstream"),
                   "conflict_paths": len(conflicts),
                   "unmapped_extra_entries": sum("unmapped-extra" in row["flags"] for row in rows)},
        "merge_simulation": {"status": "conflicts" if conflicts else "textually-clean",
                             "paths": sorted(conflicts)},
        "diff_check": checks,
        "diff_check_details": details,
        "candidate_disposition_manifest": disposition,
        "changes": rows,
        "feature_patch_manifest": grouped,
        "verification": verification_plan(rows, features, grouped, conflicts, checks),
    }


def inline(value):
    return "<code>" + escape(json.dumps(value, ensure_ascii=True)[1:-1]) + "</code>"


def markdown(report, max_rows):
    counts, plan = report["counts"], report["verification"]
    early = plan["early_full_android_reasons"]
    lines = ["# Extra Merge Toolkit — laporan audit", "",
             *(f"- {name}: `{oid}`" for name, oid in report["pins"].items()),
             f"- Perubahan upstream {counts['upstream']} entri / {counts['upstream_paths']} path, Extra {counts['extra']}, "
             f"overlap upstream {counts['shared_upstream_entries']}.",
             f"- Eksekusi audit {report['execution_status']}; gate diff integration → candidate "
             f"{report['candidate_diff_gate']}.",
             f"- Konflik simulasi Git {counts['conflict_paths']}, entri Extra belum dipetakan "
             f"{counts['unmapped_extra_entries']}, entri kandidat belum dipetakan {counts['unmapped_candidate_entries']}.",
             f"- Git diff --check: upstream {report['diff_check']['upstream']}, Extra {report['diff_check']['extra']}, simulasi {report['diff_check']['simulation']}.",
             "- Review semantik dan tes Android masih diperlukan.", "",
             "## Prioritas review", ""]
    candidates = [
        ("Gate kandidat", item["path"] or "(path tidak tersedia)",
         (item["category"], f"baris {item['line']}", f"exit {item['exit_code']}"))
        for item in report["diff_check_details"].get("integration_to_candidate", {}).get("diagnostics", [])
    ]
    candidates += [("Konflik simulasi Git", path, ()) for path in report["merge_simulation"]["paths"]]
    priority = ("protected", "dependency", "automation", "shared-path", "unmapped-extra", "unmapped-candidate", "rename", "deletion", "type-change", "merge-policy")
    rows = [row for row in report["changes"]
            if set(row["flags"]) & set(priority) and "textual-conflict" not in row["flags"]]
    rows.sort(key=lambda row: tuple(flag not in row["flags"] for flag in priority))
    candidates += [(row["side"], row["new_path"] or row["old_path"], row["flags"]) for row in rows]
    for label, path, flags in candidates[:max_rows]:
        display = path if len(path) <= 160 else path[:157] + "..."
        suffix = " — " + ", ".join(flags) if flags else ""
        lines.append(f"- {label} {inline(display)}{suffix}")
    lines.extend([f"- {max(0, len(candidates) - max_rows)} baris prioritas tambahan ada di audit.json.",
                  "", "## Manifest per fitur", ""])
    if report["candidate_disposition_manifest"]:
        manifest = report["candidate_disposition_manifest"]
        for origin, totals in manifest["counts_by_origin"].items():
            lines.append(f"- {origin}: " + ", ".join(f"{status} {count}" for status, count in totals.items()) + ".")
        lines.append(f"- Entri ledger yang perlu review ulang: {manifest['ledger_review_needed']}.")
    groups = report["feature_patch_manifest"]
    ranked_groups = sorted(groups, key=lambda name: ("textual-conflict" not in groups[name]["risk_flags"],
                                                     not groups[name]["protected"], name))
    for name in ranked_groups[:8]:
        feature = groups[name]
        extra_count = len(feature["changes"]["extra"])
        upstream_count = len(feature["changes"]["upstream"])
        protected = " · terproteksi" if feature["protected"] else ""
        lines.append(f"- {name}: {extra_count} Extra, {upstream_count} upstream{protected}.")
    lines.extend([f"- {max(0, len(groups) - 8)} fitur tambahan. Detail dan posisi integrasi ada di audit.json.",
                  "", "## Pengujian", ""])
    lines.extend(f"- {gate}" for gate in plan["required_gates"])
    if early:
        lines.append("- Pertimbangkan full Android lebih awal karena " + ", ".join(early) + ".")
    lines.append(f"- {len(plan['targeted_checks'])} pemeriksaan terarah unik tercantum di audit.json. Semua tes berstatus belum dijalankan.")
    return "\n".join(lines) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", required=True, type=Path)
    for pin in ("base", "upstream", "extra"):
        parser.add_argument("--" + pin, required=True)
    parser.add_argument("--integration", help="prior integration commit for the exact diff gate")
    parser.add_argument("--candidate", help="candidate commit to check against integration")
    parser.add_argument("--deferred-ledger", type=Path)
    parser.add_argument("--features", type=Path, default=Path(__file__).with_name("features.json"))
    parser.add_argument("--out", required=True, type=Path, help="new output directory outside the audited repository")
    parser.add_argument("--max-rows", type=int, default=16)
    args = parser.parse_args()
    try:
        if not 0 <= args.max_rows <= 40:
            raise ValueError("--max-rows must be between 0 and 40")
        root = git(args.repo, "rev-parse", "--show-toplevel", allowed=(0, 128))
        protected_roots = [Path(os.fsdecode(root.stdout.rstrip(b"\n"))).resolve()] if root.returncode == 0 else []
        protected_roots.append(Path(os.fsdecode(git(args.repo, "rev-parse", "--absolute-git-dir")
                                               .stdout.rstrip(b"\n"))).resolve())
        protected_roots.append(Path(os.fsdecode(git(args.repo, "rev-parse", "--path-format=absolute",
                                                   "--git-common-dir").stdout.rstrip(b"\n"))).resolve())
        if any(args.out.resolve().is_relative_to(repo) for repo in protected_roots):
            raise ValueError("output directory must be outside the audited repository")
        pins = {key: getattr(args, key) for key in ("base", "upstream", "extra", "integration", "candidate")
                if getattr(args, key) is not None}
        ledger = json.loads(args.deferred_ledger.read_text(encoding="utf-8")) if args.deferred_ledger else None
        report = analyze(args.repo, pins, load_features(args.features), ledger)
        args.out.mkdir(parents=True, exist_ok=False)
        (args.out / "audit.json").write_text(json.dumps(report, indent=2, ensure_ascii=True) + "\n",
                                             encoding="utf-8")
        (args.out / "report.md").write_text(markdown(report, args.max_rows), encoding="utf-8")
    except json.JSONDecodeError:
        parser.exit(2, "Audit failed: malformed JSON input\n")
    except (ValueError, OSError) as error:
        parser.exit(2, f"Audit failed: {error}\n")


if __name__ == "__main__":
    main()

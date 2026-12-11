"""Pin-only, read-only future-upstream planning; no application checkout or assembly."""
import argparse
from collections import Counter
import json
from pathlib import Path
import re
import tempfile
import time

from advisory_v32 import advise
from replay_v3 import SHA, canonical, git, tree
from review_v31 import digest, draft_ledger, review_plan

TAG = re.compile(r"(\d+)\.(\d+)\.(\d+)-beta\.(\d+)\Z")
ORIGIN = "https://github.com/anjvsmara/NuvioMobile.git"
UPSTREAM = "https://github.com/NuvioMedia/NuvioMobile.git"


def validate(config):
    if not isinstance(config, dict) or set(config) != {"base_tag", "upstream_tag", "base", "upstream", "extra"}:
        raise ValueError("exact pin configuration required")
    for key in ("base", "upstream", "extra"):
        if not isinstance(config[key], str) or not SHA.fullmatch(config[key]):
            raise ValueError("full commit SHA required")
    versions = []
    for key in ("base_tag", "upstream_tag"):
        value = config[key]
        match = TAG.fullmatch(value) if isinstance(value, str) else None
        if not match:
            raise ValueError("official beta tag required")
        versions.append(tuple(map(int, match.groups())))
    if versions[1] < versions[0]:
        raise ValueError("upstream older than baseline")
    if versions[1] == versions[0] and (config["base_tag"] != config["upstream_tag"] or config["base"] != config["upstream"]):
        raise ValueError("same version requires same tag and pin")
    return {k: config[k] for k in ("base", "upstream", "extra")}


def verify_refs(repo, config):
    pins = validate(config)
    for role in ("base", "upstream"):
        actual = git(repo, "rev-parse", "--verify", f"refs/tags/extra-plan-{role}^{{commit}}").decode().strip()
        if actual != pins[role]:
            raise ValueError("official tag pin mismatch")
    if git(repo, "rev-parse", "--verify", pins["extra"] + "^{commit}").decode().strip() != pins["extra"]:
        raise ValueError("Extra commit mismatch")
    return pins


def prepare(repo, config):
    pins = validate(config)
    git(repo, "init", "--bare", "--template=")
    for name, url in (("origin", ORIGIN), ("official", UPSTREAM)):
        git(repo, "remote", "add", name, url)
        git(repo, "config", f"remote.{name}.promisor", "true")
        git(repo, "config", f"remote.{name}.partialclonefilter", "blob:none")
    fetch = ("fetch", "--filter=blob:none", "--no-tags", "--no-recurse-submodules")
    git(repo, *fetch, "origin", pins["extra"])
    for role in ("base", "upstream"):
        git(repo, *fetch, "official", f"refs/tags/{config[role + '_tag']}:refs/tags/extra-plan-{role}")
    return verify_refs(repo, config)


def report(repo, config, catalog):
    pins = verify_refs(repo, config)
    prepared = review_plan(repo, pins, catalog)
    rows = prepared["rows"]
    summary = dict(mode="plan-only", pins=pins, base_tag=config["base_tag"], upstream_tag=config["upstream_tag"],
                   plan_sha256=digest(prepared), paths=len(rows), review_required=True,
                   smoke_same_upstream=pins["base"] == pins["upstream"],
                   classifications=dict(Counter(r["classification"] for r in rows)),
                   ownership=dict(Counter("unmapped" if not r["owners"] else "shared" if len(r["owners"]) > 1 else "single-match" for r in rows)),
                   protected_rows=sum(r["protected"] for r in rows),
                   queues=dict(Counter(r["queue"] for r in rows)),
                   rename_hints={k: len(v) for k, v in prepared["rename_hints"].items()})
    return prepared, summary


def advisory_report(repo, prepared, catalog, request=None):
    """Recompute the pinned plan before producing separate, non-authoritative advice."""
    if git(repo, "rev-parse", "--is-bare-repository").strip() != b"true":
        raise ValueError("advisory requires a bare repository")
    pins = prepared["pins"]
    if prepared != review_plan(repo, pins, catalog, prepared["additional"]):
        raise ValueError("advisory plan mismatch")
    trees = {role: tree(repo, pin) for role, pin in pins.items()}
    if request is None:
        # Public CI uses structural evidence only. Private review inputs stay local.
        request = dict(schema=1, plan_sha256=digest(prepared), edges=[],
                       debt=dict(base=pins["base"], extra=pins["extra"], entries=[]))
    return advise(prepared, trees, request)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--config", type=Path, required=True)
    p.add_argument("--catalog", type=Path, required=True)
    p.add_argument("--output", type=Path, required=True)
    args = p.parse_args()
    config, catalog = (json.loads(f.read_text()) for f in (args.config, args.catalog))
    start = time.monotonic()
    with tempfile.TemporaryDirectory(prefix="extra-next-plan-") as tmp:
        repo = Path(tmp)
        prepare(repo, config)
        prepared, summary = report(repo, config, catalog)
        advice = advisory_report(repo, prepared, catalog)
    summary["advisory"] = dict(groups=len(advice["groups"]), edges=len(advice["edges"]),
                               queues=dict(Counter(g["queue"] for g in advice["groups"])),
                               linked_paths=len({e[k] for e in advice["edges"] for k in ("a", "b")}),
                               sha256=digest(advice), approval=advice["approval"])
    summary["elapsed_seconds"] = round(time.monotonic() - start, 3)
    args.output.mkdir(parents=True, exist_ok=False)
    (args.output / "plan.json").write_bytes(canonical(prepared))
    (args.output / "advisory.json").write_bytes(canonical(advice))
    (args.output / "draft-bundle.json").write_bytes(canonical(dict(plan=prepared, ledger=draft_ledger(prepared))))
    (args.output / "summary.json").write_bytes(canonical(summary))
    print(json.dumps(summary, sort_keys=True))


if __name__ == "__main__":
    main()

"""Fetch public GitHub pins for the audit-only workflow."""

import json
import os
from pathlib import Path
import re
import subprocess
import sys

from merge_toolkit import git


ROOT = Path(__file__).resolve().parent
OFFICIAL = "https://github.com/NuvioMedia/NuvioMobile.git"
APPLICATION = "https://github.com/anjvsmara/NuvioMobile.git"
PINS = ("base", "upstream", "extra", "integration", "candidate")


def read_pins(event):
    if event == "push":
        data = json.loads((ROOT / "checkpoint-pins.json").read_text(encoding="utf-8"))
    elif event == "workflow_dispatch":
        data = {key: os.environ.get(key.upper()) for key in (*PINS, "base_tag", "upstream_tag")}
    else:
        raise ValueError("unsupported audit event")
    if not isinstance(data, dict):
        raise ValueError("audit pins must be an object")
    if any(not isinstance(data.get(key), str) or not re.fullmatch(r"[a-f0-9]{40}", data[key]) for key in PINS):
        raise ValueError("use full lowercase GitHub commit IDs for the five pins")
    for key in ("base_tag", "upstream_tag"):
        tag = data.get(key)
        if (not isinstance(tag, str) or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{0,127}", tag)
                or ".." in tag or tag.endswith((".", ".lock"))):
            raise ValueError("provide simple official upstream tag names")
    return data


def run(data, runner_temp):
    repo = runner_temp / "extra-merge-source.git"
    repo.mkdir()
    git(repo, "init", "--bare", "--template=")
    git(repo, "fetch", "--no-tags", "--no-recurse-submodules", OFFICIAL,
        "refs/tags/" + data["base_tag"] + ":refs/tags/toolkit-base",
        "refs/tags/" + data["upstream_tag"] + ":refs/tags/toolkit-upstream")
    for key in ("base", "upstream"):
        peeled = git(repo, "rev-parse", "--verify", "refs/tags/toolkit-" + key + "^{commit}").stdout
        if peeled.decode("ascii").strip() != data[key]:
            raise ValueError(f"official {key} tag does not match the supplied pin")
    git(repo, "fetch", "--no-tags", "--no-recurse-submodules", APPLICATION,
        *(data[key] for key in ("extra", "integration", "candidate")))
    args = [sys.executable, str(ROOT / "merge_toolkit.py"), "--repo", str(repo),
            "--out", str(runner_temp / "extra-merge-report")]
    for key in PINS:
        args.extend(("--" + key, data[key]))
    if os.environ["GITHUB_EVENT_NAME"] == "push":
        ledger = ROOT / "checkpoint-deferred.json"
        if ledger.is_file():
            args.extend(("--deferred-ledger", str(ledger)))
    result = subprocess.run(args, check=False).returncode
    if result == 0:
        provenance = {
            "official_source": OFFICIAL,
            "official_tags": {data[name + "_tag"]: data[name] for name in ("base", "upstream")},
            "application_source": APPLICATION,
            "application_pins": {name: data[name] for name in ("extra", "integration", "candidate")},
        }
        (runner_temp / "extra-merge-report/provenance.json").write_text(
            json.dumps(provenance, indent=2) + "\n", encoding="utf-8")
    return result


if __name__ == "__main__":
    try:
        sys.exit(run(read_pins(os.environ.get("GITHUB_EVENT_NAME")), Path(os.environ["RUNNER_TEMP"])))
    except (ValueError, OSError, KeyError):
        # Inputs and remote diagnostics can contain sensitive strings.
        sys.exit("Audit preflight or fetch failed; check event, pin file, official tags, and public Git access.")

"""Deterministic, synthetic repository for tests and the example report."""

import os
from pathlib import Path
import subprocess


CALENDAR = "composeApp/src/commonMain/kotlin/com/nuvio/app/features/calendar/CalendarRuntimeRepository.kt"
META = "composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/MetaDetailsRepository.kt"
THEME = "composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/ThemeAccent.kt"
LOCK = "gradle/libs.versions.toml"
LEGACY = "docs/legacy.txt"
RENAMED = "docs/reference.txt"
UNKNOWN = "experiments/custom.txt"


def git(repo, *args):
    env = os.environ | {"GIT_AUTHOR_NAME": "Fixture", "GIT_AUTHOR_EMAIL": "fixture@example.invalid",
                        "GIT_COMMITTER_NAME": "Fixture", "GIT_COMMITTER_EMAIL": "fixture@example.invalid",
                        "GIT_AUTHOR_DATE": "2025-01-01T00:00:00Z", "GIT_COMMITTER_DATE": "2025-01-01T00:00:00Z",
                        "GIT_CONFIG_NOSYSTEM": "1", "GIT_CONFIG_GLOBAL": os.devnull}
    return subprocess.run(["git", "-C", str(repo), *args], check=True, env=env,
                          capture_output=True).stdout.decode().strip()


def write(repo, path, value):
    target = repo / path
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(value, encoding="utf-8")


def commit(repo, title):
    git(repo, "add", "--all")
    git(repo, "commit", "-qm", title)
    return git(repo, "rev-parse", "HEAD")


def build(repo, conflict=True):
    repo.mkdir()
    git(repo, "init", "-q", "-b", "fixture", "--template=")
    write(repo, CALENDAR, "state = original\n")
    write(repo, META, "guard = original\n")
    write(repo, THEME, "accent = original\n")
    write(repo, LOCK, '[versions]\nexample = "1"\n')
    write(repo, LEGACY, "stable documentation\n" * 20)
    write(repo, "docs/obsolete.txt", "obsolete\n")
    base = commit(repo, "base")
    write(repo, CALENDAR, "state = upstream\n")
    write(repo, THEME, "accent = shared\n")
    write(repo, LOCK, '[versions]\nexample = "2"\n')
    (repo / LEGACY).rename(repo / RENAMED)
    (repo / "docs/obsolete.txt").unlink()
    upstream = commit(repo, "upstream")
    git(repo, "switch", "--detach", base)
    if conflict:
        write(repo, CALENDAR, "state = extra\n")
    write(repo, META, "guard = scoped\n")
    write(repo, THEME, "accent = shared\n")
    write(repo, UNKNOWN, "synthetic Extra-only file\n")
    write(repo, LEGACY, "stable documentation\n" * 20 + "extra note\n")
    extra = commit(repo, "extra")
    return {"base": base, "upstream": upstream, "extra": extra}

import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

from fixture import build, commit, git, write, CALENDAR, LOCK, META, THEME, UNKNOWN

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from merge_toolkit import analyze, load_features, markdown, matches
import workflow_audit


class CandidateAuditTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.repo = self.root / "source"
        self.features = load_features(ROOT / "features.json")

    def gate_fixture(self):
        self.repo.mkdir()
        git(self.repo, "init", "-q", "-b", "fixture", "--template=")
        path = "+odd:folder/a\nb.txt"
        write(self.repo, path, "fixture-redaction-marker \n")
        base = commit(self.repo, "old upstream")
        write(self.repo, "upstream-change", "change\n")
        upstream = commit(self.repo, "new upstream")
        git(self.repo, "switch", "--detach", base)
        write(self.repo, "extra-change", "change\n")
        extra = commit(self.repo, "pre-merge extra")
        write(self.repo, path, "fixture-redaction-marker\n")
        integration = commit(self.repo, "integration removes old whitespace")
        write(self.repo, path, "fixture-redaction-marker \n")
        candidate = commit(self.repo, "candidate reintroduces old whitespace")
        pins = dict(base=base, upstream=upstream, extra=extra, integration=integration, candidate=candidate)
        return pins, path

    def test_candidate_gate_catches_problem_all_base_checks_miss(self):
        pins, path = self.gate_fixture()
        report = analyze(self.repo, pins, self.features)
        self.assertEqual(report["diff_check"], {
            "upstream": "pass", "extra": "pass", "simulation": "pass", "integration_to_candidate": "fail"})
        self.assertEqual(report["execution_status"], "completed")
        self.assertEqual(report["candidate_diff_gate"], "fail")
        detail = report["diff_check_details"]["integration_to_candidate"]
        self.assertEqual((detail["from"], detail["to"], detail["exit_code"]),
                         (pins["integration"], pins["candidate"], 2))
        self.assertEqual(detail["diagnostics"], [
            {"path": path, "line": 1, "category": "trailing-whitespace", "exit_code": 2}])
        self.assertIn("gate diff integration → candidate fail", markdown(report, 16))
        self.assertNotIn("fixture-redaction-marker", json.dumps(report) + markdown(report, 16))

    def test_cli_exit_zero_means_completed_even_when_candidate_gate_fails(self):
        pins, _ = self.gate_fixture()
        out = self.root / "out"
        args = [sys.executable, str(ROOT / "merge_toolkit.py"), "--repo", str(self.repo), "--out", str(out)]
        for key, value in pins.items():
            args.extend(("--" + key, value))
        proc = subprocess.run(args, capture_output=True, check=False)
        self.assertEqual(proc.returncode, 0)
        self.assertEqual(json.loads((out / "audit.json").read_text())["candidate_diff_gate"], "fail")

    def test_requires_pair_and_integration_ancestry(self):
        pins, _ = self.gate_fixture()
        incomplete = {key: value for key, value in pins.items() if key != "integration"}
        with self.assertRaisesRegex(ValueError, "supplied together"):
            analyze(self.repo, incomplete, self.features)
        with self.assertRaisesRegex(ValueError, "integration pin must be an ancestor"):
            analyze(self.repo, pins | {"candidate": pins["upstream"]}, self.features)

    def test_diff_categories_conflict_marker_indent_and_eof(self):
        pins, _ = self.gate_fixture()
        git(self.repo, "switch", "--detach", pins["integration"])
        write(self.repo, "+a.txt", "ok\n\n")
        write(self.repo, "+b.txt", " \tfixture-redaction-marker \n<<<<<<< HEAD\n")
        pins["candidate"] = commit(self.repo, "diagnostic varieties")
        report = analyze(self.repo, pins, self.features)
        rows = report["diff_check_details"]["integration_to_candidate"]["diagnostics"]
        self.assertEqual({(row["path"], row["line"], row["category"]) for row in rows}, {
            ("+a.txt", 2, "blank-line-at-eof"), ("+b.txt", 1, "space-before-tab"),
            ("+b.txt", 1, "trailing-whitespace"), ("+b.txt", 2, "conflict-marker"),
        })
        self.assertNotIn("fixture-redaction-marker", json.dumps(report))

    def test_dispositions_separate_upstream_adoption_from_extra_and_keep_ledger(self):
        pins = build(self.repo, conflict=False)
        pins["integration"] = pins["extra"]
        write(self.repo, CALENDAR, "state = upstream\n")
        write(self.repo, LOCK, '[versions]\nexample = "3"\n')
        pins["candidate"] = commit(self.repo, "selective candidate")
        record = {"reason": "compatibility-hold", "approval_ref": "OWNER-1", "test_ref": "FIXTURE-2"}
        ledger = {"schema_version": 1, "pins": {k: pins[k] for k in ("base", "upstream", "integration")},
                  "entries": [{"path": path, **record} for path in ("docs/obsolete.txt", CALENDAR)]}
        result = analyze(self.repo, pins, self.features, ledger)
        self.assertEqual(result["candidate_diff_gate"], "pass")
        result = result["candidate_disposition_manifest"]
        rows = {row["path"]: row for row in result["rows"]}
        self.assertEqual(rows[CALENDAR]["disposition"], "exact")
        self.assertEqual(rows[CALENDAR]["ledger_status"], "needs-review")
        self.assertEqual(result["ledger_review_needed"], 1)
        self.assertEqual(rows[THEME]["disposition"], "exact")
        self.assertEqual(rows[LOCK]["disposition"], "adapted")
        self.assertEqual(rows["docs/obsolete.txt"]["disposition"], "deferred")
        self.assertEqual(rows["docs/obsolete.txt"]["deferred_record"], record)
        self.assertEqual(rows[META]["disposition"], "retained")
        self.assertEqual(rows[META]["origin"], "outside-upstream-delta")
        self.assertEqual(rows[UNKNOWN]["review_status"], "unreviewed")
        self.assertEqual(rows[UNKNOWN]["feature_ids"], [])
        with self.assertRaisesRegex(ValueError, "match base"):
            analyze(self.repo, pins, self.features, ledger | {"pins": {}})

    def test_protected_mapping_for_real_nuvio_paths(self):
        root = "composeApp/src/commonMain/kotlin/com/nuvio/app/"
        expected = {
            root + "MainAppContent.kt": ("auth-and-profiles", "bookmark-and-library"),
            root + "core/auth/AuthRepository.kt": ("auth-and-profiles",),
            root + "features/tracking/TrackingSources.kt": ("simkl-and-tracking", "continue-watching"),
            root + "features/library/LibraryRepository.kt": ("bookmark-and-library",),
            root + "features/library/LibraryMembershipLookup.kt": ("bookmark-and-library", "simkl-and-tracking"),
            root + "features/anilist/AniListLibraryMembershipLookup.kt": ("anilist", "bookmark-and-library"),
            root + "features/simkl/SimklLibraryMembershipLookup.kt": ("simkl-and-tracking", "bookmark-and-library"),
            root + "features/calendar/CalendarRuntimeRepository.kt": ("calendar",),
            root + "features/player/PlayerScreenRuntimeSourceActions.kt": ("player-ui",),
            root + "features/usenet/BuiltInUsenetService.kt": ("usenet",),
            root + "features/downloads/DownloadsRepository.kt": ("downloads",),
            root + "core/ui/PosterActionSheet.kt": ("bookmark-and-library", "poster-and-episodes", "theme-presentation"),
            root + "core/ui/AppTheme.kt": ("theme-presentation",),
            root + "core/ui/Gradients.kt": ("theme-presentation",),
            root + "features/settings/CustomThemeEditor.kt": ("theme-presentation",),
            root + "features/watched/WatchedBadgeBulkResolver.kt": ("bookmark-and-library", "theme-presentation"),
            "composeApp/build.gradle.kts": ("build-and-dependencies", "distribution"),
            "store-beta.json": ("distribution",),
        }
        features = {f["id"]: f for f in self.features}
        for path, owners in expected.items():
            with self.subTest(path=path):
                for owner in owners:
                    f = features[owner]
                    self.assertTrue(matches(path, f["paths"]) or matches(path, f["hooks"]))
                    if owner != "theme-presentation":
                        self.assertTrue(f["protected"])

    def test_workflow_fetch_verifies_annotated_official_tag_and_exact_diff(self):
        pins, _ = self.gate_fixture()
        git(self.repo, "tag", "-am", "old", "old-tag", pins["base"])
        git(self.repo, "tag", "new-tag", pins["upstream"])
        data = pins | {"base_tag": "old-tag", "upstream_tag": "new-tag"}
        runner = self.root / "runner"
        runner.mkdir()
        with patch.object(workflow_audit, "OFFICIAL", self.repo.as_uri()), \
                patch.object(workflow_audit, "APPLICATION", self.repo.as_uri()), \
                patch.dict(os.environ, {"GITHUB_EVENT_NAME": "workflow_dispatch"}):
            self.assertEqual(workflow_audit.run(data, runner), 0)
            report = json.loads((runner / "extra-merge-report/audit.json").read_text())
            self.assertEqual(report["candidate_diff_gate"], "fail")
            mismatch = self.root / "mismatch"
            mismatch.mkdir()
            with self.assertRaisesRegex(ValueError, "official upstream tag does not match"):
                workflow_audit.run(data | {"upstream": pins["extra"]}, mismatch)
            self.assertFalse((mismatch / "extra-merge-report").exists())

    def test_checkpoint_reads_trusted_config_and_rejects_injected_tag(self):
        pins, _ = self.gate_fixture()
        pin_file = self.root / "checkpoint-pins.json"
        valid = pins | {"base_tag": "1.1.0-beta.6", "upstream_tag": "1.1.0-beta.7"}
        pin_file.write_text(json.dumps(valid))
        with patch.object(workflow_audit, "ROOT", self.root):
            self.assertEqual(workflow_audit.read_pins("push"), valid)
            pin_file.write_text(json.dumps(valid | {"upstream_tag": "../../evil"}))
            with self.assertRaisesRegex(ValueError, "official upstream tag"):
                workflow_audit.read_pins("push")


if __name__ == "__main__":
    unittest.main()

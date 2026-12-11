import copy
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from fixture import build, commit, git, write, CALENDAR, LEGACY, LOCK, META, RENAMED, THEME, UNKNOWN

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from merge_toolkit import FULL_GATES, analyze, load_features, markdown


class ToolkitTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.repo = self.root / "source"
        self.pins = build(self.repo)
        self.features = load_features(ROOT / "features.json")

    def audit(self, pins=None):
        return analyze(self.repo, pins or self.pins, self.features)

    def row(self, report, name, side):
        return next(row for row in report["changes"]
                    if (name in (row["old_path"], row["new_path"]) and row["side"] == side))

    def test_reports_conflict_and_clean_overlap_separately(self):
        report = self.audit()
        self.assertEqual(report["merge_simulation"], {"status": "conflicts", "paths": [CALENDAR]})
        row = self.row(report, THEME, "extra")
        self.assertEqual(row["review_route"], "check-upstream-equivalence")
        self.assertTrue(row["overlaps"][0]["identical_result"])
        self.assertNotIn("textual-conflict", row["flags"])

    def test_clean_simulation_still_requires_review_and_gates(self):
        repo = self.root / "clean"
        report = analyze(repo, build(repo, conflict=False), self.features)
        self.assertEqual(report["merge_simulation"]["status"], "textually-clean")
        self.assertEqual(report["diff_check"]["simulation"], "pass")
        self.assertEqual(report["verification"]["required_gates"], list(FULL_GATES))
        self.assertEqual(report["verification"]["test_status"], "not-run")

    def test_detects_rename_modify_delete_dependency_and_unknown(self):
        report = self.audit()
        row = self.row(report, RENAMED, "upstream")
        self.assertEqual((row["status"], row["old_path"], row["new_path"]), ("R100", LEGACY, RENAMED))
        self.assertIn("rename", row["flags"])
        self.assertFalse(row["overlaps"][0]["identical_result"])
        deleted = self.row(report, "docs/obsolete.txt", "upstream")
        self.assertIsNone(deleted["new_path"])
        self.assertIn("deletion", deleted["flags"])
        self.assertIn("dependency", self.row(report, LOCK, "upstream")["flags"])
        self.assertIn("unmapped-extra", self.row(report, UNKNOWN, "extra")["flags"])

    def test_records_multi_owner_hooks_exact_blobs_and_dependency_checks(self):
        report = self.audit()
        meta = self.row(report, META, "extra")
        self.assertEqual(meta["matches"]["calendar"]["integration_points"], [META])
        self.assertEqual(meta["matches"]["diagnostics"]["integration_points"], [META])
        self.assertEqual(meta["new_oid"], git(self.repo, "rev-parse", self.pins["extra"] + ":" + META))
        group = report["feature_patch_manifest"]["calendar"]
        self.assertEqual(group["pins"], self.pins)
        self.assertIn(meta, [report["changes"][i] for i in group["changes"]["extra"]])
        self.assertIn("player-ui", report["verification"]["affected_features"])
        checks = report["verification"]["targeted_checks"]
        self.assertEqual(len(checks), len(set(checks)))

    def test_modify_delete_conflict(self):
        git(self.repo, "switch", "--detach", self.pins["base"])
        (self.repo / CALENDAR).unlink()
        self.pins["upstream"] = commit(self.repo, "delete Calendar file")
        report = self.audit()
        self.assertEqual(report["merge_simulation"]["paths"], [CALENDAR])
        self.assertEqual(report["diff_check"]["simulation"], "not-applicable")
        self.assertIn("deletion", self.row(report, CALENDAR, "upstream")["flags"])
        self.assertIn("textual-conflict", self.row(report, CALENDAR, "extra")["flags"])

    def test_rename_rename_conflict(self):
        git(self.repo, "switch", "--detach", self.pins["extra"])
        extra_name = "docs/extra-reference.txt"
        (self.repo / LEGACY).rename(self.repo / extra_name)
        self.pins["extra"] = commit(self.repo, "rename differently in Extra")
        report = self.audit()
        self.assertEqual(set(report["merge_simulation"]["paths"]), {CALENDAR, LEGACY, RENAMED, extra_name})
        self.assertIn("rename", self.row(report, extra_name, "extra")["flags"])

    def test_empty_audit_keeps_required_gates(self):
        base = self.pins["base"]
        report = self.audit({"base": base, "upstream": base, "extra": base})
        self.assertEqual(report["changes"], [])
        self.assertEqual(report["verification"]["early_full_android_reasons"], [])
        self.assertEqual(report["verification"]["required_gates"], list(FULL_GATES))

    def test_reports_gitlink_without_submodule_checkout(self):
        git(self.repo, "update-index", "--add", "--cacheinfo", "160000", self.pins["base"], "modules/demo")
        git(self.repo, "commit", "-qm", "gitlink")
        self.pins["extra"] = git(self.repo, "rev-parse", "HEAD")
        row = self.row(self.audit(), "modules/demo", "extra")
        self.assertIn("gitlink", row["flags"])
        self.assertIn("dependency", row["flags"])

    def test_check_reports_failure_without_exposing_contents(self):
        write(self.repo, UNKNOWN, "fixture-sensitive-marker   \n")
        self.pins["extra"] = commit(self.repo, "trailing whitespace")
        report = self.audit()
        self.assertEqual(report["diff_check"]["extra"], "fail")
        self.assertIn("diff-check-failed", report["verification"]["early_full_android_reasons"])
        self.assertNotIn("fixture-sensitive-marker", json.dumps(report))

    def test_filename_nul_parsing_and_report_escaping(self):
        path = "unsafe/line\nname\t<script>.txt"
        write(self.repo, path, "fixture\n")
        self.pins["extra"] = commit(self.repo, "unusual paths")
        report = self.audit()
        self.assertEqual(self.row(report, path, "extra")["new_path"], path)
        result = markdown(report, 40)
        self.assertIn(r"line\nname\t&lt;script&gt;.txt", result)
        self.assertNotIn("<script>", result)

    def test_no_writes_to_refs_index_worktree_or_object_store(self):
        write(self.repo, UNKNOWN, "local change\n")
        write(self.repo, "untracked.txt", "untouched\n")
        objects = self.repo / ".git" / "objects"
        files = sorted(str(p.relative_to(objects)) for p in objects.rglob("*"))
        index = (self.repo / ".git/index").read_bytes()
        refs = git(self.repo, "show-ref", "--head")
        status = git(self.repo, "status", "--porcelain")
        self.audit()
        self.assertEqual(files, sorted(str(p.relative_to(objects)) for p in objects.rglob("*")))
        self.assertEqual(index, (self.repo / ".git/index").read_bytes())
        self.assertEqual(refs, git(self.repo, "show-ref", "--head"))
        self.assertEqual(status, git(self.repo, "status", "--porcelain"))
        self.assertEqual((self.repo / UNKNOWN).read_text(), "local change\n")

    def test_source_merge_driver_is_never_executed(self):
        attrs = f"{CALENDAR} merge=fixture-driver\n"
        for name in ("upstream", "extra"):
            git(self.repo, "switch", "--detach", self.pins[name])
            write(self.repo, ".gitattributes", attrs)
            self.pins[name] = commit(self.repo, "fixture merge driver")
        sentinel = self.root / "executed"
        git(self.repo, "config", "merge.fixture-driver.driver", f"touch '{sentinel}'")
        report = self.audit()
        self.assertFalse(sentinel.exists())
        self.assertEqual(report["merge_simulation"]["paths"], [CALENDAR])
        self.assertIn("merge-policy", self.row(report, ".gitattributes", "extra")["flags"])

    def test_rejects_pin_that_is_not_actual_common_base(self):
        with self.assertRaisesRegex(ValueError, "unique actual common merge base"):
            self.audit(self.pins | {"base": self.pins["extra"]})

    def test_rejects_ref_or_option_as_pin(self):
        with self.assertRaisesRegex(ValueError, "full lowercase commit IDs"):
            self.audit(self.pins | {"extra": "--help"})

    def test_rejects_shallow_repository(self):
        clone = self.root / "shallow"
        git(self.root, "clone", "--depth=1", self.repo.as_uri(), str(clone))
        with self.assertRaisesRegex(ValueError, "shallow"):
            analyze(clone, self.pins, self.features)

    def test_rejects_external_feature_dependency(self):
        features = copy.deepcopy(self.features)
        features[0]["depends_on"] = ["unregistered"]
        catalog = self.root / "invalid.json"
        catalog.write_text(json.dumps({"schema_version": 1, "features": features}))
        with self.assertRaisesRegex(ValueError, "depends_on"):
            load_features(catalog)

    def test_path_budget_omits_details_not_gates(self):
        report = markdown(self.audit(), 0)
        self.assertNotIn(CALENDAR, report)
        self.assertIn("baris prioritas tambahan", report)
        self.assertIn("Full Android host tests", report)

    def test_cli_uses_bare_source_and_writes_new_output_directory(self):
        bare = self.root / "bare.git"
        git(self.root, "clone", "--bare", str(self.repo), str(bare))
        # A bare clone only references branch tops; fetch detached fixture commit explicitly.
        git(bare, "fetch", "--no-tags", str(self.repo), self.pins["extra"])
        args = [sys.executable, str(ROOT / "merge_toolkit.py"), "--repo", str(bare)]
        for name, pin in self.pins.items():
            args += ["--" + name, pin]
        output = self.root / "reports"
        subprocess.run(args + ["--out", str(output)], check=True)
        self.assertEqual(json.loads((output / "audit.json").read_text())["pins"], self.pins)
        self.assertTrue((output / "report.md").is_file())
        internal = subprocess.run(args + ["--out", str(bare / "reports")], capture_output=True)
        self.assertEqual(internal.returncode, 2)
        self.assertFalse((bare / "reports").exists())


if __name__ == "__main__":
    unittest.main()

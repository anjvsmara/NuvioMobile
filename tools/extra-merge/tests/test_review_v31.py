import copy
import unittest
import test_replay_v3 as fixtures
from replay_v3 import git, tree
from review_v31 import assemble, digest, draft_ledger, historical_ledger, rename_hints, review_plan


class ReviewTest(unittest.TestCase):
    def setUp(self):
        self.f = fixtures.ReplayTest()
        self.f.setUp()
        self.addCleanup(self.f.doCleanups)
        self.repo = self.f.bare
        self.catalog = self.f.catalog
        self.pins = {k: v for k, v in self.f.pins.items() if k != "target"}
        self.plan = review_plan(self.repo, self.pins, self.catalog)
        self.ledger = draft_ledger(self.plan)
        for d in self.ledger["decisions"]:
            d["choice"] = "extra" if d["path"] == "shared" else "upstream"
            d["result"] = next(r for r in self.plan["rows"] if r["path"] == d["path"])["objects"][d["choice"]]
            d["reason"] = "fixture reviewed"

    def run_ledger(self, ledger=None, plan=None, admitted=None):
        ledger = self.ledger if ledger is None else ledger
        plan = self.plan if plan is None else plan
        return assemble(self.repo, plan, ledger, self.catalog, admitted if admitted is not None else digest(ledger))

    def test_historical_exact_tree(self):
        plan, ledger = historical_ledger(self.repo, self.pins, self.catalog, self.f.target)
        self.assertNotIn("target", plan["pins"])
        result = self.run_ledger(ledger, plan)
        self.assertEqual(result["tree"], self.f.git("rev-parse", self.f.target + "^{tree}"))

    def test_unknown_target_reviewed_choice(self):
        result = self.run_ledger()
        entries = git(self.repo, "ls-tree", "-rz", result["tree"])
        self.assertIn(tree(self.repo, self.pins["extra"])["shared"][1].encode(), entries)
        self.assertIn(tree(self.repo, self.pins["upstream"])["new"][1].encode(), entries)
        self.assertNotEqual(result["tree"], self.f.git("rev-parse", self.f.target + "^{tree}"))

    def test_draft_and_incomplete_refused(self):
        with self.assertRaises(ValueError):
            self.run_ledger(draft_ledger(self.plan))
        bad = copy.deepcopy(self.ledger)
        bad["decisions"].pop()
        with self.assertRaises(ValueError):
            self.run_ledger(bad)

    def test_digest_and_plan_tamper_refused(self):
        with self.assertRaises(ValueError):
            self.run_ledger(admitted="0" * 64)
        bad = copy.deepcopy(self.plan)
        bad["rows"][0]["protected"] = False if bad["rows"][0]["protected"] else True
        with self.assertRaises(ValueError):
            self.run_ledger(plan=bad)

    def test_side_mismatch_and_duplicate_refused(self):
        bad = copy.deepcopy(self.ledger)
        bad["decisions"][0]["result"] = None
        with self.assertRaises(ValueError):
            self.run_ledger(bad)
        bad = copy.deepcopy(self.ledger)
        bad["decisions"].append(bad["decisions"][0])
        with self.assertRaises(ValueError):
            self.run_ledger(bad)

    def test_manual_blob_and_additional_path(self):
        plan = review_plan(self.repo, self.pins, self.catalog, ["explicit/new"])
        ledger = copy.deepcopy(self.ledger)
        ledger["plan_sha256"] = digest(plan)
        blob = git(self.repo, "hash-object", "-w", "--stdin", data=b"manual resolution\n").decode().strip()
        ledger["decisions"].append(dict(path="explicit/new", choice="resolved", result=["100644", blob], reason="fixture new file"))
        self.assertEqual(self.run_ledger(ledger, plan)["changed"], 2)
        ledger["decisions"][-1]["result"][1] = self.f.target
        with self.assertRaises(ValueError):
            self.run_ledger(ledger, plan)

    def test_directory_collision_refused(self):
        plan = review_plan(self.repo, self.pins, self.catalog, ["shared/child"])
        ledger = copy.deepcopy(self.ledger)
        ledger["plan_sha256"] = digest(plan)
        ledger["decisions"].append(dict(path="shared/child", choice="resolved", result=tree(self.repo, self.pins["extra"])["shared"], reason="fixture collision"))
        with self.assertRaises(ValueError):
            self.run_ledger(ledger, plan)

    def test_rename_hints_unique_only(self):
        a, b = ["100644", "a"*40], ["100644", "b"*40]
        self.assertEqual(rename_hints({"old": a, "x": b, "y": b}, {"new": a, "z": b}), [{"old": "old", "new": "new"}])

    def test_additional_path_escape_and_duplicate_refused(self):
        for paths in (["../escape"], [".git/config"], ["shared"], ["x", "x"]):
            with self.assertRaises(ValueError):
                review_plan(self.repo, self.pins, self.catalog, paths)

    def test_diff_check_blocks_manual_whitespace(self):
        bad = copy.deepcopy(self.ledger)
        row = next(d for d in bad["decisions"] if d["path"] == "shared")
        blob = git(self.repo, "hash-object", "-w", "--stdin", data=b"bad \n").decode().strip()
        row.update(choice="resolved", result=["100644", blob])
        with self.assertRaises(ValueError):
            self.run_ledger(bad)


if __name__ == "__main__":
    unittest.main()

import copy
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from replay_v3 import canonical, feature_order, plan, replay_known, version_check


class ReplayTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.repo = Path(self.tmp.name) / "work"
        self.repo.mkdir()
        self.git("init", "-q")
        self.git("config", "user.email", "fixture@example.invalid")
        self.git("config", "user.name", "Fixture")
        self.write("shared", "old\n")
        self.write("removed", "old\n")
        self.write("swap", "old\n")
        self.write("script", "echo test\n")
        self.base = self.commit("base")
        self.git("checkout", "-qb", "upstream")
        self.write("shared", "upstream\n")
        self.write("new", "new\n")
        self.upstream = self.commit("upstream")
        self.git("checkout", "-qb", "extra", self.base)
        self.write("shared", "extra\n")
        self.extra = self.commit("extra")
        self.git("merge", "--no-commit", "-s", "ours", self.upstream)
        (self.repo / "removed").unlink()
        (self.repo / "swap").unlink()
        self.write("swap/child", "nested\n")
        self.write("new", "new\n")
        os.chmod(self.repo / "script", 0o755)
        (self.repo / "link").symlink_to("script")
        self.target = self.commit("target")
        self.bare = Path(self.tmp.name) / "bare"
        self.git("clone", "--bare", "-q", str(self.repo), str(self.bare))
        self.pins = dict(base=self.base, upstream=self.upstream, extra=self.extra, target=self.target)
        self.catalog = {"features": [dict(id="pure", protected=False, paths=["script", "swap/*"], hooks=[], depends_on=[]),
                                     dict(id="shared", protected=True, paths=["shared"], hooks=["script"], depends_on=["pure"])]}

    def git(self, *args):
        return subprocess.check_output(["git", "-C", str(self.repo), *args], stderr=subprocess.DEVNULL).decode().strip()

    def write(self, path, content):
        file = self.repo / path
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(content)

    def commit(self, message):
        self.git("add", "-A")
        self.git("commit", "-qm", message)
        return self.git("rev-parse", "HEAD")

    def test_exact_replay_and_mode_delete_symlink_transition(self):
        manifest = plan(self.bare, self.pins, self.catalog)
        result = replay_known(self.bare, manifest, self.catalog)
        self.assertTrue(result["exact_tree"])
        self.assertEqual(result["tree"], self.git("rev-parse", self.target + "^{tree}"))
        self.assertEqual(result["deletions"], 2)
        self.assertEqual(result["additions"], 2)
        self.assertEqual(self.git("status", "--porcelain"), "")
        self.assertEqual(canonical(manifest), canonical(plan(self.bare, self.pins, self.catalog)))

    def test_tampering_refused(self):
        manifest = plan(self.bare, self.pins, self.catalog)
        bad = copy.deepcopy(manifest)
        bad["rows"].pop()
        with self.assertRaises(ValueError):
            replay_known(self.bare, bad, self.catalog)

    def test_planning_requires_review(self):
        pins = {k: v for k, v in self.pins.items() if k != "target"}
        manifest = plan(self.bare, pins, self.catalog)
        self.assertEqual(manifest["mode"], "planning-only")
        self.assertTrue(all(r["review"] == "required" for r in manifest["rows"]))
        self.assertIn("overlap", [r["classification"] for r in manifest["rows"]])
        with self.assertRaises(ValueError):
            replay_known(self.bare, manifest, self.catalog)

    def test_invalid_pin_and_wrong_ancestry(self):
        for pins in [dict(self.pins, base="HEAD"), dict(self.pins, base=self.target)]:
            with self.assertRaises(ValueError):
                plan(self.bare, pins, self.catalog)

    def test_dependency_cycle(self):
        bad = copy.deepcopy(self.catalog)
        bad["features"][0]["depends_on"] = ["shared"]
        with self.assertRaises(ValueError):
            feature_order(bad)

    def test_nonbare_replay_refused(self):
        with self.assertRaises(ValueError):
            replay_known(self.repo, plan(self.repo, self.pins, self.catalog), self.catalog)

    def test_version_preflight_accepts_match_and_rejects_stale_label(self):
        root = "composeApp/src/"
        self.write(root + "commonMain/kotlin/com/nuvio/app/features/settings/AboutSettingsPage.kt", 'text = "Nuvio Extra 1.4"\n')
        test = root + "androidHostTest/kotlin/com/nuvio/app/core/ui/SelectivePolishTest.kt"
        assertion = 'onNodeWithText("Nuvio Extra 1.4").assertIsDisplayed()\nonNodeWithText("Upstream", substring = true).assertDoesNotExist()\n'
        self.write(test, assertion)
        self.write(".github/workflows/extra26-signed-candidate.yml", ('-Pnuvio.app.versionName=1.1.0-beta.7 -Pnuvio.extra.versionCode=100054\n' * 2) + "group: extra-26-signed-candidate\nextra-100040 extra-100054 versionCode='100054' versionName='1.1.0-beta.7' --draft --title\n")
        expected = dict(label="Nuvio Extra 1.4", version_name="1.1.0-beta.7", version_code=100054)
        good = self.commit("version matched")
        self.assertEqual(version_check(self.repo, good, expected), "pass")
        self.write(test, assertion.replace("1.4", "1.3"))
        bad = self.commit("stale label")
        with self.assertRaises(ValueError):
            version_check(self.repo, bad, expected)

    def test_missing_version_files_refused(self):
        with self.assertRaises(ValueError):
            version_check(self.bare, self.target, dict(label="Nuvio Extra 1.4", version_name="1.1.0-beta.7", version_code=100054))


if __name__ == "__main__":
    unittest.main()

import unittest
import test_replay_v3 as fixtures
from replay_v3 import git
from next_plan import advisory_report, report, validate, verify_refs
from review_v31 import digest


class NextPlanTest(unittest.TestCase):
    def setUp(self):
        self.f = fixtures.ReplayTest()
        self.f.setUp()
        self.addCleanup(self.f.doCleanups)
        self.repo = self.f.bare
        self.config = dict(base_tag="1.1.0-beta.7", upstream_tag="1.1.0-beta.8",
                           base=self.f.base, upstream=self.f.upstream, extra=self.f.extra)
        git(self.repo, "update-ref", "refs/tags/extra-plan-base", self.f.base)
        git(self.repo, "update-ref", "refs/tags/extra-plan-upstream", self.f.upstream)

    def test_verified_future_plan(self):
        prepared, summary = report(self.repo, self.config, self.f.catalog)
        self.assertEqual(summary["classifications"], {"upstream-only": 1, "overlap": 1})
        self.assertTrue(summary["review_required"])
        self.assertNotIn("target", prepared["pins"])
        self.assertFalse(summary["smoke_same_upstream"])

    def test_advisory_keeps_plan_and_review_gate(self):
        prepared, summary = report(self.repo, self.config, self.f.catalog)
        advice = advisory_report(self.repo, prepared, self.f.catalog)
        self.assertEqual(advice["plan_sha256"], summary["plan_sha256"])
        self.assertEqual(digest(prepared), summary["plan_sha256"])
        self.assertEqual(advice["admitted_count"], len(prepared["rows"]))
        self.assertEqual(advice["approval"], "not-implied")
        self.assertEqual(advice, advisory_report(self.repo, prepared, self.f.catalog))
        self.assertEqual(sorted(p for g in advice["groups"] for p in g["paths"]),
                         sorted(r["path"] for r in prepared["rows"]))

    def test_advisory_rejects_tampered_plan(self):
        prepared, _ = report(self.repo, self.config, self.f.catalog)
        prepared["rows"][0]["protected"] = not prepared["rows"][0]["protected"]
        with self.assertRaises(ValueError):
            advisory_report(self.repo, prepared, self.f.catalog)

    def test_reject_stale_or_malformed_config(self):
        for bad in (dict(self.config, upstream_tag="1.1.0-beta.6"),
                    dict(self.config, upstream="HEAD"), dict(self.config, extra="--help"),
                    dict(self.config, upstream_tag="refs/heads/main"), dict(self.config, target=self.f.target),
                    dict(self.config, upstream_tag=self.config["base_tag"])):
            with self.assertRaises(ValueError):
                validate(bad)

    def test_verified_ref_mismatch_refused(self):
        with self.assertRaises(ValueError):
            verify_refs(self.repo, dict(self.config, upstream=self.f.target))

    def test_same_tag_smoke(self):
        git(self.repo, "update-ref", "refs/tags/extra-plan-upstream", self.f.base)
        config = dict(self.config, upstream_tag=self.config["base_tag"], upstream=self.f.base)
        _, summary = report(self.repo, config, self.f.catalog)
        self.assertTrue(summary["smoke_same_upstream"])
        self.assertEqual(summary["classifications"], {"extra-only": 1})


if __name__ == "__main__":
    unittest.main()

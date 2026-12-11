import copy
import pathlib
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
from advisory_v32 import advise, digest, format_hint


def obj(n):
    return ["100644", f"{n:040x}"]


def fixture():
    trees = {"base": {"debt.kt": obj(1), "peer.kt": obj(2), "hook.kt": obj(3),
                      "android/Foo.kt": obj(4), "old/Move.kt": obj(5), "omit.kt": obj(6)},
             "upstream": {"debt.kt": obj(1), "peer.kt": obj(7), "hook.kt": obj(3),
                          "common/Foo.kt": obj(8), "new/Move.kt": obj(5), "omit.kt": obj(6)},
             "extra": {"debt.kt": obj(9), "peer.kt": obj(2), "hook.kt": obj(3),
                       "android/Foo.kt": obj(4), "old/Move.kt": obj(5), "keep.kt": obj(10)}}
    paths = set().union(*(set(t) for t in trees.values()))
    rows = []
    for p in sorted(paths):
        objects = {k:t.get(p) for k,t in trees.items()}
        if len({tuple(o) if o else None for o in objects.values()})>1:
            rows.append(dict(path=p, objects=objects, protected=p=="debt.kt", review="required"))
    plan = dict(pins={k:f"{i:040x}" for i,k in enumerate(trees,1)}, rows=rows, additional=[], approval="required")
    debt = dict(base=plan["pins"]["base"], extra=plan["pins"]["extra"], entries=[
        dict(path=p, base_object=trees["base"].get(p), extra_object=trees["extra"].get(p), kind=k)
        for p,k in [("debt.kt","retained-difference"),("omit.kt","omitted-addition"),("keep.kt","retained-deletion")]])
    req = dict(schema=1, plan_sha256=digest(plan), debt=debt, edges=[
        dict(a="debt.kt",b="hook.kt",kind="shared-hook"),dict(a="hook.kt",b="peer.kt",kind="producer-consumer"),
        dict(a="android/Foo.kt",b="missing.kt",kind="source-set-pair")])
    return plan, trees, req


class AdvisoryTest(unittest.TestCase):
    def setUp(self):
        self.p,self.t,self.r=fixture()

    def run_advice(self):
        return advise(self.p,self.t,self.r)

    def group(self,path):
        return next(g for g in self.run_advice()["groups"] if path in g["paths"])

    def test_linked_debt_through_unchanged_hook(self):
        g=self.group("debt.kt")
        self.assertEqual(g["context"],["hook.kt"])
        self.assertEqual(g["upstream_changes"],["peer.kt"])
        self.assertTrue(g["debt"][0]["linked_upstream_change"])
        self.assertFalse(g["debt"][0]["upstream_changed"])
        self.assertEqual(g["queue"],"protected")

    def test_three_debt_kinds(self):
        self.assertEqual({d["kind"] for g in self.run_advice()["groups"] for d in g["debt"]},
                         {"retained-difference","omitted-addition","retained-deletion"})

    def test_exact_and_edited_move(self):
        kinds={e["kind"] for e in self.run_advice()["edges"]}
        self.assertIn("exact-move-upstream",kinds)
        self.assertIn("move-candidate-upstream",kinds)
        self.assertEqual(self.group("android/Foo.kt")["missing"],["missing.kt"])
        self.assertEqual(self.group("android/Foo.kt")["queue"],"protected")

    def test_ambiguous_move(self):
        self.t["upstream"]["other/Foo.kt"]=obj(11)
        self.p["rows"].append(dict(path="other/Foo.kt",objects={"base":None,"extra":None,"upstream":obj(11)},protected=False,review="required"))
        self.r["plan_sha256"]=digest(self.p)
        self.assertIn("ambiguous-move-upstream",{e["kind"] for e in self.run_advice()["edges"]})
        self.assertIn("other/Foo.kt",self.group("android/Foo.kt")["paths"])

    def test_deterministic_nonmutating(self):
        initial=copy.deepcopy((self.p,self.t,self.r))
        a=self.run_advice()
        self.assertEqual(a,self.run_advice())
        self.assertEqual(initial,(self.p,self.t,self.r))
        self.assertEqual(a["admitted_count"],len(self.p["rows"]))
        self.assertEqual(a["approval"],"not-implied")

    def test_reject_stale_plan(self):
        self.p["additional"].append("new.kt")
        with self.assertRaises(ValueError): self.run_advice()

    def test_reject_target(self):
        self.p["pins"]["target"]="a"*40
        self.r["plan_sha256"]=digest(self.p)
        with self.assertRaises(ValueError): self.run_advice()

    def test_reject_unadmitted_or_missing_row(self):
        self.p["rows"].pop()
        self.r["plan_sha256"]=digest(self.p)
        with self.assertRaises(ValueError): self.run_advice()

    def test_explicit_additional_is_not_auto_admitted(self):
        self.p["additional"] = ["future.kt"]
        self.p["rows"].append(dict(path="future.kt",objects={k:None for k in self.t},protected=True,review="required"))
        self.r["plan_sha256"] = digest(self.p)
        self.assertEqual(self.group("future.kt")["queue"],"protected")
        self.p["additional"].append("future.kt")
        self.r["plan_sha256"] = digest(self.p)
        with self.assertRaises(ValueError): self.run_advice()

    def test_direct_debt_change(self):
        self.t["upstream"]["debt.kt"] = obj(21)
        next(r for r in self.p["rows"] if r["path"]=="debt.kt")["objects"]["upstream"] = obj(21)
        self.r["plan_sha256"] = digest(self.p)
        self.assertTrue(self.group("debt.kt")["debt"][0]["upstream_changed"])

    def test_reject_stale_debt(self):
        self.r["debt"]["extra"]="a"*40
        with self.assertRaises(ValueError): self.run_advice()

    def test_reject_wrong_debt_object(self):
        self.r["debt"]["entries"][0]["extra_object"]=obj(999)
        with self.assertRaises(ValueError): self.run_advice()

    def test_reject_unsafe_path(self):
        self.r["edges"].append(dict(a="../oops",b="peer.kt",kind="test"))
        with self.assertRaises(ValueError): self.run_advice()

    def test_format_conservative(self):
        self.assertEqual(format_hint(b"x\n\n",b"x\n",True),"terminal-blank-lines-only-review")
        self.assertEqual(format_hint(b"x\n",b"x\n",True),"exact-bytes")
        for a,b,mode in [(b'"x y"\n',b'"xy"\n',True),(b'x',b'x\n',True),(b'x\r\n',b'x\n',True),
                         (b'x\n\n',b'x\n',False),(b'\xff\n\n',b'\xff\n',True)]:
            self.assertEqual(format_hint(a,b,mode),"unknown")


if __name__ == "__main__":
    unittest.main()

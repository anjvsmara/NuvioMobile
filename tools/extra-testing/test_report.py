import tempfile
import unittest
from pathlib import Path
from report import summarize, markdown

SELECTOR = "com.example.SampleTest"

class ReportTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)

    def write(self, body="", failures=0, errors=0, skipped=0, name="one", filename="TEST-one.xml"):
        (self.root / filename).write_text(
            f'<testsuite tests="1" failures="{failures}" errors="{errors}" skipped="{skipped}">'
            f'<testcase classname="{SELECTOR}" name="{name}">{body}</testcase></testsuite>')

    def result(self, code=0, log=""):
        return summarize(self.root, SELECTOR, {"one"}, code, log)

    def test_pass(self):
        self.write()
        self.assertEqual(self.result()["status"], "PASS")

    def test_not_run(self):
        self.assertEqual(self.result(None)["category"], "not-run")
        self.assertEqual(self.result(None)["status"], "FAIL")

    def test_missing(self):
        self.assertEqual(self.result()["status"], "FAIL")

    def test_malformed(self):
        (self.root / "TEST-one.xml").write_text("<broken")
        self.assertEqual(self.result()["status"], "FAIL")

    def test_failure_does_not_expose_message(self):
        self.write('<failure type="java.lang.AssertionError" message="SECRET-PLACEHOLDER"/>', failures=1)
        result = self.result(1)
        self.assertEqual(result["category"], "test-failure")
        self.assertNotIn("SECRET-PLACEHOLDER", markdown(result, "a"*40, 2))
        self.assertNotIn("SECRET-PLACEHOLDER", str(result))

    def test_error(self):
        self.write('<error type="private.example"/>', errors=1)
        self.assertEqual(self.result()["errors"], 1)
        self.assertEqual(self.result()["cases"][0]["type"], "not-disclosed")

    def test_skip(self):
        self.write("<skipped/>", skipped=1)
        self.assertEqual(self.result()["category"], "unexpected-skip")

    def test_duplicate(self):
        self.write()
        self.write(filename="TEST-two.xml")
        self.assertEqual(self.result()["status"], "FAIL")

    def test_unexpected_method(self):
        self.write(name="unexpected")
        self.assertEqual(self.result()["status"], "FAIL")
        self.assertNotIn("unexpected", str(self.result()["cases"]))

    def test_count_mismatch(self):
        self.write(failures=1)
        self.assertEqual(self.result()["status"], "FAIL")

    def test_gradle_failure_even_with_green_xml(self):
        self.write()
        self.assertEqual(self.result(1, "e: compile failure")["category"], "compilation")

    def test_missing_report_and_dependency_failure(self):
        self.assertEqual(self.result(1, "Could not resolve fixture")["category"], "dependency-or-runner")

if __name__ == "__main__":
    unittest.main()

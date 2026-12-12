import tempfile
import unittest
from pathlib import Path
from report import summarize, markdown, diagnose_log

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
        self.assertEqual(self.result(1, "Could not resolve fixture")["category"], "dependency-resolution")

    def test_specific_dependency_http_and_task(self):
        log = ("> Task :composeApp:downloadAudioSyncRuntime FAILED\n"
               "* What went wrong:\nExecution failed for task ':composeApp:downloadAudioSyncRuntime'.\n"
               "> Could not download fixture from https://secret.example/SECRET-PLACEHOLDER. "
               "Received status code 503 from server.\n* Try:\n")
        result = self.result(1, log)
        self.assertEqual(result["category"], "dependency-http-5xx")
        self.assertEqual(result["diagnostics"]["failed_tasks"], [":composeApp:downloadAudioSyncRuntime"])
        self.assertIn("dependency-resolution", result["diagnostics"]["evidence_codes"])
        self.assertEqual(result["diagnostics"]["http_statuses"], [503])
        self.assertNotIn("SECRET-PLACEHOLDER", str(result))
        self.assertNotIn("secret.example", markdown(result, "a"*40, 2))

    def test_compiler_location_and_unresolved_reference(self):
        log = ("e: file:///home/private/CollectionEditorScreen.kt:23:7 Unresolved reference SECRET-PLACEHOLDER\n"
               "* What went wrong:\nExecution failed for task ':composeApp:compileAndroidMain'.\nCompilation error\n* Try:\n")
        result = self.result(1, log)
        self.assertEqual(result["category"], "compilation-unresolved-reference")
        self.assertEqual(result["diagnostics"]["compiler_locations"],
                         [{"file": "CollectionEditorScreen.kt", "line": 23, "column": 7}])
        self.assertNotIn("private", str(result))
        self.assertNotIn("SECRET-PLACEHOLDER", str(result))

    def test_unknown_task_withheld(self):
        diagnostic = diagnose_log("> Task :private:SECRETPLACEHOLDER FAILED\n")
        self.assertEqual(diagnostic["failed_tasks"], [])
        self.assertTrue(diagnostic["unrecognized_task"])
        self.assertNotIn("SECRETPLACEHOLDER", str(diagnostic))

    def test_distinguishes_network_and_runner(self):
        for log, category in [
            ("UnknownHostException", "network-dns"),
            ("SSLHandshakeException", "network-tls"),
            ("Read timed out", "network-timeout"),
            ("Connection reset", "network-connection"),
            ("OutOfMemoryError", "runner-memory"),
            ("No space left on device", "runner-disk"),
            ("Gradle build daemon disappeared", "gradle-daemon"),
            ("SDK location not found", "sdk-configuration"),
            ("No tests found for given includes", "test-selection"),
            ("Received status code 429", "dependency-http-429"),
        ]:
            with self.subTest(category=category):
                self.assertEqual(self.result(1, log)["category"], category)

    def test_pre_failure_warning_does_not_override_summary(self):
        log = "Warning: Could not resolve optional fixture\n* What went wrong:\nSDK location not found\n* Try:\n"
        self.assertEqual(self.result(1, log)["category"], "sdk-configuration")

    def test_configuration_error_not_dependency(self):
        self.assertEqual(self.result(1, "Could not find method secret()")["category"], "gradle-configuration")

    def test_multiple_failure_summaries(self):
        log = ("* What went wrong:\nSDK location not found\n* Try:\n"
               "* What went wrong:\nReceived status code 502\n* Try:\n")
        diagnostic = diagnose_log(log)
        self.assertIn("sdk-configuration", diagnostic["evidence_codes"])
        self.assertIn("dependency-http-5xx", diagnostic["evidence_codes"])
        self.assertEqual(diagnostic["http_statuses"], [502])

    def test_unknown_source_path_not_emitted(self):
        diagnostic = diagnose_log("e: file:///secret/PrivateName.kt:11:3 Unresolved reference secret")
        self.assertEqual(diagnostic["compiler_locations"], [])
        self.assertNotIn("PrivateName", str(diagnostic))

    def test_no_guess_on_unknown_failure(self):
        result = self.result(1, "Unexpected fixture error SECRET-PLACEHOLDER")
        self.assertEqual(result["category"], "unclassified-gradle-failure")
        self.assertEqual(result["diagnostics"]["evidence_codes"], [])
        self.assertNotIn("SECRET-PLACEHOLDER", str(result))

    def test_test_failure_remains_primary_even_with_gradle_diagnostics(self):
        self.write('<failure type="java.lang.AssertionError"/>', failures=1)
        result = self.result(1, "> Task :composeApp:testAndroidHostTest FAILED\n")
        self.assertEqual(result["category"], "test-failure")
        self.assertEqual(result["diagnostics"]["failed_tasks"], [":composeApp:testAndroidHostTest"])

if __name__ == "__main__":
    unittest.main()

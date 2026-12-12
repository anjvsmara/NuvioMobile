"""Fail-closed JUnit summary; no raw exception messages or logs are published."""
import argparse
import json
import re
from pathlib import Path
import xml.etree.ElementTree as ET

IDENT = re.compile(r"[A-Za-z_][A-Za-z0-9_.$]*\Z")
SAFE_TYPES = {"java.lang.AssertionError", "org.junit.ComparisonFailure",
              "java.lang.IllegalStateException", "java.lang.IllegalArgumentException",
              "java.lang.NullPointerException"}

def classify_log(log):
    if re.search(r"(?m)^e: |Compilation error|Compilation failed", log):
        return "compilation"
    if re.search(r"Could not resolve|Could not download|SDK location not found|OutOfMemoryError|Gradle build daemon disappeared", log):
        return "dependency-or-runner"
    return "unclassified-gradle-failure"

def summarize(root, selector, methods, exit_code, log):
    if not IDENT.fullmatch(selector) or not methods or not all(IDENT.fullmatch(m) for m in methods):
        raise ValueError("Invalid selector or method allowlist")
    result = dict(status="FAIL", category="report-incomplete", selector=selector,
                  expected=len(methods), gradle_exit=exit_code, tests=0,
                  failures=0, errors=0, skipped=0, files=0, cases=[], issues=[])
    seen = set()
    for file in sorted(root.rglob("TEST-*.xml")):
        result["files"] += 1
        try:
            suite = ET.parse(file).getroot()
            if suite.tag != "testsuite":
                raise ValueError("Unexpected root")
            cases = suite.findall("testcase")
            counts = dict(tests=len(cases), failures=0, errors=0, skipped=0)
            for case in cases:
                name = case.get("name", "")
                if case.get("classname") != selector or name not in methods or name in seen:
                    raise ValueError("Unexpected or duplicate test")
                seen.add(name)
                outcomes = [(key, case.find(tag)) for key, tag in
                            (("failures", "failure"), ("errors", "error"), ("skipped", "skipped"))]
                present = [(key, elem) for key, elem in outcomes if elem is not None]
                if len(present) > 1:
                    raise ValueError("Conflicting outcomes")
                if present:
                    key, elem = present[0]
                    counts[key] += 1
                    kind = elem.get("type", "")
                    result["cases"].append(dict(method=name, outcome=key,
                        type=kind if kind in SAFE_TYPES else "not-disclosed"))
                else:
                    result["cases"].append(dict(method=name, outcome="passed"))
            for key, count in counts.items():
                if int(suite.get(key, "-1")) != count:
                    raise ValueError("Report count mismatch")
            for key, count in counts.items():
                result[key] += count
        except (ET.ParseError, OSError, ValueError):
            result["issues"].append("Malformed, duplicate or unexpected report")
    if seen != methods or result["tests"] != len(methods):
        result["issues"].append("Selected test coverage incomplete")
    if exit_code is None:
        result["category"] = "not-run"
    elif result["failures"] or result["errors"]:
        result["category"] = "test-failure"
    elif result["skipped"]:
        result["category"] = "unexpected-skip"
    elif exit_code != 0:
        result["category"] = classify_log(log)
    elif not result["issues"]:
        result["status"], result["category"] = "PASS", "selected-tests"
    return result

def markdown(result, sha, seconds):
    rows = ["## Extra targeted host tests", "",
            f"- Status: **{result['status']}** ({result['category']})",
            f"- Commit: {sha}", f"- Selector: {result['selector']}",
            f"- Gradle exit: {result['gradle_exit'] if result['gradle_exit'] is not None else 'not run'}; wall time: {seconds}s",
            f"- Expected: {result['expected']}; reported: {result['tests']}",
            f"- Failures: {result['failures']}; errors: {result['errors']}; skipped: {result['skipped']}",
            f"- XML files: {result['files']}",
            "- No APK assembly, signing or publication requested.",
            "- Not full regression or device acceptance."]
    for case in result["cases"]:
        rows.append(f"- {case['method']}: {case['outcome']} ({case.get('type', '-')})")
    for issue in result["issues"]:
        rows.append(f"- {issue}")
    return "\n".join(rows) + "\n"

def main():
    p = argparse.ArgumentParser()
    for key in ("root", "exit-file", "seconds-file", "log", "output", "summary"):
        p.add_argument("--" + key, type=Path, required=True)
    p.add_argument("--selector", required=True)
    p.add_argument("--methods", nargs="+", required=True)
    p.add_argument("--sha", required=True)
    args = p.parse_args()
    if not re.fullmatch(r"[0-9a-f]{40}", args.sha):
        raise ValueError("Invalid source commit")
    rc = int(args.exit_file.read_text()) if args.exit_file.is_file() else None
    seconds = int(args.seconds_file.read_text()) if args.seconds_file.is_file() else 0
    log = args.log.read_text(errors="replace") if args.log.is_file() else ""
    result = summarize(args.root, args.selector, set(args.methods), rc, log)
    result.update(sha=args.sha, gradle_seconds=seconds)
    args.output.mkdir(parents=True, exist_ok=True)
    (args.output / "result.json").write_text(json.dumps(result, indent=2) + "\n")
    summary = markdown(result, args.sha, seconds)
    (args.output / "summary.md").write_text(summary)
    with args.summary.open("a") as stream:
        stream.write(summary)
    print(summary)
    for case in result["cases"]:
        if case["outcome"] != "passed":
            print(f"::error title=Targeted test::{case['method']} ({case['outcome']}, {case['type']})")
    if result["status"] != "PASS":
        print(f"::error title=Targeted test gate::{result['category']}")
        return 1
    return 0

if __name__ == "__main__":
    raise SystemExit(main())

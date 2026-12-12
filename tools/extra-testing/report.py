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

# Fixed vocabulary only. Unknown identifiers, coordinates, URLs and raw messages
# are never echoed. Task names come from the previously reviewed host task graph.
SAFE_TASKS = {
    ":composeApp:" + name for name in (
        "testAndroidHostTest", "compileAndroidMain", "compileAndroidHostTest",
        "generateRuntimeConfigs", "downloadAudioSyncRuntime",
        "kmpPartiallyResolvedDependenciesChecker",
        "checkKotlinGradlePluginConfigurationErrors", "androidJar",
        "checkAndroidHostTestAarMetadata", "generateAndroidHostTestConfig",
        "packageAndroidHostTestForUnitTest", "processAndroidHostTestResources",
        "mergeAndroidHostTestResources", "mergeAndroidHostTestAssets",
        "processAndroidHostTestManifest", "processAndroidMainManifest",
        "compileAndroidMainLibraryResources", "generateAndroidMainRFile",
        "bundleAndroidMainClassesToCompileJar", "bundleAndroidMainClassesToRuntimeJar",
        "generateResourceAccessorsForCommonMain", "generateResourceAccessorsForCommonTest",
        "generateResourceAccessorsForAndroidMain", "generateResourceAccessorsForAndroidHostTest",
        "convertXmlValueResourcesForCommonMain", "convertXmlValueResourcesForCommonTest",
        "convertXmlValueResourcesForAndroidMain", "convertXmlValueResourcesForAndroidHostTest",
        "prepareComposeResourcesTaskForCommonMain", "prepareComposeResourcesTaskForCommonTest",
        "prepareComposeResourcesTaskForAndroidMain", "prepareComposeResourcesTaskForAndroidHostTest",
        "generateComposeResClass", "generateAndroidHostTestAssets",
        "generateAndroidHostTestResources", "mapAndroidHostTestSourceSetPaths",
        "mergeAndroidMainAssets", "packageAndroidMainResources", "parseAndroidMainLocalResources",
    )
}
SAFE_SOURCE_FILES = (
    "CollectionEditorScreen.kt", "CollectionCommunityPolishTest.kt",
    "EpisodeToolbarColorTest.kt", "SettingsTonalOptions.kt", "CommunityConfig.kt",
)
# Order is specificity, not a proof of the underlying root cause.
RULES = (
    ("dependency-http-5xx", r"(?i)(?:status code|HTTP(?:/[\d.]+)?)\s*[: ]?\s*5\d\d\b"),
    ("dependency-http-429", r"(?i)(?:status code|HTTP(?:/[\d.]+)?)\s*[: ]?\s*429\b"),
    ("dependency-http-auth", r"(?i)(?:status code|HTTP(?:/[\d.]+)?)\s*[: ]?\s*(?:401|403)\b"),
    ("dependency-http-not-found", r"(?i)(?:status code|HTTP(?:/[\d.]+)?)\s*[: ]?\s*404\b"),
    ("network-dns", r"(?i)UnknownHostException|Temporary failure in name resolution|Name or service not known"),
    ("network-tls", r"(?i)SSLHandshakeException|PKIX path building failed|certificate verify failed"),
    ("network-timeout", r"(?i)SocketTimeoutException|ConnectTimeoutException|Read timed out|Connection timed out"),
    ("network-connection", r"(?i)Connection reset|Connection refused|ConnectException"),
    ("runner-memory", r"(?i)OutOfMemoryError|Java heap space|GC overhead limit exceeded"),
    ("runner-disk", r"(?i)No space left on device|Disk quota exceeded"),
    ("gradle-daemon", r"(?i)Gradle build daemon disappeared|daemon disappeared unexpectedly"),
    ("sdk-configuration", r"(?i)SDK location not found|Failed to find target with hash string|SDK license.*not accepted"),
    ("test-selection", r"(?i)No tests found for given includes|No matching tests found"),
    ("compilation-unresolved-reference", r"(?im)^e: .*Unresolved reference"),
    ("compilation-type-mismatch", r"(?im)^e: .*(?:type mismatch|argument type mismatch)"),
    ("compilation", r"(?im)^e: |Compilation error|Compilation failed"),
    ("gradle-configuration", r"(?i)A problem occurred (?:evaluating|configuring) (?:root )?project|Could not find method|Could not get unknown property"),
    ("dependency-resolution", r"(?i)Could not resolve|Could not download|Could not find [A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:|Could not get resource"),
)

def diagnose_log(log):
    # Prefer the Gradle failure summary; Kotlin compiler lines may precede it.
    # Without a summary, evidence is explicitly lower confidence.
    headers = list(re.finditer(r"(?m)^\* What went wrong:[ \t]*$", log))
    if headers:
        failures = []
        for header in headers:
            failures.append(re.split(r"(?m)^\* (?:Try|Exception is|Get more help|What went wrong):",
                                     log[header.end():], maxsplit=1)[0])
        compiler = "\n".join(line for line in log.splitlines() if line.startswith("e: "))
        evidence = "\n".join(failures + [compiler])
    else:
        evidence = log
    # Limit public output to approved task names; never emit arbitrary matches.
    task_matches = re.findall(r"(?m)^> Task (:[\w:-]+) FAILED\s*$", log)
    task_matches += re.findall(r"Execution failed for task '(:[\w:-]+)'", evidence)
    tasks = sorted(set(task_matches) & SAFE_TASKS)
    codes = [code for code, pattern in RULES if re.search(pattern, evidence)]
    locations = []
    for line in evidence.splitlines():
        if not line.startswith("e: "):
            continue
        for name in SAFE_SOURCE_FILES:
            hit = re.search(r"(?:/|\\)" + re.escape(name) + r":(\d{1,6}):(\d{1,6})(?=\s|$)", line)
            if hit:
                location = {"file": name, "line": int(hit[1]), "column": int(hit[2])}
                if location not in locations and len(locations) < 8:
                    locations.append(location)
    return {
        "category": codes[0] if codes else "unclassified-gradle-failure",
        "evidence_codes": codes,
        "failed_tasks": tasks,
        "unrecognized_task": any(task not in SAFE_TASKS for task in task_matches),
        "evidence_scope": "failure-summary-and-compiler" if headers else "log-heuristic",
        "http_statuses": sorted({int(code) for code in re.findall(
            r"(?i)(?:status code|HTTP(?:/[\d.]+)?)\s*[: ]?\s*(401|403|404|429|5\d\d)\b", evidence)}),
        "compiler_locations": locations,
    }

def summarize(root, selector, methods, exit_code, log):
    if not IDENT.fullmatch(selector) or not methods or not all(IDENT.fullmatch(m) for m in methods):
        raise ValueError("Invalid selector or method allowlist")
    result = dict(status="FAIL", category="report-incomplete", selector=selector,
                  expected=len(methods), gradle_exit=exit_code, tests=0,
                  failures=0, errors=0, skipped=0, files=0, cases=[], issues=[])
    result["diagnostics"] = None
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
        result["diagnostics"] = diagnose_log(log)
        result["category"] = result["diagnostics"]["category"]
    elif not result["issues"]:
        result["status"], result["category"] = "PASS", "selected-tests"
    if exit_code not in (None, 0) and result["diagnostics"] is None:
        result["diagnostics"] = diagnose_log(log)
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
    diagnostic = result["diagnostics"]
    if diagnostic:
        rows.extend([
            f"- Evidence scope: {diagnostic['evidence_scope']} (pattern-based; not confirmed root cause)",
            "- Failed tasks: " + (", ".join(diagnostic["failed_tasks"]) or "not identified"),
            "- Evidence codes: " + (", ".join(diagnostic["evidence_codes"]) or "none matched"),
        ])
        if diagnostic["http_statuses"]:
            rows.append("- HTTP status evidence: " + ", ".join(map(str, diagnostic["http_statuses"])))
        if diagnostic["unrecognized_task"]:
            rows.append("- Additional task identifier withheld (not allowlisted).")
        for location in diagnostic["compiler_locations"]:
            rows.append(f"- Compiler location: {location['file']}:{location['line']}:{location['column']}")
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

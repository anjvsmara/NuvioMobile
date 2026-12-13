#!/usr/bin/env python3
"""Read-only lexical UI-color inventory. Matches are review candidates, not defects."""
import argparse
import collections
import json
import pathlib
import re
import subprocess

PATTERNS = {
    "color_literal": r"\bColor\s*\(|\bColor\s*\.\s*(?:White|Black|Gray|DarkGray|LightGray|Red|Green|Blue|Yellow|Cyan|Magenta|Transparent|Unspecified)\b|\b0[xX][0-9a-fA-F]{6,8}\b|#[0-9a-fA-F]{3,8}\b",
    "alpha_composite": r"\b(?:alpha\s*=|compositeOver\s*\(|lerp\s*\(|luminance\s*\(|withAlpha\s*\(|setAlpha\s*\()",
    "palette_token": r"\b(?:NuvioColorTokens|ThemeColorPalette|ThemeColors|themePalette|LocalTonalChoiceParent|LocalContentColor|LocalTextStyle|colorScheme|surfaceContainer\w*|tokens\s*\.\s*colors|nuvio\s*\.\s*colors|palette\s*\.)",
    "gradient_brush": r"\b(?:Brush\s*\.|SolidColor\s*\(|(?:linear|radial|sweep|horizontal|vertical)Gradient\s*\(|accentBrush\s*\(|enhancedAccentBrush\s*\(|gradientMask\s*\(|accentBackground\s*\(|accentGlyph\s*\(|RuntimeShader\s*\(|RenderEffect\s*\.)",
    "tonal_resolver": r"\b(?:tonalChoice\w*|settingsTonal\w*|TonalDetailOption|NuvioTonal\w*|withTonalInputSurface)\b",
    "paint_role": r"\b(?:\w*(?:Color|Colors|Tint|Brush)\s*=|color\s*=|tint\s*=|brush\s*=|background\s*\(|border\s*\(|draw(?:Behind|WithContent|WithCache|Rect|RoundRect|Line|Circle|Path|Arc)\s*\(|colorResource\s*\(|ColorStateList\b|set(?:BackgroundColor|TextColor|Tint|StatusBarColor|NavigationBarColor)\s*\()",
    "state_control": r"\b(?:\w*(?:selected|Selected|checked|Checked|focused|Focused|disabled|Disabled|error|Error|pressed|Pressed)(?:Container|Content|Track|Thumb|Label|Indicator|Border|Text|Icon)?Color\w*|(?:FilterChip|ChoiceChip|AssistChip|InputChip|Chip|Switch|Checkbox|RadioButton|Slider|TextField|OutlinedTextField|Button|OutlinedButton|IconButton|DropdownMenuItem|Canvas)\s*\()",
    "native_resource": r"(?:@(?:android:)?color/|\?(?:android:)?attr/|<color\b|<item\b[^>]*\bname\s*=\s*[\"'](?:android:)?(?:color|windowBackground|navigationBarColor|statusBarColor)|(?:android:)?(?:fillColor|strokeColor|tint|backgroundTint|textColor|color|stop-color)\s*=)",
}
RULES = {key: re.compile(value) for key, value in PATTERNS.items()}
EXTENSIONS = {".kt", ".java", ".xml", ".svg", ".css", ".scss", ".html"}
def git(*args):
    return subprocess.check_output(["git", *args])

def scope(path):
    parts = path.split("/")
    if any(part.lower().endswith("test") or part.lower().endswith("tests") for part in parts[:-1]):
        return "test"
    if "iosMain" in parts or path.startswith("iosApp/"):
        return "ios-deferred"
    if "commonMain" in parts:
        return "shared"
    if "androidMain" in parts or path.startswith("androidApp/"):
        return "android"
    return "other"

def area(path):
    m = re.search(r"/(?:features/([^/]+)|(core/ui))/", path)
    return (m.group(1) or m.group(2)) if m else "other"

def scan(source):
    return {
        k: matches
        for k, rule in RULES.items()
        if (matches := [n for n, line in enumerate(source.splitlines(), 1) if rule.search(line)])
    }

def self_test():
    sample = 'Color.White\nval x = Color(0xFF123456)\nalpha = 0.08f\nMaterialTheme.colorScheme.primary\nBrush.linearGradient(stops)\ntonalChoiceFill(parent, accent, selected)\nbackground(fill)\nselectedContainerColor = fill\nandroid:fillColor="#123456"\n'
    hits = scan(sample)
    expected = {"color_literal": [1, 2, 9], "alpha_composite": [3], "palette_token": [4],
                "gradient_brush": [5], "tonal_resolver": [6], "paint_role": [7, 8, 9],
                "state_control": [8], "native_resource": [9]}
    assert hits == expected, "pattern fixture mismatch"
    assert not scan("val count = 42")
    assert scope("composeApp/src/commonMain/kotlin/X.kt") == "shared"
    assert scope("composeApp/src/androidHostTest/kotlin/X.kt") == "test"
    assert scope("androidApp/src/main/res/values/colors.xml") == "android"
    assert scope("composeApp/src/iosMain/kotlin/X.kt") == "ios-deferred"
    assert area("composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/X.kt") == "player"
    assert area("composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/X.kt") == "core/ui"
    print("Scanner fixture assertions PASS")

def inventory(pin):
    raw = git("ls-tree", "-r", "-z", "--full-tree", pin)
    tracked = collections.Counter()
    selected = collections.Counter()
    scanned = collections.Counter()
    matched = collections.Counter()
    skipped = []
    rows = []
    by_area = collections.defaultdict(collections.Counter)
    totals = collections.Counter()
    for entry in raw.split(b"\0"):
        if not entry:
            continue
        metadata, name = entry.split(b"\t", 1)
        mode, kind, oid = metadata.decode("ascii").split()
        path = name.decode("utf-8")
        ext = pathlib.PurePosixPath(path).suffix.lower()
        tracked[ext or "(none)"] += 1
        if ext not in EXTENSIONS:
            continue
        group = scope(path)
        selected[group] += 1
        if kind != "blob" or mode not in {"100644", "100755"}:
            skipped.append({"path": path, "reason": "nonregular"})
            continue
        data = git("cat-file", "blob", oid)
        if data.startswith(b"version https://git-lfs.github.com/spec/v1"):
            skipped.append({"path": path, "reason": "lfs"})
            continue
        try:
            source = data.decode("utf-8")
        except UnicodeDecodeError:
            skipped.append({"path": path, "reason": "not_utf8"})
            continue
        scanned[group] += 1
        ar = area(path)
        by_area[ar]["scanned"] += 1
        hits = scan(source)
        if not hits:
            continue
        matched[group] += 1
        by_area[ar]["matched"] += 1
        unique = len(set(n for nums in hits.values() for n in nums))
        by_area[ar]["candidate_lines"] += unique
        for key, nums in hits.items():
            totals[key] += len(nums)
            by_area[ar][key] += len(nums)
        rows.append({"path": path, "blob": oid, "scope": group, "area": ar,
                     "candidate_lines": unique, "lines_by_rule": hits})
    assert sum(selected.values()) == sum(scanned.values()) + len(skipped)
    report = {"schema": 1, "pin": pin, "extensions": sorted(EXTENSIONS),
              "tracked_extensions": dict(tracked), "selected": dict(selected),
              "scanned": dict(scanned), "matched": dict(matched),
              "skipped": skipped, "rule_line_counts": dict(totals),
              "areas": {a: dict(v) for a, v in sorted(by_area.items())},
              "files": rows,
              "limitations": ["Lexical line matches; categories overlap, comments and tests may match.",
                              "Aliases, indirect drawing, generated/dependency code and runtime pixels may be missed.",
                              "No automatic bug classification or semantic coverage claim."]}
    return report

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--pin")
    parser.add_argument("--output", type=pathlib.Path)
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return
    if not args.pin or not args.output:
        parser.error("--pin and --output required")
    pin = git("rev-parse", "--verify", args.pin + "^{commit}").decode().strip()
    report = inventory(pin)
    args.output.write_text(json.dumps(report, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    summary = {k: v for k, v in report.items() if k not in {"files", "areas", "tracked_extensions"}}
    summary["candidate_lines"] = sum(row["candidate_lines"] for row in report["files"])
    summary["areas"] = report["areas"]
    print("COLOR_INVENTORY_SUMMARY " + json.dumps(summary, sort_keys=True))
    if report["skipped"]:
        raise SystemExit("Some selected files could not be scanned; inspect inventory metadata.")
if __name__ == "__main__":
    main()

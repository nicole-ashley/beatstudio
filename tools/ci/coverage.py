#!/usr/bin/env python3
"""Uncovered counts of a Kover XML report, compared against main's.

Usage: coverage.py <report.xml> [<main report.xml> <main sha>]

Prints the Markdown of the PR's coverage comment: the uncovered lines, instructions, branches and
functions, their change against main when main's report is given, the files whose uncovered lines
changed, and the files with the most uncovered lines. Exits 1 when the uncovered lines went up.
"""
import os
import sys
import xml.etree.ElementTree as ET

# Kover counter type -> row label. Kover measures JVM bytecode, so instructions stand in for statements.
COUNTERS = {"LINE": "📏 Lines", "INSTRUCTION": "⚙️ Instructions", "BRANCH": "🔀 Branches", "METHOD": "🧩 Functions"}
PACKAGE_ROOT = "kiwi/ashley/nicole/beatstudio/"
TOP_FILES = 10


def missed(element):
    """Missed count of each counter directly under an element of the report."""
    return {c.get("type"): int(c.get("missed")) for c in element.findall("counter") if c.get("type") in COUNTERS}


def read(path):
    """The report's totals, and the counts of each source file by its path below the package root.

    Files are summed from their classes, because Kover's per-file counters leave out functions.
    """
    root = ET.parse(path).getroot()
    files = {}
    for package in root.findall("package"):
        name = package.get("name").removeprefix(PACKAGE_ROOT)
        for cls in package.findall("class"):
            counts = files.setdefault(f"{name}/{cls.get('sourcefilename')}", {})
            for key, value in missed(cls).items():
                counts[key] = counts.get(key, 0) + value
    return missed(root), files


def change(delta):
    if delta > 0:
        return f"🔴 +{delta}"
    if delta < 0:
        return f"🟢 {delta}"
    return "⚪ 0"


def module(path):
    """The Gradle module of a file: :core holds the package core and below."""
    return "core" if path == "core" or path.startswith("core/") else "shared"


def main(args):
    totals, files = read(args[0])
    base_totals, base_files = read(args[1]) if len(args) > 1 else (None, {})
    out = ["### 🧪 Unit test coverage gaps", ""]
    if base_totals is None:
        out.append("Code that the `core` and `shared` unit tests do not reach. No coverage from main yet, so nothing to compare.")
        out += ["", "| | Uncovered |", "| --- | ---: |"]
        out += [f"| {label} | {totals.get(key, 0)} |" for key, label in COUNTERS.items()]
    else:
        sha = args[2]
        url = f"{os.environ.get('GITHUB_SERVER_URL', 'https://github.com')}/{os.environ.get('GITHUB_REPOSITORY', '')}/commit/{sha}"
        out.append(f"Code that the `core` and `shared` unit tests do not reach, compared with main at [{sha[:7]}]({url}).")
        out += ["", "| | Uncovered | Change |", "| --- | ---: | ---: |"]
        out += [f"| {label} | {totals.get(key, 0)} | {change(totals.get(key, 0) - base_totals.get(key, 0))} |"
                for key, label in COUNTERS.items()]

    # Uncovered lines of each module.
    out += ["", "| Module | 📏 Lines | 🔀 Branches | 🧩 Functions |", "| --- | ---: | ---: | ---: |"]
    for name in ("core", "shared"):
        counts = [c for path, c in files.items() if module(path) == name]
        out.append(f"| `{name}` | " + " | ".join(str(sum(c.get(k, 0) for c in counts)) for k in ("LINE", "BRANCH", "METHOD")) + " |")

    lines = 0
    if base_totals is not None:
        lines = totals.get("LINE", 0) - base_totals.get("LINE", 0)
        changed = sorted(
            ((path, files.get(path, {}).get("LINE", 0) - base_files.get(path, {}).get("LINE", 0))
             for path in files.keys() | base_files.keys()),
            key=lambda item: (-item[1], item[0]),
        )
        changed = [(path, delta) for path, delta in changed if delta]
        if changed:
            out += ["", "**📈 Files whose uncovered lines changed**", "", "| File | 📏 Lines | Change |", "| --- | ---: | ---: |"]
            out += [f"| `{path}` | {files.get(path, {}).get('LINE', 0)} | {change(delta)} |" for path, delta in changed]

    top = sorted(files.items(), key=lambda item: (-item[1].get("LINE", 0), item[0]))[:TOP_FILES]
    out += ["", f"<details><summary>📂 The {TOP_FILES} files with the most uncovered lines</summary>", "",
            "| File | 📏 Lines | 🔀 Branches | 🧩 Functions |", "| --- | ---: | ---: | ---: |"]
    out += [f"| `{path}` | {c.get('LINE', 0)} | {c.get('BRANCH', 0)} | {c.get('METHOD', 0)} |" for path, c in top]
    out += ["", "</details>", ""]

    if base_totals is not None:
        out.append(f"❌ Uncovered lines went up by {lines}." if lines > 0 else "✅ No new uncovered lines.")
    print("\n".join(out))
    return 1 if lines > 0 else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

#!/usr/bin/env python3
"""Uncovered counts of a Kover XML report, compared against main's.

Usage: coverage.py <report.xml> [<main report.xml> <main sha>]

Prints a Markdown table of the uncovered lines, instructions, branches and functions, with the
change against main when main's report is given. Exits 1 when the uncovered lines went up.
"""
import sys
import xml.etree.ElementTree as ET

# Kover counter type -> row label. Kover measures JVM bytecode, so instructions stand in for statements.
COUNTERS = {"LINE": "Lines", "INSTRUCTION": "Instructions", "BRANCH": "Branches", "METHOD": "Functions"}


def uncovered(path):
    """Missed count of each counter, from the report's totals (the root's own counters)."""
    root = ET.parse(path).getroot()
    return {c.get("type"): int(c.get("missed")) for c in root.findall("counter") if c.get("type") in COUNTERS}


def main(args):
    head = uncovered(args[0])
    base = uncovered(args[1]) if len(args) > 1 else None
    if base is None:
        print("**Uncovered** (no coverage from main yet)\n")
        print("| | Uncovered |\n| --- | ---: |")
        for key, label in COUNTERS.items():
            print(f"| {label} | {head.get(key, 0)} |")
        return 0
    print(f"**Uncovered** vs main {args[2][:7]}\n")
    print("| | Uncovered | Change |\n| --- | ---: | ---: |")
    for key, label in COUNTERS.items():
        delta = head.get(key, 0) - base.get(key, 0)
        print(f"| {label} | {head.get(key, 0)} | {f'{delta:+d}' if delta else '0'} |")
    lines = head.get("LINE", 0) - base.get("LINE", 0)
    if lines > 0:
        print(f"\nUncovered lines went up by {lines}.")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

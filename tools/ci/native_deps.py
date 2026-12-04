#!/usr/bin/env python3
"""Report native libraries (CMake FetchContent) that have a newer release tag on GitHub.

Dependabot cannot read CMake files, so this covers them instead. Every CMakeLists.txt in the
repository is scanned for FetchContent URLs of the form
    https://github.com/<owner>/<repo>/archive/refs/tags/<tag>.tar.gz
and the tag is compared with the newest release-like tag of that repository (pre-releases such
as -rc1 or -beta are ignored).

Prints a Markdown table of the outdated libraries, or nothing when all are current.
Usage: native_deps.py [repository root]   (needs the gh CLI with GH_TOKEN)
"""
import json
import pathlib
import re
import subprocess
import sys

URL = re.compile(r"https://github\.com/([\w.-]+)/([\w.-]+)/archive/refs/tags/(.+?)\.(?:tar\.gz|zip)")
VERSION = re.compile(r"^[^\d]*(\d+(?:\.\d+)*)$")


def version(tag):
    """The numeric parts of a release tag (v1.3.5, 0.4.9, release-1.2), or None for others."""
    match = VERSION.match(tag)
    return tuple(int(part) for part in match.group(1).split(".")) if match else None


def latest_tag(owner, repo):
    out = subprocess.run(
        ["gh", "api", f"repos/{owner}/{repo}/tags?per_page=100", "--jq", ".[].name"],
        check=True, capture_output=True, text=True).stdout
    tags = [(version(tag), tag) for tag in out.split()]
    tags = [entry for entry in tags if entry[0] is not None]
    return max(tags)[1] if tags else None


def main():
    root = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else ".")
    rows = []
    seen = set()
    for cmake in sorted(root.rglob("CMakeLists.txt")):
        if any(part in ("build", ".cxx", ".gradle") for part in cmake.relative_to(root).parts):
            continue
        for owner, repo, tag in URL.findall(cmake.read_text()):
            if (owner, repo, tag) in seen:
                continue
            seen.add((owner, repo, tag))
            current = version(tag)
            newest = latest_tag(owner, repo)
            if current is not None and newest is not None and version(newest) > current:
                rows.append(f"| [{owner}/{repo}](https://github.com/{owner}/{repo}/tags) | {tag} "
                            f"| {newest} | `{cmake.relative_to(root)}` |")
    if rows:
        print("| Library | Pinned | Newest | File |")
        print("| --- | --- | --- | --- |")
        print("\n".join(rows))


if __name__ == "__main__":
    main()

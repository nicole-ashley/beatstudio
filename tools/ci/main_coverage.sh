#!/usr/bin/env bash
# Downloads the coverage report of the newest build of main into <dir>/report.xml and prints that
# build's commit. Prints nothing when main has no coverage artifact yet.
# Usage: main_coverage.sh <dir>   (needs GH_TOKEN and GITHUB_REPOSITORY)
set -euo pipefail

dir="$1"
read -r id sha < <(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=coverage&per_page=100" \
  --jq '[.artifacts[] | select(.expired | not) | select(.workflow_run.head_branch == "main")][0] | "\(.id) \(.workflow_run.head_sha)"' ) || true
[[ -n "${id:-}" && "$id" != null ]] || exit 0
mkdir -p "$dir"
gh api "repos/$GITHUB_REPOSITORY/actions/artifacts/$id/zip" > "$dir/coverage.zip"
unzip -o -q "$dir/coverage.zip" -d "$dir"
echo "$sha"

#!/usr/bin/env bash
# Creates or updates the one build comment on a pull request.
# Usage: pr_comment.sh <pr number> <body file>   (needs GH_TOKEN and GITHUB_REPOSITORY)
set -euo pipefail

pr="$1" marker="<!-- beatstudio-build -->"
body="$marker"$'\n'"$(cat "$2")"

id=$(gh api --paginate "repos/$GITHUB_REPOSITORY/issues/$pr/comments" \
  --jq ".[] | select(.user.login == \"github-actions[bot]\" and (.body | startswith(\"$marker\"))) | .id" | head -n1)

if [[ -n "$id" ]]; then
  gh api -X PATCH "repos/$GITHUB_REPOSITORY/issues/comments/$id" -f body="$body" > /dev/null
else
  gh api -X POST "repos/$GITHUB_REPOSITORY/issues/$pr/comments" -f body="$body" > /dev/null
fi

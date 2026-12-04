#!/usr/bin/env bash
# Keeps one open issue listing outdated native libraries (see native_deps.py): opens or updates it
# while there are updates, closes it when there are none.
# Usage: native_deps_issue.sh <report file>   (needs GH_TOKEN and GITHUB_REPOSITORY)
set -euo pipefail

marker="<!-- beatstudio-native-deps -->"
title="Native library updates"

id=$(gh api "repos/$GITHUB_REPOSITORY/issues?state=open&creator=github-actions%5Bbot%5D&per_page=100" \
  --jq ".[] | select(.pull_request == null and (.body // \"\" | startswith(\"$marker\"))) | .number" | head -n1)

if [[ -s "$1" ]]; then
  body="$marker"$'\n'"Newer tags exist for these CMake FetchContent libraries. To update one, change the tag in its URL and the URL_HASH (\`curl -sL <url> | sha256sum\`)."$'\n\n'"$(cat "$1")"
  if [[ -n "$id" ]]; then
    gh api -X PATCH "repos/$GITHUB_REPOSITORY/issues/$id" -f body="$body" > /dev/null
  else
    gh api -X POST "repos/$GITHUB_REPOSITORY/issues" -f title="$title" -f body="$body" > /dev/null
  fi
elif [[ -n "$id" ]]; then
  gh api -X PATCH "repos/$GITHUB_REPOSITORY/issues/$id" -f state=closed > /dev/null
fi

#!/usr/bin/env bash
# Deletes beta releases and their tags, keeping the newest ones.
# Usage: prune_betas.sh <number to keep>   (needs GH_TOKEN and GITHUB_REPOSITORY)
set -euo pipefail

keep="$1"
gh api --paginate "repos/$GITHUB_REPOSITORY/releases" \
  --jq '.[] | select(.prerelease and (.tag_name | test("^v.*-beta\\."))) | [.created_at, .id, .tag_name] | @tsv' |
  sort -r | tail -n +"$((keep + 1))" |
  while IFS=$'\t' read -r _ id tag; do
    gh api -X DELETE "repos/$GITHUB_REPOSITORY/releases/$id"
    gh api -X DELETE "repos/$GITHUB_REPOSITORY/git/refs/tags/$tag"
  done

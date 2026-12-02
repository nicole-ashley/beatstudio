#!/usr/bin/env bash
# Works out the version of this CI build and writes it to $GITHUB_OUTPUT (or stdout).
#   kind          pr, beta or release
#   code          versionCode: the workflow run number, so it always goes up
#   name          versionName
#   tag           release tag (beta and release builds)
#   app_id_suffix app ID suffix (PR builds)
#   app_name      app name (PR builds)
# Needs the full history and tags (actions/checkout with fetch-depth: 0).
set -euo pipefail

: "${GITHUB_RUN_NUMBER:?}" "${GITHUB_REF:?}"
out="${GITHUB_OUTPUT:-/dev/stdout}"

# Latest stable tag (vX.Y.Z, no suffix) and the version after it.
last=$(git describe --tags --abbrev=0 --match 'v[0-9]*' --exclude '*-*' 2>/dev/null || true)
if [[ -n "$last" ]]; then
  IFS=. read -r major minor _ <<< "${last#v}"
  next="$major.$((minor + 1)).0"
  commits=$(git rev-list --count "$last..HEAD")
else
  next="0.1.0"
  commits=$(git rev-list --count HEAD)
fi

suffix="" app_name="" tag=""
case "$GITHUB_REF" in
  refs/tags/v*)
    kind=release
    tag="${GITHUB_REF#refs/tags/}"
    name="${tag#v}"
    ;;
  refs/pull/*)
    kind=pr
    pr="${GITHUB_REF#refs/pull/}"; pr="${pr%%/*}"
    name="$next-pr$pr.$GITHUB_RUN_NUMBER"
    suffix=".pr$pr"
    app_name="Beatstudio PR $pr"
    ;;
  *)
    kind=beta
    name="$next-beta.$commits"
    tag="v$name"
    ;;
esac

{
  echo "kind=$kind"
  echo "code=$GITHUB_RUN_NUMBER"
  echo "name=$name"
  echo "tag=$tag"
  echo "app_id_suffix=$suffix"
  echo "app_name=$app_name"
} >> "$out"

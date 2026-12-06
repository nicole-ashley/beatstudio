#!/usr/bin/env bash
# Fails if platform APIs leak out of their place (see CLAUDE.md):
#   android.*                anywhere outside androidApp/
#   java.*, javax.*          in common code (commonMain, commonTest)
# The iOS compile check catches these too, but later and with a less direct error.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

status=0
android=$(git grep -nE '^import android\.' -- '*.kt' ':!androidApp/' || true)
if [[ -n "$android" ]]; then
  echo "android.* imports outside androidApp/:"; echo "$android"; status=1
fi
jvm=$(git grep -nE '^import javax?\.' -- '*/src/commonMain/*.kt' '*/src/commonTest/*.kt' || true)
if [[ -n "$jvm" ]]; then
  echo "java.* or javax.* imports in common code:"; echo "$jvm"; status=1
fi
exit $status

#!/usr/bin/env bash
# TRIAL only: long words, focus unseen, focus that stays.
set -uo pipefail
cd "$(dirname "$0")/.."
(cd e2e && node node_modules/@playwright/test/cli.js install-deps firefox webkit) >/dev/null
for name in chromium firefox webkit; do
  echo "=== $name"
  E2E_BROWSER=$name ci/browser-tests.sh "$1" --project "full-$name" --reporter list --workers 2 \
    --repeat-each 4 tests/setup/setupKeyAxe.spec.ts tests/unlock/unlockAxe.spec.ts
done
exit 1

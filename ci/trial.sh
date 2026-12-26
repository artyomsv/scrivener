#!/usr/bin/env bash
# TRIAL only: where the lines of Firefox and WebKit come from.
set -uo pipefail
cd "$(dirname "$0")/.."
(cd e2e && node node_modules/@playwright/test/cli.js install-deps firefox webkit) >/dev/null
for name in chromium firefox webkit; do
  for trace in off on; do
    echo "=== $name, trace $trace"
    E2E_BROWSER=$name ci/browser-tests.sh "$1" --project "full-$name" --reporter list --workers 1 \
      --trace "$trace" tests/setup/trial.spec.ts
  done
done
exit 1

#!/usr/bin/env bash
# TRIAL only: the full run in Firefox and WebKit.
set -uo pipefail
cd "$(dirname "$0")/.."
(cd e2e && node node_modules/@playwright/test/cli.js install-deps firefox webkit) >/dev/null
for browser in firefox chromium webkit; do
  for project in full serial; do
    [[ $project-$browser != serial-chromium ]] || continue
    echo "PROBE == $project-$browser"
    E2E_BROWSER=$browser ci/browser-tests.sh "$1" --project "$project-$browser" --reporter list --grep TRIAL --repeat-each 3
  done
done
rm -r e2e/tests/trial
SECONDS=0
code=0
ci/full-browser-set.sh "$1" "$RUNNER_TEMP/unstable" firefox webkit || code=$?
echo "TRIAL exit code $code after $SECONDS s, unstable: $(cat "$RUNNER_TEMP/unstable")"
exit 1

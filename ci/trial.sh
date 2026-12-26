#!/usr/bin/env bash
# TRIAL only: the full run in Firefox and WebKit.
set -uo pipefail
cd "$(dirname "$0")/.."
(cd e2e && node node_modules/@playwright/test/cli.js install-deps firefox webkit) >/dev/null
SECONDS=0
code=0
ci/full-browser-set.sh "$1" "$RUNNER_TEMP/unstable" firefox webkit || code=$?
echo "TRIAL exit code $code after $SECONDS s, unstable: $(cat "$RUNNER_TEMP/unstable")"
exit 1

#!/usr/bin/env bash
# TRIAL only: the set-up and the unlock page in the other two browsers.
set -uo pipefail
cd "$(dirname "$0")/.."
(cd e2e && node node_modules/@playwright/test/cli.js install-deps firefox webkit) >/dev/null
red=0
for name in firefox webkit; do
  E2E_BROWSER=$name ci/browser-tests.sh "$1" --project "full-$name" --reporter list \
    tests/setup tests/unlock || red=1
done
exit "$red"

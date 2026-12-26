#!/usr/bin/env bash
# The browser tests of the full run (part 11, sections 7.6 and 7.7): all tests in the full Chromium, and
# then the tests that change a global setting, alone. A red test gets one repeat. A test with the tag
# @no-repeat gets none, because the full run is the proof for a release.
#
#   ci/full-browser-set.sh <ca.crt of the running stack> <new file>
#
# The new file gets a list as JSON with each test that passed only the second time: [{"file", "title"}].
# Firefox and WebKit come with E33-11.
# Exit code 0: green, also with such a test. 1: a test is red. 2: the set did not run.
set -euo pipefail

fail() {
  echo "full-browser-set: $1" >&2
  exit 2
}

[[ $# -eq 2 && -f $1 ]] || fail "usage: $0 <ca.crt> <new file>"
ca=$(realpath -- "$1")
list=$(realpath -m -- "$2")
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
red=0

run() { # name, browser of ci/tools.lock, word for Playwright...
  local name=$1 browser=$2 code=0
  shift 2
  # The report can hold a text of a page, so it stays in the work folder.
  E2E_BROWSER=$browser PLAYWRIGHT_JSON_OUTPUT_FILE=$work/$name.json \
    ci/browser-tests.sh "$ca" --reporter list,json --output "test-results/$name" "$@" || code=$?
  [[ $code -le 1 && -s $work/$name.json ]] || fail "$name: Playwright did not run, exit code $code"
  [[ $code -eq 0 ]] || red=1
}

run repeat chromium --project full-chromium --grep-invert '@no-repeat(?![\w-])' --retries 1
run no-repeat chromium --project full-chromium --grep '@no-repeat(?![\w-])' --pass-with-no-tests
run serial chromium-headless-shell --project serial --pass-with-no-tests

# "flaky" is the word of Playwright for a test that was red and then green.
jq --slurp --compact-output '
  [.[] | .. | objects | .specs[]? | select(any(.tests[]; .status == "flaky")) | {file, title}]
' "$work"/*.json >"$list" || fail "cannot read the report of Playwright"
echo "full-browser-set: $(jq length "$list") tests passed only the second time"
exit "$red"

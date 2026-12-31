#!/usr/bin/env bash
# The browser tests of the full run (part 11, sections 7.6 and 7.7): all tests in each browser, and
# then the tests that change a global setting, alone. A red test gets one repeat. A test with the tag
# @no-repeat gets none, because the full run is the proof for a release.
#
#   ci/full-browser-set.sh <ca.crt of the running stack> <new file> [browser]...
#
# Without a name: chromium, firefox and webkit. The last two need packages of the system, see
# ci/browser-folder.sh.
#
# The new file gets a list as JSON with each test that passed only the second time: [{"file", "title"}].
# Exit code 0: green, also with such a test. 1: a test is red. 2: the set did not run.
set -euo pipefail

fail() {
  echo "full-browser-set: $1" >&2
  exit 2
}

[[ $# -ge 2 && -f $1 ]] || fail "usage: $0 <ca.crt> <new file> [browser]..."
ca=$(realpath -- "$1")
list=$(realpath -m -- "$2")
shift 2
[[ $# -gt 0 ]] || set -- chromium firefox webkit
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

for browser in "$@"; do
  run "$browser-repeat" "$browser" --project "full-$browser" --grep-invert '@no-repeat(?![\w-])' --retries 1
  run "$browser-no-repeat" "$browser" --project "full-$browser" --grep '@no-repeat(?![\w-])' --pass-with-no-tests
  # Chromium has them below, in the headless shell.
  [[ $browser == chromium ]] ||
    run "$browser-serial" "$browser" --project "serial-$browser" --pass-with-no-tests
done
run serial chromium-headless-shell --project serial --pass-with-no-tests

# Each test writes its pictures here, also a green one, and the next browser writes over them. The picture of a
# red test is in the folder of this test. Without the others the report is under its limit (part 11, section 7.8).
rm -rf e2e/test-results/pictures

# "flaky" is the word of Playwright for a test that was red and then green.
jq --slurp --compact-output '
  [.[] | .. | objects | .specs[]? | select(any(.tests[]; .status == "flaky")) | {file, title}] | unique
' "$work"/*.json >"$list" || fail "cannot read the report of Playwright"
echo "full-browser-set: $(jq length "$list") tests passed only the second time"
exit "$red"

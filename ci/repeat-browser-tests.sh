#!/usr/bin/env bash
# Runs each file with a new or changed browser test 10 times (part 11, section 7.7, rule 5). One red
# run is enough for a red result. A test that needs more than 3 minutes for this is red too.
#
#   ci/repeat-browser-tests.sh <base> <head> [ca.crt of the running stack]
#   ci/repeat-browser-tests.sh --list <base> <head>
#
# It compares with the point where the branch started. The stack must run already.
# --list only prints the names of the files, and nothing when there is no such test.
# Exit code 0: each run was green, or there is no such test. Else: a red run, or nothing could run.
set -euo pipefail

max_seconds=180

fail() {
  echo "repeat-browser-tests: $1" >&2
  exit 2
}

only_list=no
if [[ ${1:-} == --list ]]; then
  only_list=yes
  shift
fi
[[ $# -eq 2 || $# -eq 3 ]] || fail "usage: $0 [--list] <base> <head> [ca.crt]"
ca=$(realpath -m -- "${3:-$(dirname "$0")/../deploy/local/secrets/tls/ca.crt}")
cd "$(dirname "$0")/.."

list=$(mktemp)
trap 'rm -f "$list"' EXIT
git diff --name-only --no-renames --diff-filter=d -z --end-of-options "$1...$2" -- \
  ':(glob)e2e/tests/**/*.spec.ts' ':(glob)e2e/tests/**/*.test.ts' >"$list" ||
  fail "cannot compare '$1' with '$2'"
mapfile -d '' -t files <"$list"
if [[ $only_list == yes ]]; then
  if [[ ${#files[@]} -gt 0 ]]; then printf '%q\n' "${files[@]}"; fi
  exit
fi
if [[ ${#files[@]} -eq 0 ]]; then
  echo "No new or changed browser test"
  exit
fi
echo "New or changed browser tests:"
printf '  %q\n' "${files[@]}"
[[ -f $ca ]] || fail "these tests need a running stack, and this job has none: there is no local CA"

# Playwright reads each name as a pattern.
mapfile -d '' -t patterns < <(printf '%s\0' "${files[@]#e2e/}" | sed -z 's/[][\\.*^$+?(){}|]/\\&/g')
end=$((SECONDS + max_seconds))
red=0
# Tests that change a global setting run alone, after the others.
for project in repeat repeat-serial; do
  left=$((end - SECONDS))
  [[ $left -gt 0 ]] || fail "10 runs need more than $max_seconds seconds. Make the change smaller"
  ci/browser-tests.sh "$ca" --config playwright.repeat.config.ts --project "$project" \
    --reporter list --global-timeout "${left}000" --pass-with-no-tests "${patterns[@]}" || red=1
done
[[ $red -eq 0 ]] || echo "A new or changed browser test is unstable, broken or too slow (part 11, section 7.7)"
exit "$red"

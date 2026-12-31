#!/usr/bin/env bash
# Runs each file with a new or changed browser test 10 times (part 11, section 7.7, rule 5). One red
# run is enough for a red result. More than 3 minutes for this on one machine is red too.
#
#   ci/repeat-browser-tests.sh [--part <number>/<parts>] <base> <head> [ca.crt of the running stack]
#   ci/repeat-browser-tests.sh --list <base> <head>
#   ci/repeat-browser-tests.sh --parts <base> <head>
#
# With more tests, 2 to 5 machines share the 10 runs. Each part runs all listed tests, for example 4, 3
# and 3 times. So the parts have nearly equal work, and no test gets lost between them. --parts prints how many
# parts are needed, and 0 when there is no such test.
# It compares with the point where the branch started. The stack must run already.
# --list only prints the names of the files, and nothing when there is no such test.
# Exit code 0: each run was green, or there is no such test. Else: a red run, or nothing could run.
set -euo pipefail

max_seconds=180
repeats=10
max_parts=5
# 10 runs of one test with the real service need up to 40 s with two workers: 4 tests fill one machine.
# On 26.12.2026, 22 tests needed 39 to 48 s for one run of all. So 5 machines with 2 runs have room for about 40.
tests_per_part=4

fail() {
  echo "repeat-browser-tests: $1" >&2
  exit 2
}

mode=run
part=1
parts=1
case ${1:-} in
  --list | --parts)
    mode=${1#--}
    shift
    ;;
  --part)
    [[ ${2:-} =~ ^([1-9])/([1-9])$ ]] || fail "--part needs <number>/<parts>"
    part=${BASH_REMATCH[1]}
    parts=${BASH_REMATCH[2]}
    [[ $part -le $parts && $parts -le $max_parts ]] || fail "there is no part $part of $parts"
    shift 2
    ;;
esac
[[ $# -eq 2 || $# -eq 3 ]] || fail "usage: $0 [--list | --parts | --part <number>/<parts>] <base> <head> [ca.crt]"
ca=$(realpath -m -- "${3:-$(dirname "$0")/../deploy/local/secrets/tls/ca.crt}")
cd "$(dirname "$0")/.."

list=$(mktemp)
trap 'rm -f "$list"' EXIT
git diff --name-only --no-renames --diff-filter=d -z --end-of-options "$1...$2" -- \
  ':(glob)e2e/tests/**/*.spec.ts' ':(glob)e2e/tests/**/*.test.ts' >"$list" ||
  fail "cannot compare '$1' with '$2'"
mapfile -d '' -t files <"$list"
if [[ $mode == list ]]; then
  if [[ ${#files[@]} -gt 0 ]]; then printf '%q\n' "${files[@]}"; fi
  exit
fi
# One part for each file, or for each 4 tests when a file has many. A test in a loop counts once, so this
# is only a guess. A wrong guess costs time and never a test.
if [[ $mode == parts ]]; then
  needed=${#files[@]}
  if [[ $needed -gt 0 ]]; then
    tests=$(cat -- "${files[@]}" | grep -cE '^[[:space:]]*test(\.[a-z]+)?\(' || true)
    by_tests=$(((tests + tests_per_part - 1) / tests_per_part))
    [[ $by_tests -le $needed ]] || needed=$by_tests
    [[ $needed -le $max_parts ]] || needed=$max_parts
  fi
  echo "$needed"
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
times=$((repeats / parts))
[[ $part -gt $((repeats % parts)) ]] || times=$((times + 1))
echo "Part $part of $parts: each test runs $times of $repeats times"
git worktree add --quiet --detach /tmp/base origin/master
mkdir -p /tmp/start-times
git worktree add --quiet --detach /tmp/two HEAD
sed -i 's#^  dropBrokenPath();#&\n  void queryClient.prefetchQuery({ ...meQuery, staleTime: 5000 });#; s#^import { watchActivity }#import { meQuery } from "./startQueries";\n&#' /tmp/two/ui/src/app/main.tsx
grep -n meQuery /tmp/two/ui/src/app/main.tsx
for each in "before /tmp/base" "one $PWD" "two /tmp/two"; do
  (cd "${each#* }/ui" && npm ci --ignore-scripts --no-audit --no-fund >/dev/null && npx vite build --outDir "/tmp/start-times/${each%% *}" --emptyOutDir >/dev/null)
done
patterns=(start/startTimes)
times=1
max_seconds=700
end=$((SECONDS + max_seconds))
red=0
# Tests that change a global setting run alone, after the others.
for project in repeat repeat-serial; do
  left=$((end - SECONDS))
  [[ $left -gt 0 ]] || fail "$times runs need more than $max_seconds seconds on this machine. Make the tests faster or the change smaller"
  ci/browser-tests.sh "$ca" --config playwright.repeat.config.ts --project "$project" \
    --workers 1 --repeat-each "$times" --reporter list --global-timeout "${left}000" --pass-with-no-tests "${patterns[@]}" || red=1
done
[[ $red -eq 0 ]] || echo "A new or changed browser test is unstable, broken or too slow (part 11, section 7.7)"
exit "$red"

#!/usr/bin/env bash
# Tests ci/timed.sh with small commands. Needs only bash. Then each planted fault in a copy of the
# script must turn the named case red.
# shellcheck disable=SC2016 # Texts for bash and sed.
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
timed=${TIMED:-$(dirname "$self")/timed.sh}
unset GITHUB_STEP_SUMMARY # the one of the job
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cases=0
red=0
# Most tries of a wait, 10 in a second. A planted fault can use all of them, so it gets less.
export TRIES=600
if [[ -n ${TIMED:-} ]]; then TRIES=100; fi

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

run() { # word for timed.sh... Leaves the files "log" and "summary". Prints the exit code
  local code=0
  : >"$work/summary"
  GITHUB_STEP_SUMMARY=$work/summary "$timed" "$@" >"$work/log" 2>&1 || code=$?
  echo "exit $code"
}
lines() { sed -E 's/[0-9]+ s/0 s/' "$1" | paste -sd '|' -; }
# Without the seconds, else a slow machine changes the order.
sorted_summary() { sed -E 's/[0-9]+ s/0 s/' "$work/summary" | LC_ALL=C sort | paste -sd '|' -; }

test_checks() {
  same "one green check" "exit 0" "$(run TEST-a echo TEST-text)"
  same "one check: its log and its time" "TEST-text|ok   0 s: TEST-a" "$(lines "$work/log")"
  same "one check: the summary" "- ok   0 s: TEST-a" "$(lines "$work/summary")"
  same "one red check" "exit 1" "$(run TEST-a false)"
  same "one red check: the summary" "- RED  0 s: TEST-a" "$(lines "$work/summary")"

  # Each one waits for the file of the other. One after the other, both would be red.
  local meet='touch "$1/$2"; for ((i = 0; i < TRIES; i++)); do [[ ! -e $1/$3 ]] || exit 0; sleep 0.1; done; exit 1'
  same "two checks run at the same time" "exit 0" \
    "$(run TEST-a bash -c "$meet" - "$work" a b -- TEST-b bash -c "$meet" - "$work" b a)"
  same "a red check among green ones" "exit 1" "$(run TEST-a true -- TEST-b false -- TEST-c true)"
  same "each check has its line" "- RED  0 s: TEST-b|- ok   0 s: TEST-a|- ok   0 s: TEST-c" \
    "$(sorted_summary)"

  same "a red check has its line while another one runs" "- RED  0 s: TEST-a|- ok   0 s: TEST-b" \
    "$(run TEST-a false -- TEST-b bash -c 'for ((i = 0; i < TRIES; i++)); do ! grep -q TEST-a "$1/summary" || exit 0; sleep 0.1; done; exit 1' - "$work" >/dev/null && sorted_summary)"

  # TEST-b goes on only when timed.sh wrote the line of TEST-a. So the order never depends on a time.
  local late='for ((i = 0; i < TRIES; i++)); do ! grep -q TEST-a "$1/summary" || break; sleep 0.1; done; '
  same "a check runs on after a red one" "exit 1" "$(run TEST-a false -- TEST-b bash -c "$late"'touch "$1/late"' - "$work")"
  # Only the line shows that timed.sh waited. The file can also come after its end.
  same "the late check did its work" "yes - ok   0 s: TEST-b" \
    "$([[ -e $work/late ]] && echo yes) $(lines "$work/summary" | tr '|' '\n' | grep TEST-b)"
  run TEST-a echo TEST-one -- TEST-b bash -c "$late"'echo TEST-two >&2; exit 3' - "$work" >/dev/null
  same "each log is shown as a whole" \
    "::group::TEST-a|TEST-one|::endgroup::|ok   0 s: TEST-a|::group::TEST-b|TEST-two|::endgroup::|RED  0 s: TEST-b" \
    "$(lines "$work/log")"
}

test_stop() {
  local pid tries=0
  "$timed" TEST-a true -- TEST-slow bash -c 'echo TEST-half; touch "$1/started"; exec sleep 60' - "$work" >"$work/log" 2>&1 &
  pid=$!
  # TEST-a must have ended too, else its name is also in the list.
  until { [[ -e $work/started ]] && grep -q "TEST-a$" "$work/log"; } || [[ $tries -eq $TRIES ]]; do
    sleep 0.1
    tries=$((tries + 1))
  done
  kill "$pid"
  wait "$pid" || true
  same "a stop shows the log of an open check" "stopped: TEST-slow|TEST-half" \
    "$(grep -A 1 '^stopped' "$work/log" | paste -sd '|' -)"
}

test_words() {
  same "nothing to do" "exit 2" "$(run)"
  same "a title without a command" "exit 2" "$(run TEST-a)"
  same "no check after the last sign" "exit 2" "$(run TEST-a true --)"
  same "a second title without a command" "exit 2" "$(run TEST-a touch "$work/early" -- TEST-b)"
  same "wrong words start nothing" no "$([[ -e $work/early ]] || echo no)"
}

test_sum() {
  local now
  now=$(date +%s)
  same "the sum" "exit 0" "$(run --sum $((now - 60)) 9)"
  same "the sum: no warning" "1 min 0 s for all" "$(lines "$work/log")"
  same "near the limit stops nothing" "exit 0" "$(run --sum $((now - 500)) 9)"
  same "near the limit has its own warning" 1 "$(grep -c '^::warning .*near its limit' "$work/log" || true)"
  same "a long time stops nothing" "exit 0" "$(run --sum $((now - 600)) 9)"
  same "a long time has a warning" 1 "$(grep -c '^::warning .*needed more than 9 minutes' "$work/log" || true)"
  same "a sum without a start" "exit 2" "$(run --sum "" 9)"
}

plant() { # title of the case that must turn red, sed command
  local out code=0
  mkdir -p "$work/copy"
  sed "$2" "$timed" >"$work/copy/timed.sh"
  chmod +x "$work/copy/timed.sh"
  if cmp -s "$timed" "$work/copy/timed.sh"; then
    same "planted fault: $1" "a change" "the sed command changed nothing"
    return
  fi
  out=$(TIMED=$work/copy/timed.sh "$self" 2>&1) || code=$?
  same "planted fault: $1" "exit 1, found" "exit $code, $(grep -qxF "FAIL $1" <<<"$out" && echo found)"
}

test_checks
test_stop
test_words
test_sum
if [[ -z ${TIMED:-} ]]; then
  plant "one red check" 's/^    red=1$/    true/'
  plant "a red check among green ones" 's/|| code=$?$/|| true/'
  plant "two checks run at the same time" 's|</dev/null &$|</dev/null \& wait $! \|\| true|'
  plant "a red check has its line while another one runs" 's/^while \[\[ ${#running.*/wait "${!running[@]}" || true\n&/'
  plant "the late check did its work" 's/^    result "$n" "$code"$/&; exit "$red"/'
  plant "a stop shows the log of an open check" '/^    tail /d'
  plant "wrong words start nothing" 's/-ge 2 ]] || usage/-ge 1 ]] || usage/'
  plant "near the limit has its own warning" 's/-gt $(($3 \* 54))/-gt 9999/'
  plant "a long time has a warning" 's/-gt $(($3 \* 60))/-gt 9999/'
fi
echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]

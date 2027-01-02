#!/usr/bin/env bash
# Runs one or more checks at the same time and writes the time of each one (part 11, section 4.3).
#
#   ci/timed.sh "<title>" <command> [word]... [-- "<title>" <command> [word]...]...
#   ci/timed.sh --sum <start in seconds since 1970> <minutes>
#
# One check writes to the log at once. Of more checks, each log is shown as a whole when its check ends.
# All of them run to their end, also after a red one. Checks at the same time need own ports, folders
# and names of containers.
# In GitHub Actions the times are also in the summary of the job. --sum writes the time since the start
# and a warning when it is above the minutes or above 90 % of them.
# Exit code 0: all are green. 1: one is red. 2: wrong arguments.
set -euo pipefail

usage() {
  echo "timed: $1, see the head of this file" >&2
  exit 2
}

summary() { # text
  echo "$1"
  if [[ -n ${GITHUB_STEP_SUMMARY:-} ]]; then echo "- $1" >>"$GITHUB_STEP_SUMMARY"; fi
}

if [[ ${1:-} == --sum ]]; then
  [[ $# -eq 3 && $2 =~ ^[1-9][0-9]*$ && $3 =~ ^[1-9][0-9]*$ ]] || usage "--sum needs a start and minutes"
  seconds=$(($(date +%s) - $2))
  summary "$((seconds / 60)) min $((seconds % 60)) s for all"
  if [[ $seconds -gt $(($3 * 60)) ]]; then
    echo "::warning title=Time::This job needed more than $3 minutes"
  elif [[ $seconds -gt $(($3 * 54)) ]]; then
    echo "::warning title=Time::This job is near its limit: more than 90 % of $3 minutes"
  fi
  exit 0
fi

# Check number n has the words from first[n], and count[n] of them.
words=("$@")
first=(0)
count=(0)
for ((i = 0; i < $#; i++)); do
  if [[ ${words[i]} == -- ]]; then
    first+=($((i + 1)))
    count+=(0)
  else
    count[-1]=$((count[-1] + 1))
  fi
done
for number in "${count[@]}"; do
  [[ $number -ge 2 ]] || usage "a check needs a title and a command"
done

result() { # number of the check, exit code
  local title=${words[first[$1]]} seconds=$(($(date +%s) - start))
  if [[ $2 -eq 0 ]]; then
    summary "ok   $seconds s: $title"
  else
    summary "RED  $seconds s: $title"
    red=1
  fi
}

red=0
start=$(date +%s)
if [[ ${#first[@]} -eq 1 ]]; then
  code=0
  "${words[@]:1}" || code=$?
  result 0 "$code"
  exit "$red"
fi

work=$(mktemp -d)
declare -A running=()
# A stop from outside, for example at the time limit of the job: show how far each check came.
# shellcheck disable=SC2329 # The trap below calls it.
stop() {
  local n pid
  for pid in "${!running[@]}"; do
    n=${running[$pid]}
    echo "stopped: ${words[first[n]]}"
    tail -n 20 "$work/$n"
    kill "$pid" 2>/dev/null || true
  done
  exit 1
}
trap stop INT TERM
trap 'rm -rf "$work"' EXIT

for n in "${!first[@]}"; do
  "${words[@]:first[n]+1:count[n]-1}" >"$work/$n" 2>&1 </dev/null &
  running[$!]=$n
done
# Not "wait -n": bash can miss a check that ends just when this call starts, and then it shows the check
# only when the next one ends. bash keeps the exit code of each check for a "wait" with its number.
while [[ ${#running[@]} -gt 0 ]]; do
  sleep 0.1
  for pid in "${!running[@]}"; do
    if kill -0 "$pid" 2>/dev/null; then continue; fi
    code=0
    wait "$pid" || code=$?
    n=${running[$pid]}
    unset "running[$pid]"
    echo "::group::${words[first[n]]}"
    cat "$work/$n"
    echo "::endgroup::"
    result "$n" "$code"
  done
done
exit "$red"

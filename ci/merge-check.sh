#!/usr/bin/env bash
# Reads the results of the required checks of one commit (part 11, sections 4.4 and 12).
#
#   ci/merge-check.sh [--wait <minutes>] <commit>    a commit on master, for a candidate
#   ci/merge-check.sh --pull-request <commit>        the last commit of a pull request, before a
#                                                    merge, when GitHub does not enforce the checks
#
#   ci/merge-check.sh --only <check> ...            one check of the list, as in "images gate"
#
# The checks are in ci/required-checks. ci/trusted-runs.sh decides which run counts; the newest one
# decides about the result. A pull request brings its own checks, so a person reads its changes in
# .github, ci and arch first (part 11, section 5).
# --wait: a check that is missing or has no end yet may still come, max this time. A red one ends the
# wait at once. Needs gh, jq and bash.
# Exit code 0: each check is green. 1: one is red or missing. 2: the results cannot be read.
set -euo pipefail

repository=artyomsv/scrivener
pause=30 # seconds (T)
here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
unset GH_DEBUG # it would print the requests

fail() {
  echo "merge-check: $1" >&2
  exit 2
}

minutes=0
only=""
place=master
while [[ ${1:-} == --* ]]; do
  case $1 in
    --wait)
      [[ ${2:-} =~ ^[1-9][0-9]?$ ]] || fail "--wait needs 1 to 99 minutes"
      minutes=$2
      shift
      ;;
    --pull-request) place=pull-request ;;
    --only)
      only=${2:-}
      [[ -n $only ]] || fail "--only needs the name of a check"
      shift
      ;;
    *) fail "unknown option" ;;
  esac
  shift
done
[[ $# -eq 1 && $1 =~ ^[0-9a-f]{64}$ ]] || fail "give one full commit ID with 64 characters"
commit=$1

# One line "<check>|<workflow>" for each check that this commit needs.
rows=$(
  sed -e 's/\r$//' -e '/^#/d' -e '/^ *$/d' -e 's/ *| */|/g' "$here/required-checks" |
    while IFS='|' read -r check workflow on_master _; do
      if [[ -n $only ]]; then
        [[ $check == "$only" ]] || continue
      elif [[ $place == master ]]; then
        [[ $on_master == master ]] || continue
      else
        # A check whose workflow does not exist yet. ci/private-mode-check.sh names it.
        [[ -f $here/../.github/workflows/$workflow ]] || continue
      fi
      echo "$check|$workflow"
    done
)
[[ -n $rows ]] || fail "no required check found"

# Prints the result of one check: "green <run>", "red <reason>" or "open <reason>".
result_of() { # check, workflow
  local options=(--all-results) runs result="" run="" ends
  [[ $place == master ]] || options+=(--pull-request)
  runs=$("$here/trusted-runs.sh" "${options[@]}" "$2" <"$work/runs" 2>/dev/null) || return 2
  # The run of a start by hand does not name its commit.
  read -r result run _ < <(awk -v commit="$commit" \
    '$5 == commit && $4 != "workflow_dispatch" && !found++' <<<"$runs") || true
  case $result in
    "") echo "open no run of $2 that counts" ;;
    waiting) echo "open run $run has no end yet" ;;
    success)
      gh api --paginate "repos/$repository/actions/runs/$run/jobs?per_page=100" >"$work/jobs" 2>/dev/null ||
        return 2
      ends=$(jq --slurp --raw-output --arg check "$1" \
        '[.[].jobs[] | select(.name == $check) | .conclusion == "success"] | "\(length) \(all)"' "$work/jobs" |
        tr -d '\r') || return 2
      if [[ $ends == "1 true" ]]; then
        echo "green run $run"
      else
        echo "red run $run has no green job with this name"
      fi
      ;;
    *) echo "red run $run ended with $result" ;;
  esac
}

# Writes the report. Exit code 0, 1 and 2 as above, 3: nothing is red, but something is still open.
look() {
  local check workflow answer code=0
  : >"$work/report"
  gh api --paginate "repos/$repository/actions/runs?head_sha=$commit&per_page=100" >"$work/runs" 2>/dev/null ||
    return 2
  while IFS='|' read -r check workflow; do
    answer=$(result_of "$check" "$workflow") || return 2
    case $answer in
      green*) echo "ok   $check: ${answer#* }" ;;
      open*)
        echo "RED  $check: ${answer#* }"
        [[ $code -eq 1 ]] || code=3
        ;;
      *)
        echo "RED  $check: ${answer#* }"
        code=1
        ;;
    esac >>"$work/report"
  done <<<"$rows"
  return "$code"
}

tries=$((minutes * 60 / pause + 1))
for ((try = 1; try <= tries; try++)); do
  [[ $try -eq 1 ]] || sleep "$pause"
  code=0
  look || code=$?
  # Only an open check and a call that failed can change by waiting.
  [[ $code -ge 2 ]] || break
done
[[ $code -ne 2 ]] || fail "cannot read the results from GitHub"
cat "$work/report"
[[ $code -eq 0 ]]

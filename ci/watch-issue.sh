#!/usr/bin/env bash
# Writes the faults that ci/watch.sh found into one issue (part 11, section 4.7).
#
#   ci/watch-issue.sh <file with one fault per line> [<file with one green workflow per line>]
#
# A fault `<name>` is red in ... of the issue and a line `<name>` is green in ... of the second file give
# the comment "Green again".
#
# The first fault opens the issue. Each later day writes the new state and the day into the same
# issue, and a comment when the faults changed. Without a fault the issue says so, and a person closes
# it. After that a new fault opens a new one.
# Needs GH_TOKEN with the right issues: write. Exit code 0: done. 2: not done.
set -euo pipefail

repository=artyomsv/scrivener
title="Pipeline watch"
# A stranger can open an issue with the same title, but not as this user.
author="github-actions[bot]"

fail() {
  echo "watch-issue: $1" >&2
  exit 2
}

green=${2:-/dev/null}
[[ ($# -eq 1 || $# -eq 2 && -f $2) && -f $1 ]] ||
  fail "usage: $0 <file with one fault per line> [<file with one green workflow per line>]"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# A second wall behind ci/watch.sh: a line with any other character never reaches an issue.
if grep -qvE '^[A-Za-z0-9 .,:()_/~@`-]{1,500}$' "$1" "$green"; then fail "a line holds a character that is not permitted"; fi
sed 's/^/- /' "$1" >"$work/points"

send() { # method, address, name of the value and value...
  local method=$1 address=$2
  shift 2
  jq --null-input '$ARGS.named' "$@" >"$work/body"
  gh api --method "$method" "repos/$repository/$address" --input "$work/body" >/dev/null || fail "GitHub refused the text"
}

gh api --paginate "repos/$repository/issues?state=open&per_page=100" >"$work/issues" || fail "cannot read the issues"
issue=$(
  jq --slurp --compact-output --arg title "$title" --arg author "$author" '
    [.[][] | select(.pull_request == null and .title == $title and .user.login == $author)]
    | min_by(.number) // empty | {number, points: [.body // "" | split("\n")[] | rtrimstr("\r") | select(startswith("- "))]}
  ' "$work/issues"
) || fail "cannot read the issues"

today=$(date --utc +%F)
points=$(<"$work/points")
if [[ -n $points ]]; then
  state=$points
else
  state="No fault is left. A person closes this issue."
fi
# shellcheck disable=SC2016 # The marks are Markdown.
text=$(printf '`watch.yml` looks at the other workflows each day (part 11, section 4.7). Last look: %s.\n\n%s\n' "$today" "$state")

if [[ -z $issue ]]; then
  if [[ -z $points ]]; then
    echo "watch-issue: no fault and no open issue"
    exit
  fi
  send POST issues --arg title "$title" --arg body "$text"
  echo "watch-issue: opened an issue"
  exit
fi

number=$(jq '.number | numbers' <<<"$issue")
before=$(jq --raw-output '.points[]' <<<"$issue")
[[ $number =~ ^[0-9]+$ ]] || fail "cannot read the number of the issue"
if [[ -z $points && -z $before ]]; then
  echo "watch-issue: no fault, and the open issue already says so"
  exit
fi
# GitHub sends a mail for a comment, but not for a changed text. The text comes last: when it is not
# written, the next day sees the same difference again.
if [[ $points != "$before" ]]; then
  again=""
  while IFS= read -r line; do
    if grep -qF -- "- ${line%% is green in *} is red in " <<<"$before"; then again+=$'\n'"- $line"; fi
  done <"$green"
  if [[ -n $again ]]; then state+=$'\n\nGreen again:\n'$again; fi
  send POST "issues/$number/comments" --arg body "$state"
fi
send PATCH "issues/$number" --arg body "$text"
echo "watch-issue: updated issue $number"

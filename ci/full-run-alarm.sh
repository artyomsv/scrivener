#!/usr/bin/env bash
# Writes a red full run into one issue, "Full run is red" (part 11, section 4.6).
#
#   RUN=<run> ATTEMPT=<attempt> TYPED=<typed commit or nothing> FULL_RUN=<JSON> \
#     ci/full-run-alarm.sh <<<"$NEEDS"
#
# NEEDS is ${{ toJSON(needs) }} with the jobs "commit" and "result". FULL_RUN is commit, run, attempt and
# areas of full-run.json, or empty when there is none.
#
# The first red run opens the issue. Each later one updates it and adds a comment. The first green run
# after it adds the comment "Green again", and a person closes the issue. These runs write nothing:
#
#   - a green run of a typed commit: it says nothing about the newest commit
#   - a run that found no commit for a typed text: that is a wrong text, not a red area
#   - a run that is older than the newest one in a red issue, for example one that was started again
#
# Needs GH_TOKEN with the right issues: write. Exit code 0: done. 2: not done, so the run is red.
# shellcheck disable=SC2016 # The marks are Markdown.
set -euo pipefail

repository=artyomsv/scrivener
title="Full run is red"
# A stranger can open an issue with the same title, but not as this user.
author="github-actions[bot]"
# The areas of nightly.yml. ci/test-full-run-alarm.sh compares them with the job "result".
known='["browser-full", "stack-full", "image-rescan", "signatures"]'

fail() {
  echo "full-run-alarm: $1" >&2
  exit 2
}
quiet() {
  echo "full-run-alarm: $1"
  exit
}

[[ $# -eq 0 ]] || fail "usage: $0 <<<\"\$NEEDS\""
[[ ${RUN:-} =~ ^[0-9]{1,18}$ && ${ATTEMPT:-} =~ ^[0-9]{1,6}$ ]] || fail "RUN or ATTEMPT is no number"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# Nothing goes into the issue before its form is checked. One line "<name> <result>" for each red area.
# Without a red area the job "result" itself can be red, for example when it cannot keep its file.
jq --slurp --raw-output --argjson known "$known" --argjson run "$RUN" --arg text "${FULL_RUN:-}" '
  def word: if IN("success", "failure", "cancelled", "skipped") then . else error("no result") end;
  (if length == 1 then .[0] else error("no job results") end)
  | (.commit.result | word) as $commit | (.result.result | word) as $result
  | (if $text == "" then null else ($text | fromjson) end) as $full
  | if $full == null then {}
    elif $full.run != $run then error("another run")
    elif ($full.commit | type != "string" or (test("^[0-9a-f]{64}$") | not)) then error("no commit")
    elif ($full.areas | type != "object" or length == 0) then error("no area")
    elif ($full.areas | keys - $known) != [] then error("an unknown area")
    else $full.areas | map_values(word) end
  | [({commit: $commit} + . | to_entries[] | select(.value != "success"))]
  | if . == [] and ($result != "success" or $full == null)
    then [{key: "result", value: (if $result == "success" then "missing" else $result end)}] else . end
  | "commit \($full.commit // "")", (.[] | "red \(.key) \(.value)")
' >"$work/result" 2>/dev/null || fail "cannot read the results"
commit=$(sed -n 's/^commit //p' "$work/result" | tr -d '\r')
areas=$(sed -nE 's/^red ([a-z-]+) ([a-z]+)\r?$/- `\1`: \2/p' "$work/result")

if [[ -n ${TYPED:-} ]]; then
  [[ -n $areas ]] || quiet "a typed commit is green, so nothing changes"
  ! grep -q '^- `commit`:' <<<"$areas" || quiet "no commit for the typed text"
fi

send() { # method, address, name of the value and value...
  local method=$1 address=$2
  shift 2
  jq --null-input '$ARGS.named' "$@" >"$work/body"
  gh api --method "$method" "repos/$repository/$address" --input "$work/body" >/dev/null || fail "GitHub refused the text"
}
link() { # run, attempt, commit or nothing
  printf '[run %s](https://github.com/%s/actions/runs/%s), attempt %s, ' "$1" "$repository" "$1" "$2"
  if [[ -n $3 ]]; then printf 'commit `%s`' "$3"; else printf 'no commit'; fi
}

gh api --paginate "repos/$repository/issues?state=open&per_page=100" >"$work/issues" || fail "cannot read the issues"
number=$(
  jq --slurp --raw-output --arg title "$title" --arg author "$author" '
    [.[][] | select(.pull_request == null and .title == $title and .user.login == $author)]
    | min_by(.number) // empty | .number | numbers
  ' "$work/issues" | tr -d '\r'
) || fail "cannot read the issues"
[[ $number =~ ^[0-9]*$ ]] || fail "cannot read the number of the issue"

# What the issue says now. Only a line in our own form counts, so a changed text gives nothing here.
before=""
if [[ -n $number ]]; then
  before=$(jq --slurp --raw-output --argjson number "$number" \
    '.[][] | select(.number == $number) | .body // ""' "$work/issues" | tr -d '\r') || fail "cannot read the issue"
fi
form='\[run ([0-9]{1,18})\]\([^() ]*\), attempt ([0-9]{1,6}), (no commit|commit `([0-9a-f]{64})`)$'
read_line() { # name of the line. Prints run, attempt and commit
  sed -nE "s/^- $1: $form/\\1 \\2 \\4/p" <<<"$before" | head -n 1
}
read -r first_run first_attempt first_commit <<<"$(read_line "First red run")" || true
read -r last_run last_attempt _ <<<"$(read_line "Newest run")" || true
was_green=no
if grep -qxF -- "- State: green" <<<"$before"; then was_green=yes; fi

if [[ -z $areas && (-z $number || $was_green == yes) ]]; then quiet "green, and nothing was red"; fi
if [[ -n $last_run ]]; then
  if [[ $RUN == "$last_run" && $ATTEMPT == "$last_attempt" ]]; then quiet "the issue already has this run"; fi
  if [[ $was_green == no && $RUN -lt $last_run ]]; then quiet "the issue already has a newer run"; fi
fi

this=$(link "$RUN" "$ATTEMPT" "$commit")
if [[ -z $first_run || $was_green == yes ]]; then
  first=$this
else
  first=$(link "$first_run" "$first_attempt" "${first_commit:-}")
fi
if [[ -n $areas ]]; then
  state=red
  message=$(printf 'The full run is red: %s.\n\n%s' "$this" "$areas")
  rest=$(printf 'Red areas:\n\n%s\n\nA red run has an owner on the same day. It blocks the release of this commit.' "$areas")
else
  state=green
  message="Green again: $this. A person closes this issue."
  rest="No area is red. A person closes this issue."
fi
text=$(printf '`nightly.yml` is the full run (part 11, section 4.6).\n\n- State: %s\n- First red run: %s\n- Newest run: %s\n\n%s\n' \
  "$state" "$first" "$this" "$rest")

if [[ -z $number ]]; then
  send POST issues --arg title "$title" --arg body "$text"
  quiet "opened an issue"
fi
# GitHub sends a mail for a comment, but not for a changed text. The text comes last: when it is not
# written, the job can start again and nothing is lost.
send POST "issues/$number/comments" --arg body "$message"
send PATCH "issues/$number" --arg body "$text"
echo "full-run-alarm: updated issue $number"

#!/usr/bin/env bash
# Prints which jobs and steps have work: one line "name=true" or "name=false" for each name in
# ci/changes.paths. In doubt everything is on. Messages go to stderr.
#
#   ci/changes.sh pull_request <base> <head>   files that the branch changed since it left <base>
#   ci/changes.sh push <before> <after>        files that differ between the two commits
#   ci/changes.sh files <pull_request|push>    list from standard input, one path per line
#   ci/changes.sh schedule <any> <any>         everything
#   ci/changes.sh workflow_dispatch <any> <any>  everything
#   ci/changes.sh all                          everything
#
# In a workflow, append the output to $GITHUB_OUTPUT and declare each name as an output of the job
# "changes". ci/gate.sh reads these outputs.
# shellcheck disable=SC2086 # Lists of names are split on purpose, and set -f is on.
set -euo pipefail
set -f # "*" in the table is a pattern for paths, never for files in this folder

table=$(dirname "$0")/changes.paths

fail() {
  echo "changes: $1" >&2
  exit 2
}

all_names=""
kinds=()
patterns=()
wanted=()
while read -r kind first rest; do
  case $kind in
    "" | "#"*) ;;
    names)
      [[ -n $first ]] || fail "a 'names' row in $table has no name"
      all_names+="$first $rest "
      ;;
    place | extra)
      # Without this line a forgotten name means "no work", and nobody sees it.
      [[ -n $rest ]] || fail "the row '$kind $first' in $table has no names"
      kinds+=("$kind")
      patterns+=("$first")
      wanted+=("$rest")
      ;;
    *) fail "unknown row '$kind' in $table" ;;
  esac
done <"$table"
[[ -n $all_names && ${#kinds[@]} -gt 0 ]] || fail "$table is empty"

on=" "
switch_on() {
  local name
  for name in "$@"; do
    case $name in
      -) ;;
      all) switch_on $all_names ;;
      *)
        [[ " $all_names" == *" $name "* ]] || fail "name '$name' is not in a 'names' row"
        [[ $on == *" $name "* ]] || on+="$name "
        ;;
    esac
  done
}

everything() {
  echo "changes: everything is on: $1" >&2
  switch_on all
}

matches() {
  local path=$1 pattern=$2
  case $pattern in
    "**/"*) [[ ${path##*/} == "${pattern#"**/"}" ]] ;;
    */) [[ $path == "$pattern"* ]] ;;
    *)
      # The right side is a pattern on purpose. Equal numbers of "/" keep "*" inside one folder.
      # shellcheck disable=SC2053
      [[ $path == $pattern && ${path//[!\/]/} == "${pattern//[!\/]/}" ]]
      ;;
  esac
}

read_paths() {
  local path row known
  while IFS= read -r path; do
    [[ -n $path ]] || continue
    known=no
    for row in "${!kinds[@]}"; do
      matches "$path" "${patterns[row]}" || continue
      [[ ${kinds[row]} == extra ]] || known=yes
      switch_on ${wanted[row]}
    done
    [[ $known == yes ]] || everything "unknown path $path"
  done <<<"$1"
}

event=${1:-}
paths=""
case "$event/$#" in
  all/1) everything "asked for" ;;
  schedule/3) everything "a run by the clock" ;;
  workflow_dispatch/3) everything "a start by hand" ;;
  files/2)
    event=$2
    [[ $event == pull_request || $event == push ]] || fail "unknown event '$event'"
    paths=$(cat)
    ;;
  pull_request/3 | push/3)
    head=$(git rev-parse --verify --quiet --end-of-options "$3^{commit}") || fail "no commit '$3'"
    if [[ $2 =~ ^0+$ ]]; then
      everything "there is no commit before"
    elif ! base=$(git rev-parse --verify --quiet --end-of-options "$2^{commit}"); then
      everything "commit '$2' is not in this folder"
    else
      range="$base..$head"
      [[ $event == push ]] || range="$base...$head"
      # A rename counts for the old and the new path. Git puts a name with a control character in
      # quotes; it is then an unknown path.
      paths=$(git -c core.quotePath=false diff --name-only --no-renames "$range" --)
    fi
    ;;
  *) fail "wrong arguments, see the head of this file" ;;
esac

if [[ -n $paths ]]; then
  read_paths "$paths"
elif [[ $on == " " ]]; then
  everything "the list of files is empty"
fi

# security.yml runs every scan on master for a commit with an image input.
if [[ $event == push && $on == *" images "* ]]; then
  switch_on semgrep dependency-scan licence-check private-mode-check
fi

for name in $all_names; do
  if [[ $on == *" $name "* ]]; then echo "$name=true"; else echo "$name=false"; fi
done

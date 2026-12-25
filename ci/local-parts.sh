#!/usr/bin/env bash
# Starts the tests of one part of the job local-init, or checks that no part and no script is lost.
#
#   ci/local-parts.sh run <part>   starts each script of the part, also after a red one, and prints its
#                                  time and the number of its cases
#   ci/local-parts.sh check        compares ci/local-parts.list with the job in ci.yml, the scripts and
#                                  ci/changes.paths
#
# Exit code 0: good. 1: a script is red, or a part or script is missing. 2: wrong use, or a file cannot be read.
set -euo pipefail
cd "$(dirname "$0")/.."

list=ci/local-parts.list
workflow=.github/workflows/ci.yml
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fail() {
  echo "local-parts: $1" >&2
  exit 2
}

# A script ends with "<number> cases, 0 red". Without this line it is red: nobody knows what it did.
run_one() { # script, word...
  local start=$SECONDS code=0 count
  echo "== ci/$*"
  "ci/$1" "${@:2}" 2>&1 | tee "$work/out" || code=1
  count=$(tail -n 1 "$work/out" | tr -d '\r' | sed -nE 's/^([1-9][0-9]*) cases, 0 red$/\1/p')
  if [[ $code -ne 0 || -z $count ]]; then
    echo "RED  ci/$*: $((SECONDS - start)) s" >>"$work/result"
  else
    echo "ok   ci/$*: $((SECONDS - start)) s, $count cases" >>"$work/result"
  fi
}

run_part() { # part
  local part words row
  : >"$work/result"
  while read -r row; do
    read -r part words <<<"$row"
    [[ $part == "$1" ]] || continue
    # shellcheck disable=SC2086 # The words of the row are the arguments.
    run_one $words </dev/null
  done <"$work/rows"
  [[ -s $work/result ]] || fail "the part has no row"
  echo "== part $1"
  cat "$work/result"
  if grep -q '^RED' "$work/result"; then exit 1; fi
}

red() {
  echo "RED  $1"
  code=1
}

check() {
  local yq parts jobs file name code=0
  yq=$(ci/load-tool.sh yq) || fail "no yq"
  parts=$(awk '{ print $1 }' "$work/rows" | LC_ALL=C sort -u)
  # shellcheck disable=SC2016 # The text is for yq.
  jobs=$("$yq" '.jobs["local-init"].strategy.matrix.include[].part' "$workflow" | tr -d '\r' | LC_ALL=C sort) ||
    fail "cannot read $workflow"
  [[ -n $jobs ]] || fail "the job local-init has no part"
  if [[ $parts != "$jobs" ]]; then red "the parts of the list ($(xargs <<<"$parts")) are not those of the job ($(xargs <<<"$jobs"))"; fi
  if [[ -n $(LC_ALL=C sort "$work/rows" | uniq -d) ]]; then red "a row is there twice"; fi
  awk '{ print "ci/" $2 }' "$work/rows" | LC_ALL=C sort -u >"$work/files"
  while read -r file; do
    if [[ ! -x $file ]]; then
      red "$file is no script that can start"
      continue
    fi
    # The files with cases that it reads: . "$root/ci/<name>-cases.sh"
    # shellcheck disable=SC2016 # The text $root stands in the script.
    sed -nE 's|^\. "\$root/(ci/[a-z0-9-]+\.sh)"$|\1|p' "$file" >>"$work/read"
  done <"$work/files"
  cat "$work/files" "$work/read" | LC_ALL=C sort -u >"$work/all"
  while read -r file; do
    if ! awk -v file="$file" '$1 == "extra" && $2 == file { for (i = 3; i <= NF; i++) if ($i == "local-init") found = 1 }
      END { exit !found }' ci/changes.paths; then
      red "$file has no row with local-init in ci/changes.paths"
    fi
  done <"$work/all"
  # A file with cases that no script reads tests nothing.
  for file in ci/*-cases.sh; do
    name=${file##*/}
    if [[ -f $file ]] && ! grep -qE "^\. .*$name\"?\$" ci/*.sh; then red "no script reads $file"; fi
  done
  [[ $code -eq 0 ]] || exit 1
  echo "ok   each of the $(wc -l <<<"$parts" | tr -d ' ') parts has a job, and each script a part"
}

[[ -f $list ]] || fail "no $list"
tr -d '\r' <"$list" | sed -E '/^(#|$)/d' >"$work/rows"
[[ -s $work/rows ]] || fail "$list has no row"
if grep -qvE '^[a-z]+ +test-[a-z0-9-]+\.sh( [a-z]+)*$' "$work/rows"; then fail "a bad row in $list"; fi
: >"$work/read"

case "${1:-}/$#" in
  run/2) run_part "$2" ;;
  check/1) check ;;
  *) fail "usage: $0 run <part> | check" ;;
esac

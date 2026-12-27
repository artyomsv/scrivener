#!/usr/bin/env bash
# Tests ci/full-run-commit.sh and ci/full-run-result.sh without GitHub. Needs bash, git and jq. Then each
# planted fault in a copy of the scripts must turn the named case red.
# ci/test-browser-frame.sh tests ci/full-browser-set.sh, because this one needs a browser.
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
scripts=${SCRIPTS:-$(dirname "$self")}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cases=0
red=0

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

in_git() { git -C "$work/git" -c user.name=TEST -c user.email=TEST@invalid "$@"; }

commit() { # text. Prints the ID
  in_git commit -q --allow-empty -m "$1"
  in_git rev-parse HEAD
}

chosen() { # typed commit or nothing
  local code=0 out
  out=$(cd "$work/git" && "$scripts/full-run-commit.sh" "$@" 2>"$work/message") || code=$?
  echo "$code $out"
}

test_commit() {
  local first newest other
  git init -q --object-format=sha256 --initial-branch master "$work/git"
  first=$(commit TEST-1)
  newest=$(commit TEST-2)
  in_git update-ref refs/remotes/origin/master "$newest"
  other=$(commit TEST-3)
  same "commit: at night the newest one of master" "0 $newest" "$(chosen)"
  same "commit: an empty text is the same as none" "0 $newest" "$(chosen "")"
  same "commit: a typed one of master" "0 $first" "$(chosen "$first")"
  same "commit: one that is not on master is refused" "1 " "$(chosen "$other")"
  same "commit: one that nobody has is refused" "1 " "$(chosen "$(printf '0%.0s' {1..64})")"
  same "commit: a short one is refused" "1 " "$(chosen "${first:0:12}")"
  same "commit: a name of a branch is refused" "1 " "$(chosen origin/master)"
  same "commit: the message does not show the typed text" "1 0" \
    "$(chosen TEST-typed | xargs) $(grep -c TEST-typed "$work/message" || true)"
  git clone -q --depth 1 "file://$work/git" "$work/short" 2>/dev/null
  same "commit: a short history is no answer" 2 \
    "$(cd "$work/short" && "$scripts/full-run-commit.sh" >/dev/null 2>&1 || echo $?)"
}

written() { # JSON of the jobs, list of the unstable tests
  local code=0
  rm -f "$work/full-run.json"
  COMMIT=$(printf 'a%.0s' {1..64}) RUN=1 ATTEMPT=2 UNSTABLE=$2 \
    "$scripts/full-run-result.sh" "$work/full-run.json" <<<"$1" 2>/dev/null || code=$?
  echo "$code $(jq --compact-output '[.commit[0:2], .run, .attempt, .images, .areas, .unstable]' "$work/full-run.json" 2>/dev/null || true)"
}

test_result() {
  local jobs='{"commit": {"result": "success"}, "a": {"result": "failure"}, "b": {"result": "success"}, "c": {"result": "skipped"}}'
  local tests='[{"file":"TEST.spec.ts","title":"TEST"}]'
  same "result: a red area does not hide a green one" \
    '0 ["aa",1,2,null,{"a":"failure","b":"success","c":"skipped"},'"$tests]" "$(written "$jobs" "$tests")"
  same "result: without a list of tests it is not an empty list" \
    '0 ["aa",1,2,null,{"a":"failure","b":"success","c":"skipped"},null]' "$(written "$jobs" "")"
  same "result: another text is no list of tests" "2 " "$(written "$jobs" '{"TEST": 1}')"
  same "result: no area is no result" "2 " "$(written '{"commit": {"result": "success"}}' "[]")"
  same "result: no answer is no result" "2 " "$(written "" "[]")"
}

plant() { # title of the case that must turn red, script, sed command
  local out code=0 copy=$work/planted
  rm -rf "$copy"
  mkdir "$copy"
  cp "$scripts"/full-run-*.sh "$copy"
  sed -i "$3" "$copy/$2"
  if cmp -s "$copy/$2" "$scripts/$2"; then
    same "planted fault: $1" found "the sed command changed nothing"
    return
  fi
  out=$(SCRIPTS=$copy "$self" 2>&1) || code=$?
  same "planted fault: $1" found "$([[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out" && echo found || echo "not found, exit $code")"
}

test_commit
test_result
if [[ -z ${SCRIPTS:-} ]]; then
  plant "commit: one that is not on master is refused" full-run-commit.sh '/--is-ancestor/d'
  plant "commit: a name of a branch is refused" full-run-commit.sh '/=~/d'
  plant "commit: a short history is no answer" full-run-commit.sh '/is-shallow/d'
  plant "result: a red area does not hide a green one" full-run-result.sh 's/map_values(.result)/map_values("success")/'
  plant "result: without a list of tests it is not an empty list" full-run-result.sh 's/:-null}/:-[]}/'
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]

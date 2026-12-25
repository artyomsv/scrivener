#!/usr/bin/env bash
# Tests ci/local-parts.sh in a small folder with TEST scripts. Then each planted fault in a copy of the
# script must turn the named case red.
# shellcheck disable=SC2016 # The sed commands of the planted faults and the TEST scripts hold "$".
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
here=$(dirname "$self")
script=${SCRIPT:-$here/local-parts.sh}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
tree=$work/tree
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

test_script() { # name, line...
  local file=$tree/ci/$1
  shift
  printf '%s\n' '#!/usr/bin/env bash' "$@" >"$file"
  chmod +x "$file"
}
jobs() { # part...
  {
    printf 'jobs:\n  local-init:\n    strategy:\n      matrix:\n        include:\n'
    printf '          - part: %s\n            runner: TEST\n' "$@"
  } >"$tree/.github/workflows/ci.yml"
}
start() { # Nothing is wrong
  rm -rf "$tree"
  mkdir -p "$tree/ci" "$tree/.github/workflows"
  cp "$script" "$tree/ci/local-parts.sh"
  cp "$here/load-tool.sh" "$here/tools.lock" "$tree/ci/"
  printf '%s\n' '# TEST' '' 'one  test-a.sh' 'one  test-b.sh word' 'two  test-b.sh' >"$tree/ci/local-parts.list"
  jobs one two
  test_script test-a.sh '. "$root/ci/a-cases.sh"' 'echo "a ran"' 'echo "2 cases, 0 red"'
  test_script test-b.sh 'echo "b ran $*"' 'echo "3 cases, 0 red"'
  sed -i 's|^\. .*|root=$(dirname "$0")/..\n&|' "$tree/ci/test-a.sh"
  echo '# TEST' >"$tree/ci/a-cases.sh"
  printf 'extra ci/%s  java local-init\n' test-a.sh test-b.sh a-cases.sh >"$tree/ci/changes.paths"
}
parts() { # argument...; prints the exit code. The output is in the file "out"
  local code=0
  "$tree/ci/local-parts.sh" "$@" >"$work/out" 2>&1 || code=$?
  echo "exit $code"
}
result() { sed -E 's/: [0-9]+ s/:/' "$work/out" | grep -E '^(ok|RED) ' | xargs; }

test_run() {
  start
  same "a part starts each of its scripts" "exit 0" "$(parts run one)"
  same "the words of the row and the number of cases" "ok ci/test-a.sh:, 2 cases ok ci/test-b.sh word:, 3 cases" "$(result)"
  same "a script gets its words" "b ran word" "$(grep '^b ran' "$work/out")"
  same "another part starts only its own scripts" "exit 0 b ran" "$(parts run two) $(grep ' ran' "$work/out" | xargs)"
  test_script test-a.sh 'echo "2 cases, 1 red"' 'exit 1'
  same "a red script is red" "exit 1" "$(parts run one)"
  same "a red script does not stop the next one" "RED ci/test-a.sh: ok ci/test-b.sh word:, 3 cases" "$(result)"
  test_script test-a.sh 'exit 0'
  same "a script without cases is red" "exit 1" "$(parts run one)"
  test_script test-a.sh 'echo "0 cases, 0 red"'
  same "a script with 0 cases is red" "exit 1" "$(parts run one)"
  same "a part without a row" "exit 2" "$(parts run three)"
}

test_check() {
  start
  same "each part has a job" "exit 0" "$(parts check)"
  jobs one
  same "a part without a job" "exit 1" "$(parts check)"
  jobs one two three
  same "a job without a part" "exit 1" "$(parts check)"
  start
  chmod -x "$tree/ci/test-b.sh"
  same "a script that cannot start" "exit 1" "$(parts check)"
  start
  sed -i '/test-b/d' "$tree/ci/changes.paths"
  same "a script that no change starts" "exit 1" "$(parts check)"
  start
  sed -i '/a-cases/s/local-init/ui/' "$tree/ci/changes.paths"
  same "a file with cases that no change starts" "exit 1" "$(parts check)"
  start
  echo '# TEST' >"$tree/ci/b-cases.sh"
  same "a file with cases that no script reads" "exit 1" "$(parts check)"
  start
  echo 'two  test-b.sh' >>"$tree/ci/local-parts.list"
  same "a row that is there twice" "exit 1" "$(parts check)"
  echo 'two  TEST.sh' >"$tree/ci/local-parts.list"
  same "a bad row" "exit 2" "$(parts check)"
  echo '# TEST' >"$tree/ci/local-parts.list"
  same "a list without a row" "exit 2" "$(parts check)"
}

plant() { # title of the case that must turn red, sed command
  local copy=$work/fault.sh out code=0
  sed "$2" "$script" >"$copy"
  if cmp -s "$copy" "$script"; then
    same "planted fault: $1" "a changed script" "the sed command changed nothing"
    return
  fi
  chmod +x "$copy"
  out=$(SCRIPT=$copy "$self" 2>&1) || code=$?
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out" && grep -qxF "ok   another part starts only its own scripts" <<<"$out"; then
    same "planted fault: $1" found found
  else
    same "planted fault: $1" found "not found, exit $code"
  fi
}

test_run
test_check
if [[ -z ${SCRIPT:-} ]]; then
  plant "a red script is red" 's/ || code=1$/ || true/; s/, 0 red\$/, [0-9]+ red$/'
  plant "a red script does not stop the next one" 's/^    run_one .*/& ; ! grep -q "^RED" "$work\/result" || break/'
  plant "a script without cases is red" 's/ || -z $count//'
  plant "a script with 0 cases is red" 's/(\[1-9\]\[0-9\]\*) cases/([0-9]+) cases/'
  plant "a script gets its words" 's/ "${@:2}"//'
  plant "a part without a row" '/the part has no row/d'
  plant "a part without a job" 's/$parts != "$jobs"/$(wc -l <<<"$parts") -lt $(wc -l <<<"$jobs")/'
  plant "a job without a part" 's/$parts != "$jobs"/$(wc -l <<<"$parts") -gt $(wc -l <<<"$jobs")/'
  plant "a script that cannot start" 's/! -x $file/! -f $file/'
  plant "a script that no change starts" 's/END { exit !found }/END { exit 0 }/'
  plant "a file with cases that no change starts" 's/ >>"$work\/read"/ >\/dev\/null/'
  plant "a file with cases that no script reads" 's/if \[\[ -f $file \]\]/if false/'
  plant "a row that is there twice" 's/uniq -d/uniq -d | grep TEST || true/'
  plant "a bad row" '/a bad row in/d'
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]

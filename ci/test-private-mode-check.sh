#!/usr/bin/env bash
# Tests ci/private-mode-check.sh with small TEST- workflows. Then each planted fault in a copy of the
# rules must turn the named case red.
# shellcheck disable=SC2016 # The text "$/" and the rules of jq are no variables of the shell.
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

tree=$work/tree
write() { # path, text
  mkdir -p "$(dirname "$tree/$1")"
  printf '%s\n' "$2" >"$tree/$1"
}
start() {
  rm -rf "$tree"
  git init -q "$tree"
  # The right to start is only in Git, so the test works on each system.
  git -C "$tree" config core.fileMode false
  for name in gate TEST-a TEST-b; do write "ci/$name.sh" "#!/usr/bin/env bash"; done
  write ci/required-checks "ci gate | ci.yml | master | ci/gate.sh"
  write .github/workflows/ci.yml "$ci"
  git -C "$tree" add -A
  git -C "$tree" update-index --chmod=+x ci/gate.sh ci/TEST-a.sh ci/TEST-b.sh
}
check() { # title, exit code, text in the output
  local out code=0
  git -C "$tree" add -A
  out=$(DOCVAULT_ROOT=$tree "$scripts/private-mode-check.sh" 2>&1) || code=$?
  if grep -qF -- "$3" <<<"$out"; then out=$3; fi
  same "$1" "exit $2, $3" "exit $code, $out"
}

ci='on:
  push:
  pull_request:
jobs:
  TEST-a:
    steps:
      - uses: actions/checkout@TEST
      - uses: $/.github/actions/TEST-own
      - run: |
          TEST | ./ci/TEST-a.sh
  gate:
    name: ci gate
    needs: [TEST-a]
    steps:
      - run: ci/gate.sh <<<"$TEST"'
own='runs:
  steps:
    - uses: actions/setup-java@TEST'
row="ci gate | ci.yml | master | ci/gate.sh"

start
write .github/actions/TEST-own/action.yml "$own"
check "each job has a script" 0 "ok   ci gate: each job has its script in ci/"
write .github/workflows/ci.yml "${ci/ci\/TEST-a.sh/TEST-a.sh}"
check "a job without a script in ci/" 1 "RED  ci gate: the job TEST-a runs no script in ci/"
write .github/workflows/ci.yml "${ci/ci\/TEST-a.sh/ci/TEST-new.sh}"
check "a script that does not exist" 1 "RED  ci gate: the job TEST-a starts ci/TEST-new.sh, which is no program in Git"
write .github/workflows/ci.yml "$ci"
git -C "$tree" update-index --chmod=-x ci/TEST-a.sh
check "a script that cannot start" 1 "the job TEST-a starts ci/TEST-a.sh, which is no program in Git"
write ci/TEST-a.mjs "#!/usr/bin/env node"
write .github/workflows/ci.yml "${ci/.\/ci\/TEST-a.sh/node ci/TEST-a.mjs}"
check "a program of Node that cannot start" 1 "the job TEST-a starts ci/TEST-a.mjs, which is no program in Git"
git -C "$tree" update-index --chmod=+x ci/TEST-a.mjs
check "a job with only a program of Node" 0 "ok   ci gate: each job has its script in ci/"
write .github/workflows/ci.yml "${ci/.\/ci\/TEST-a.sh/node --test ci/TEST-a.test.mjs}"
check "a self-test alone is no script" 1 "RED  ci gate: the job TEST-a runs no script in ci/"

start
write .github/actions/TEST-own/action.yml "$own"
write .github/workflows/ci.yml "$ci"$'\n      - uses: github/codeql-action/analyze@TEST'
check "a function of GitHub beside a script" 1 \
  "RED  ci gate: the job gate uses github/codeql-action/analyze, which can be a function of GitHub"
write .github/workflows/ci.yml "$ci"
write .github/actions/TEST-own/action.yml "${own/actions\/setup-java/actions/dependency-review-action}"
check "a function of GitHub inside an own action" 1 "the job TEST-a uses actions/dependency-review-action"
write .github/actions/TEST-own/action.yml "$own"
write .github/workflows/ci.yml "${ci/TEST-own/TEST-other}"
check "an own action that does not exist" 1 "the job TEST-a uses .github/actions/TEST-other"
write .github/workflows/ci.yml "$ci"$'\n  TEST-c:\n    uses: TEST/TEST/.github/workflows/TEST.yml@TEST'
check "a job that calls another workflow" 1 "the job TEST-c calls another workflow"
write .github/workflows/ci.yml "${ci/ci\/gate.sh/ci/TEST-b.sh}"
check "the gate does not start its script" 1 "RED  ci gate: its job does not start ci/gate.sh"
write .github/workflows/ci.yml "${ci/pull_request/workflow_dispatch}"
check "a check that no pull request starts" 1 "RED  ci gate: the workflow does not start on a pull request"
write .github/workflows/ci.yml "${ci/name: ci gate/name: TEST-gate}"
check "a check that no job has" 1 "RED  ci gate: 0 jobs have this name"

write .github/workflows/ci.yml "$ci"
write .github/workflows/TEST.yml $'on: [pull_request]\njobs:\n  TEST:\n    name: TEST gate\n    steps: []'
check "a gate that is not in the list" 1 "RED  TEST gate: no row in ci/required-checks for .github/workflows/TEST.yml"
write .github/workflows/TEST.yml $'on: pull_request\njobs:\n  TEST:\n    steps: []'
check "a workflow without a gate needs no row" 0 "ok   ci gate"
rm "$tree/.github/workflows/TEST.yml"
write ci/required-checks "$row"$'\nTEST gate | TEST.yml | - | ci/gate.sh'
check "a workflow that comes later" 0 "later  TEST gate: .github/workflows/TEST.yml does not exist yet"
write ci/required-checks "ci gate | ci.yml | ci/gate.sh"
check "a row that is not complete" 2 "cannot compare"
write ci/required-checks "# TEST"
check "an empty list" 2 "cannot compare"
write ci/required-checks "$row"
write .github/workflows/ci.yml "on: [TEST"
check "a workflow that cannot be read" 2 "a workflow cannot be read"

plant() { # title of the case that must turn red, sed command for the rules
  local copy=$work/fault out code=0
  rm -rf "$copy"
  mkdir "$copy"
  cp "$scripts"/{private-mode-check.sh,private-mode.jq,load-tool.sh,tools.lock} "$copy"
  sed "$2" "$scripts/private-mode.jq" >"$copy/private-mode.jq"
  if cmp -s "$copy/private-mode.jq" "$scripts/private-mode.jq"; then
    same "planted fault: $1" "changed rules" "the sed command changed nothing"
    return
  fi
  out=$(SCRIPTS=$copy "$self" 2>&1) || code=$?
  # The second case shows that the copy still works.
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out" && grep -qxF "ok   each job has a script" <<<"$out"; then
    same "planted fault: $1" found found
  else
    same "planted fault: $1" found "not found, exit $code"
  fi
}

if [[ -z ${SCRIPTS:-} ]]; then
  plant "a job without a script in ci/" '/"runs no script in ci\/"/d'
  plant "a script that does not exist" '/which is no program in Git/d'
  plant "a program of Node that cannot start" 's/(?:sh|mjs)/sh/'
  plant "a job with only a program of Node" 's/(?:sh|mjs)/sh/'
  plant "a function of GitHub beside a script" 's/^def helpers: \[/&"github\/codeql-action\/analyze", /'
  plant "a function of GitHub inside an own action" 's/else .\[\].content.runs.steps\[\]? | foreign_actions end/else empty end/'
  plant "a job that calls another workflow" 's/select(.value.uses != null)/empty/'
  plant "the gate does not start its script" 's/index(\[$row.script\]) == null/false/'
  plant "a check that no pull request starts" 's/select(starts_on("pull_request") | not)/empty/'
  plant "a gate that is not in the list" 's/any($rows\[\]; .*) | not/false/'
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]

#!/usr/bin/env bash
# Tests ci/workflow-lint.sh in a copy of the workflows: first the clean copy, then one planted fault
# for each rule. Each fault must be named with its own text, so a missing rule turns this test red.
# shellcheck disable=SC2016 # The planted workflows hold the text of expressions.
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"
cd "$(dirname "$0")/.."

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
tree=$work/tree
planted=.github/workflows/TEST-planted.yml
action=.github/actions/TEST-planted/action.yml
id=$(printf 'a%.0s' {1..40})
checkout="actions/checkout@$id # v7.0.1"

fail() {
  cat "$work/log"
  echo "FAIL $1"
  exit 1
}

expect() { # title, exit code, texts that the output must hold...
  local title=$1 wanted=$2 code=0 text
  shift 2
  git -C "$tree" add --all --force
  "$tree/ci/workflow-lint.sh" >"$work/log" 2>&1 || code=$?
  [[ $code -eq $wanted ]] || fail "$title: exit code $code and not $wanted"
  for text in "$@"; do
    grep -qF -- "$text" "$work/log" || fail "$title: the output does not name '$text'"
  done
  echo "ok   $title"
}

workflow() { # trigger, runner, steps
  printf 'name: TEST\non: %s\npermissions:\n  contents: read\njobs:\n  TEST-a:\n' "$1"
  printf '    runs-on: %s\n    timeout-minutes: 1\n    steps:\n%s\n' "$2" "$3"
}

plant() { # path. The content comes from standard input
  mkdir -p "$(dirname "$tree/$1")"
  cat >"$tree/$1"
}

steps() { # title, steps of the planted workflow, texts...
  local title=$1
  workflow push ubuntu-24.04 "$2" | plant "$planted"
  shift 2
  expect "$title" 1 "$@"
}

runner() { # title, runner, more lines of the job
  workflow push "$2${3:+$'\n'$3}" '      - run: echo TEST' | plant "$planted"
  expect "$1" 1 "$planted: runner is not one of GitHub: "
}

trigger() { # trigger
  workflow "$1" ubuntu-24.04 '      - run: echo TEST' | plant "$planted"
  expect "the trigger $1" 1 "$planted: trigger is not permitted: "
}

test_clean() {
  mkdir "$tree"
  git ls-files -z -- .github ci | xargs -0 cp --parents -t "$tree"
  git -C "$tree" init -q -b TEST
  expect "the workflows of this repository" 0 "ok   own rules" "ok   no login to a registry" "ok   actionlint" "ok   zizmor"
  workflow push ubuntu-24.04 "      - uses: $checkout
        with:
          persist-credentials: false
      - run: echo TEST" | plant "$planted"
  expect "a clean planted workflow" 0
  workflow push '${{ matrix.TEST-os }}
    strategy:
      matrix:
        TEST-os: [ubuntu-24.04, windows-2025]' '      - run: echo TEST' | plant "$planted"
  expect "a matrix with machines of GitHub" 0
  workflow $'push\nconcurrency:\n  group: TEST\n  queue: max' ubuntu-24.04 '      - run: echo TEST' | plant "$planted"
  expect "a group with a queue" 0
  workflow $'push\nconcurrency:\n  group: TEST\n  TEST-word: max' ubuntu-24.04 '      - run: echo TEST' | plant "$planted"
  expect "another unknown word in a group" 1 'unexpected key "TEST-word"'
}

test_actions() {
  local with=$'\n        with:\n          persist-credentials: false'
  steps "a tag and no commit ID" "      - uses: actions/checkout@v7.0.1$with" \
    "$planted: action has no full commit ID: " "unpinned-uses" "RED  zizmor"
  steps "a short commit ID" "      - uses: actions/checkout@${id:0:12} # v7.0.1$with" "$planted: action has no full commit ID: "
  steps "a tag in the short form of YAML" \
    '      - { uses: actions/checkout@v7.0.1, with: { persist-credentials: false } }' "$planted: action has no full commit ID: "
  steps "a container image as an action" '      - uses: docker://debian:13' "$planted: action has no full commit ID: "
  steps "an action from the folder, which an earlier step can change" "      - uses: ./.github/actions/setup-java" \
    "$planted: action has no full commit ID: " "self-repository"
  steps "a commit ID without its version" "      - uses: actions/checkout@$id$with" "$planted: action has no version in a comment: "
  steps "a checkout that keeps the token" "      - uses: $checkout" "$planted: checkout without persist-credentials: false: "
  steps "a checkout that asks to keep the token" "      - uses: $checkout${with/false/true}" \
    "$planted: checkout without persist-credentials: false: "
  steps "an exception does not switch off our rule" "      - uses: actions/checkout@v7.0.1 # zizmor: ignore[unpinned-uses] TEST$with" \
    "$planted: action has no full commit ID: " "ok   zizmor"
  steps "an exception without a reason" "      - uses: actions/checkout@v7.0.1 # zizmor: ignore[unpinned-uses]$with" \
    "$planted: exception has no reason: "
}

test_triggers_and_runners() {
  trigger pull_request_target
  trigger '[push, workflow_run]'
  trigger '{ issue_comment: { types: [created] } }'
  runner "a self-hosted runner" self-hosted
  runner "a self-hosted runner in a list" '[self-hosted, linux]'
  runner "a self-hosted runner in a matrix" '${{ matrix.TEST-os }}' \
    $'    strategy:\n      matrix:\n        TEST-os: [ubuntu-24.04, self-hosted]'
  runner "a self-hosted runner that a matrix adds" '${{ matrix.TEST-os }}' \
    $'    strategy:\n      matrix:\n        TEST-os: [ubuntu-24.04]\n        include:\n          - TEST-os: self-hosted'
  runner "a runner that an expression adds to a matrix" '${{ matrix.TEST-os }}' \
    $'    strategy:\n      matrix:\n        TEST-os: [ubuntu-24.04]\n        include: ${{ fromJSON(vars.TEST) }}'
  runner "a matrix from an expression beside a known runner" '${{ matrix.TEST-os }}' \
    $'    strategy:\n      matrix:\n        TEST-os: ${{ fromJSON(vars.TEST) }}\n        include:\n          - TEST-os: ubuntu-24.04'
  runner "an empty list of labels" '[]'
  runner "a runner that an expression decides" '${{ github.ref_name }}'
}

base_fault() { # title, value of BASE, more texts...
  local title=$1 value=$2
  shift 2
  steps "$title" $'      - run: echo "$BASE"\n        env:\n          BASE: '"$value" \
    "$planted: compares with the base of the pull request, use refs/remotes/origin/master: " "$@"
}

test_base() {
  local short="$planted: short name of a branch, use refs/remotes/origin/: "
  local step=$'        env:\n          BASE_NAME: ${{ github.event.pull_request.base.ref }}\n        run: '
  base_fault "the base of the pull request" '${{ github.event.pull_request.base.sha }}'
  base_fault "the base in brackets" "\${{ github.event.pull_request.base['sha'] }}"
  base_fault "the base with all names in brackets" "\${{ github['event']['pull_request']['base']['sha'] }}"
  base_fault "the base with other letters" '${{ github.event.pull_request.Base.SHA }}'
  base_fault "the name of the base" '${{ github.event.pull_request.base.ref }}'
  base_fault "the name of the base from github" 'origin/${{ github.base_ref }}' "$short"
  base_fault "the full name of the base from github" 'refs/remotes/origin/${{ github.BASE_REF }}'
  steps "the name of the base from the machine" '      - run: git diff "refs/remotes/origin/$GITHUB_BASE_REF"' \
    "$planted: compares with the base of the pull request, use refs/remotes/origin/master: "
  steps "master by its short name" $'      - run: echo "$BASE"\n        env:\n          BASE: origin/master' "$short"
  steps "the name of the base for another script" $'      - name: TEST\n'"$step"'ci/changes.sh "$BASE_NAME"' \
    "$planted: compares with the base of the pull request, use refs/remotes/origin/master: "
  steps "the name of the base in another variable" \
    $'      - name: TEST\n'"${step/BASE_NAME:/TEST_NAME:}"'ci/base-check.sh "$BASE_NAME" HEAD "$HEAD"' \
    "$planted: compares with the base of the pull request, use refs/remotes/origin/master: "
  workflow push ubuntu-24.04 $'      - name: TEST\n'"$step"$'ci/base-check.sh "$BASE_NAME" HEAD "$HEAD"
      - run: echo "$TEST_TEXT $BASE"
        env:
          TEST_TEXT: database.sha256 and base.reference
          BASE: refs/remotes/origin/master' | plant "$planted"
  expect "the check of the base, the full name of master and harmless text" 0
}

test_run() {
  steps "a title inside run" '      - run: echo "${{ github.event.pull_request.title }}"' \
    "$planted: expression inside run, use env: " "template-injection" "RED  actionlint"
  steps "a harmless expression inside run" $'      - run: |\n          echo TEST\n          echo "${{ github.sha }}"' \
    "$planted: expression inside run, use env: "
  rm "$tree/$planted"
  plant "$action" <<<'name: TEST
description: TEST
inputs:
  text:
    description: TEST
runs:
  using: composite
  steps:
    - shell: bash
      run: echo "${{ inputs.text }}"'
  expect "an input inside run of an own action" 1 "$action: expression inside run, use env: "
  rm "$tree/$action"
}

# "%" stands inside each planted word, so that the check does not find this file.
login() { # title, text of a script
  plant ci/TEST-planted.sh <<<"${2//%/}"
  expect "$1" 1 "ci/TEST-planted.sh:" ": login to a registry is not permitted here" "RED  no login to a registry"
  if grep -qF TEST-word "$work/log"; then fail "$1: the log holds the text of the line"; fi
}

test_logins() {
  local harmless
  login "a login of Docker" 'docker log%in ghcr.io --username TEST --password TEST-word'
  login "a login over two lines" $'docker \\\n  --config TEST \\\n  log%in ghcr.io --password TEST-word'
  login "a login of a program in a variable" '"$helm" registry log%in ghcr.io'
  login "a login of crane" 'crane auth log%in ghcr.io'
  login "a login of oras after another command" 'cd TEST && oras log%in ghcr.io'
  login "a login of skopeo" 'skopeo log%in ghcr.io'
  login "a login from JavaScript" 'spawnSync("docker", ["log%in", "ghcr.io"]);'
  login "a login in the words of a copy" 'skopeo copy --dest-cr%eds=TEST:TEST-word TEST-a TEST-b'
  login "a login in the settings of Docker" $'echo \'{"au%ths": {}}\' >TEST'
  harmless=$'# docker log%in\ndocker run TEST | grep login\ndocker run TEST --set login.url=TEST tests/login/TEST'
  plant ci/TEST-planted.sh <<<"${harmless//%/}"
  rm -f "$tree/$planted"
  expect "text that is no login" 0
  rm "$tree/ci/TEST-planted.sh"
  workflow push $'ubuntu-24.04\n    container:\n      image: TEST\n      credentials:\n        username: TEST\n        password: ${{ secrets.TEST }}' \
    '      - run: echo TEST' | plant "$planted"
  expect "a login for the container of a job" 1 "$planted: login to a registry is not permitted: credentials in job TEST-a"
  rm "$tree/$planted"
  sed -i '/docker log[i]n/d' "$tree/ci/first-push.sh"
  expect "a file of the list without a login" 1 "ci/first-push.sh: has no login to a registry"
  cp ci/first-push.sh "$tree/ci/first-push.sh"
}

test_tools() {
  steps "only actionlint knows: a step that does not exist" '      - run: echo TEST
        if: steps.TEST-missing.outcome == '"'success'" 'is not defined in object type' "ok   own rules" "RED  actionlint"
  steps "only shellcheck knows: a variable without quotes" '      - run: ls $HOME' SC2086 "ok   own rules" "RED  actionlint"
  workflow push $'ubuntu-24.04\n    permissions: write-all' '      - run: echo TEST' | plant "$planted"
  expect "only zizmor knows: all rights" 1 excessive-permissions "ok   own rules" "ok   actionlint" "RED  zizmor"
  rm "$tree/$planted"
  plant .github/actionlint.yaml <<<'paths: {}'
  expect "a settings file of actionlint" 1 "RED  no settings file of a tool"
  rm "$tree/.github/actionlint.yaml"
  plant .github/zizmor.yml <<<'rules: {}'
  expect "a settings file of zizmor" 1 "RED  no settings file of a tool"
  rm "$tree/.github/zizmor.yml"
}

test_not_run() {
  plant "$planted" <<<'on: [push'
  expect "a file that is no YAML" 1 "$planted: this file cannot be read"
  rm "$tree/$planted"
  sed -i -E 's/^(zizmor) [0-9a-f]{4}/\1 0000/' "$tree/ci/tools.lock"
  expect "a changed tool" 2 "wrong SHA-256 of zizmor"
  cp ci/tools.lock "$tree/ci/tools.lock"
  rm -r "$tree/.github/workflows"
  expect "no workflow" 2 "there is no workflow"
}

test_clean
test_actions
test_triggers_and_runners
test_base
test_run
test_logins
test_tools
test_not_run
echo "All planted faults were found"

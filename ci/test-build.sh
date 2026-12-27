#!/usr/bin/env bash
# Tests the outputs of ci/build.sh in a copy of the commit HEAD. Needs what ci/build.sh needs, but no
# Docker. A small script stands for ci/licence-check.sh, which has its own test and loads much.
# shellcheck disable=SC2016 # Texts for the made programs.
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"
cd "$(dirname "$0")/.."

export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=TEST GIT_AUTHOR_EMAIL=TEST@invalid GIT_COMMITTER_NAME=TEST GIT_COMMITTER_EMAIL=TEST@invalid
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
tree=$work/tree

fail() {
  cat "$work/log"
  echo "FAIL $1"
  exit 1
}

commit() {
  git -C "$tree" add --all
  git -C "$tree" commit -q -m TEST
}

expect() { # title, exit code, variables for env...
  local title=$1 want=$2 code=0
  shift 2
  (cd "$tree" && env -u CI "$@" ci/build.sh outputs) >"$work/log" 2>&1 || code=$?
  [[ $code -eq $want ]] || fail "$title: exit code $code and not $want"
  echo "ok   $title"
}

finds() { # text that the last run must have printed
  grep -qF -- "$1" "$work/log" || fail "the output does not have '$1'"
  echo "ok   found: $1"
}

there() { # path...
  local path
  for path in "$@"; do [[ -e $tree/$path ]] || fail "$path is missing"; done
}

gone() { # path...
  local path
  for path in "$@"; do [[ ! -e $tree/$path ]] || fail "$path is still there"; done
}

make_program() { # path. The text of the script comes from standard input
  mkdir -p "$(dirname "$1")"
  cat >"$1"
  chmod +x "$1"
}

test_tools() {
  make_program "$work/java/bin/java" <<<$'#!/bin/sh\necho "    java.runtime.version = 25.0.1+1-LTS" >&2'
  expect "a wrong JDK stops the script" 1 JAVA_HOME="$work/java"
  finds "Java is '25.0.1+1', but ci/tools.lock has"
  make_program "$work/node/node" <<<$'#!/bin/sh\necho v26.0.0'
  expect "a wrong Node stops the script" 1 PATH="$work/node:$PATH"
  finds "Node is 'v26.0.0', but ci/tools.lock has"
  gone ui/dist vault-service/build
}

test_uncommitted() {
  echo TEST >>"$tree/docs/decisions.md"
  expect "CI: a changed file stops the script" 1 CI=true
  finds "docs/decisions.md"
  finds "Nothing was deleted"
  git -C "$tree" checkout -q -- docs
  echo TEST >"$tree/docs/TEST-new.md"
  expect "CI: a new file stops the script" 1 CI=true
  finds "docs/TEST-new.md"
  there docs/TEST-new.md README.md
  rm "$tree/docs/TEST-new.md"
}

# A task that did its work, or took it from the build cache, has another line in the log.
unchanged() { grep -qxF "> Task $1 UP-TO-DATE" "$work/log"; }

test_runs() {
  local task
  expect "a developer machine builds all outputs" 0
  there docs/decisions.md design README.md changelog.d vault-service/TEST.md
  there vault-service/build/quarkus-app/quarkus-run.jar gateway/build/install/gateway/bin/gateway \
    ui/dist/index.html build/licences/TEST.txt
  ! unchanged :vault-service:compileJava || fail "the first run compiled nothing"
  echo "ok   it deleted nothing"

  expect "CI: a run" 0 CI=true
  gone docs design README.md AGENTS.md changelog.d
  there vault-service/TEST.md LICENSE vault-service/build/quarkus-app/quarkus-run.jar
  echo "ok   CI: the paths that no image needs are gone, and a text in a module stays"

  # With the variable CI, Quarkus has another setting for its cache. So only two runs with it are equal.
  expect "CI: the same run again" 0 CI=true
  for task in :vault-service:compileJava :vault-service:quarkusBuild :gateway:compileJava :gateway:installDist; do
    unchanged "$task" || fail "$task did its work again"
  done
  finds "build: ui: nothing changed"
  finds "build: licences: nothing changed"
  echo "ok   the second run compiled nothing"

  rm "$tree/ui/dist/index.html"
  expect "CI: a run with an output that lost a file" 0 CI=true
  there ui/dist/index.html
  finds "build: licences: nothing changed"
}

# Both reads work on a developer machine. So the deleted files are what stops the build in CI.
test_planted_use() {
  git -C "$tree" checkout -q -- .
  echo 'providers.fileContents(layout.settingsDirectory.file("docs/decisions.md")).asText.get()' \
    >>"$tree/vault-service/build.gradle.kts"
  printf '\nimport planted from "../../../docs/roadmap.md?raw";\nwindow.name = planted.slice(0, 1);\n' \
    >>"$tree/ui/src/app/main.tsx"
  commit
  expect "a planted use of two documents, on a developer machine" 0
  # A machine of CI has no output of an older run.
  rm -r "$tree/build/state"
  expect "CI: a planted use of two documents" 1 CI=true
  finds "docs/roadmap.md"
  finds "vault-service/build.gradle.kts"
  finds "build: red: Java UI"
}

mkdir "$tree"
git archive HEAD | tar -x -C "$tree"
git init -q --object-format=sha256 "$tree"
make_program "$tree/ci/licence-check.sh" <<<$'#!/bin/sh\nmkdir -p "$1"\necho TEST >"$1/TEST.txt"'
echo TEST >"$tree/vault-service/TEST.md"
commit
test_tools
test_uncommitted
test_runs
test_planted_use
echo "All planted faults were found"

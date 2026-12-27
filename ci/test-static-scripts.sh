#!/usr/bin/env bash
# Tests ci/format.sh, ci/lint.sh, ci/wrapper-check.sh and ci/load-tool.sh in a copy of this
# repository: first the clean copy, then planted faults. Needs Java, Node and the network.
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"
cd "$(dirname "$0")/.."

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
tree=$work/tree
zeros=$(printf '0%.0s' {1..64})

fail() {
  cat "$work/log"
  echo "FAIL $1"
  exit 1
}

expect() { # title, exit code, command in the copy...
  local title=$1 wanted=$2 code=0
  shift 2
  (cd "$tree" && "$@") >"$work/log" 2>&1 || code=$?
  [[ $code -eq $wanted ]] || fail "$title: exit code $code and not $wanted"
  echo "ok   $title"
}

finds() { # text that the last command must have printed
  grep -qF -- "$1" "$work/log" || fail "the output does not name '$1'"
  echo "ok   found: $1"
}

plant() { # path. The content comes from standard input
  mkdir -p "$(dirname "$tree/$1")"
  cat >"$tree/$1"
  git -C "$tree" add --force -- "$1"
}

restore() { # path
  cp "$1" "$tree/$1"
}

make_copy() {
  mkdir "$tree"
  git ls-files -z -- ':!design/' | xargs -0 cp --parents -t "$tree"
  git -C "$tree" init -q -b TEST
  git -C "$tree" add --all --force
}

test_format() {
  expect "format: a clean tree" 0 ci/format.sh
  plant vault-crypto/src/main/java/docvault/crypto/TestPlanted.java \
    <<<'package docvault.crypto; class TestPlanted { int a=0; }'
  plant ci/TEST-planted.sh <<<$'#!/usr/bin/env bash\nif true; then\n        echo TEST\nfi'
  plant ci/TEST-planted.yml <<<'TEST:    "a"'
  expect "format: planted faults" 1 ci/format.sh
  finds "TestPlanted.java"
  finds "RED  format of Java"
  finds "ci/TEST-planted.sh"
  finds "RED  format of shell scripts"
  finds "ci/TEST-planted.yml"
  finds "RED  format of data, style and script files"
  git -C "$tree" rm -q -f -- ci/TEST-planted.sh ci/TEST-planted.yml \
    vault-crypto/src/main/java/docvault/crypto/TestPlanted.java
}

test_lint() {
  expect "lint: a clean tree" 0 ci/lint.sh
  # Without an ending: a Git hook has none.
  plant ci/TEST-planted <<<$'#!/usr/bin/env bash\ncd $1'
  expect "lint: a planted fault in a script" 1 ci/lint.sh
  finds "In ci/TEST-planted line"
  finds "RED  shell scripts"
  git -C "$tree" rm -q -f -- ci/TEST-planted
  plant TEST-planted/Dockerfile <<<'FROM debian'
  expect "lint: a planted fault in a Dockerfile" 1 ci/lint.sh
  finds "TEST-planted/Dockerfile"
  finds "RED  Dockerfiles"
  git -C "$tree" rm -q -f -- TEST-planted/Dockerfile
}

test_wrapper() {
  local jar=gradle/wrapper/gradle-wrapper.jar properties=gradle/wrapper/gradle-wrapper.properties
  expect "wrapper: a clean tree" 0 ci/wrapper-check.sh
  echo TEST >>"$tree/$jar"
  expect "wrapper: a changed jar" 1 ci/wrapper-check.sh
  finds "$jar: FAILED"
  restore "$jar"
  sed -i '/^distributionSha256Sum=/d' "$tree/$properties"
  expect "wrapper: no hash for Gradle" 1 ci/wrapper-check.sh
  finds "has no distributionSha256Sum"
  restore "$properties"
  # The server of Gradle sometimes closes the connection, so here the program tries it two times more.
  sed -i "s/^distributionSha256Sum=.*/distributionSha256Sum=$zeros/;s/^retries=.*/retries=2/" "$tree/$properties"
  expect "wrapper: a changed hash stops Gradle" 1 \
    env GRADLE_USER_HOME="$work/gradle-home" ./gradlew --version
  finds "Verification of Gradle distribution failed"
  restore "$properties"
}

test_tools() {
  local load=(env "DOCVAULT_TOOLS=$work/tools" ci/load-tool.sh) program
  expect "tool: the right hash" 0 "${load[@]}" shfmt
  program=$(cat "$work/log")
  [[ -x $program ]] || fail "'$program' is no program"
  echo TEST >>"$program"
  expect "tool: a file that changed on the disk" 1 "${load[@]}" shfmt
  finds "wrong SHA-256 of shfmt"
  expect "tool: a name without a row" 1 "${load[@]}" TEST-tool
  sed -i -E "/^(shfmt|shellcheck) /s/ [0-9a-f]{64} / $zeros /" "$tree/ci/tools.lock"
  expect "tool: a wrong hash in the table" 1 "${load[@]}" shfmt
  finds "wrong SHA-256 of shfmt"
  expect "tool: format.sh starts nothing" 1 ci/format.sh
  finds "wrong SHA-256 of shfmt"
  if grep -qE '^(ok|RED) ' "$work/log"; then fail "a check ran"; fi
  expect "tool: lint.sh starts nothing" 1 ci/lint.sh
  finds "wrong SHA-256 of shellcheck"
  if grep -qE '^(ok|RED) ' "$work/log"; then fail "a check ran"; fi
  restore ci/tools.lock
}

make_copy
test_format
test_lint
test_wrapper
test_tools
echo "All planted faults were found"

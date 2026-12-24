#!/usr/bin/env bash
# The hashes and versions of all Java dependencies: gradle/verification-metadata.xml and the lock
# files of Gradle.
#
#   write   makes all files again. Look at each changed line before you commit it
#   check   the same, and fails if the result is different from the last commit
set -euo pipefail
cd "$(dirname "$0")/.."

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fail() {
  echo "FAIL: $*" >&2
  exit 1
}

dependency_files() {
  git ls-files --cached --others --exclude-standard -- \
    gradle/verification-metadata.xml '*gradle.lockfile' | sort -u
}

# Gradle only adds to old files, and it records no hash for a file that it does not load. So the
# old files go away first, and the Gradle home is empty.
write_files() {
  local file
  dependency_files | while IFS= read -r file; do rm -f -- "$file"; done
  GRADLE_USER_HOME="$work/home" ./gradlew --no-daemon --no-configuration-cache --rerun-tasks \
    --init-script ci/resolve-dependencies.init.gradle.kts \
    --write-verification-metadata sha256 --write-locks \
    resolveDependencies spotlessJava \
    :build-logic:resolveDependencies :build-logic:spotlessJava \
    :build-logic:spotlessKotlin :build-logic:spotlessKotlinGradle
  [ -s gradle/verification-metadata.xml ] || fail "Gradle wrote no hashes"
  [ -s vault-crypto/gradle.lockfile ] || fail "Gradle wrote no lock file"
}

# Prints the difference to the last commit. No output means no difference.
changed_files() {
  dependency_files | xargs -d '\n' git status --porcelain --
}

check_files() {
  local file
  write_files
  if [ -n "$(changed_files)" ]; then
    changed_files
    git --no-pager diff --stat
    fail "the files do not fit to the dependencies. Take the new ones, look at each line, commit"
  fi
  for file in gradle/verification-metadata.xml vault-crypto/gradle.lockfile; do
    cp "$file" "$work/original"
    sed -i '/tink/d' "$file"
    [ -n "$(changed_files)" ] || fail "a missing line in $file was not found"
    cp "$work/original" "$file"
  done
  echo TEST- >TEST-gradle.lockfile
  [ -n "$(changed_files)" ] || fail "a new lock file was not found"
  rm TEST-gradle.lockfile
  echo "OK: the command changes nothing, and each planted difference is found"
}

case "${1:-}" in
  write) write_files ;;
  check) check_files ;;
  *) fail "usage: $0 write|check" ;;
esac

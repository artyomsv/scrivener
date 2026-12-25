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
  git show HEAD:gradle/verification-metadata.xml >"$work/old.xml"
  new_hashes "$work/old.xml" gradle/verification-metadata.xml >"$work/new"
  if ! confirm "$work/new" "${sources[@]}"; then
    git checkout --quiet HEAD -- gradle/verification-metadata.xml
    fail "a new hash is not confirmed, so the old file is back"
  fi
}

# CI loads from a copy of Maven Central. So the first owner must confirm each new hash.
sources=(https://repo.maven.apache.org/maven2 https://plugins.gradle.org/m2)

paths_of() { # list of hashes
  awk -F '"' '
    /<component / { gsub(/\./, "/", $2); folder = $2 "/" $4 "/" $6 }
    /<artifact / { file = $2 }
    /<sha256 / { print folder "/" file, $2 }
  ' "$1" | sort
}

# Prints "<path> <SHA-256>" for each file that only the second list holds.
new_hashes() { # old list, new list
  comm -13 <(paths_of "$1") <(paths_of "$2")
}

confirm() { # file with "<path> <SHA-256>", address...
  local list=$1 path hash source found bad=0
  shift
  while read -r path hash; do
    found=
    for source in "$@"; do
      if curl -fsSL --retry 6 --retry-max-time 300 --max-time 120 -o "$work/file" "$source/$path"; then
        found=$(sha256sum "$work/file" | cut -d ' ' -f 1)
        break
      fi
    done
    if [ "$found" = "$hash" ]; then
      echo "confirmed: $path"
    else
      echo "NOT CONFIRMED: $path" >&2
      bad=1
    fi
  done <"$list"
  return "$bad"
}

# Prints the difference to the last commit. No output means no difference.
changed_files() {
  dependency_files | xargs -d '\n' git status --porcelain --
}

# A small list and a folder in the place of the server.
test_confirm() {
  local here=$work/server file hash wrong
  mkdir -p "$here/test/group/TEST-a/1.0"
  echo TEST- >"$here/test/group/TEST-a/1.0/TEST-a-1.0.jar"
  hash=$(sha256sum "$here/test/group/TEST-a/1.0/TEST-a-1.0.jar" | cut -d ' ' -f 1)
  wrong=${hash//[0-9]/a}
  echo '<components>' >"$work/none.xml"
  for file in "$hash" "$wrong"; do
    printf '%s\n' '<component group="test.group" name="TEST-a" version="1.0">' \
      '<artifact name="TEST-a-1.0.jar">' "<sha256 value=\"$file\" origin=\"TEST\"/>" >"$work/$file.xml"
  done
  new_hashes "$work/none.xml" "$work/$hash.xml" >"$work/list"
  [ "$(<"$work/list")" = "test/group/TEST-a/1.0/TEST-a-1.0.jar $hash" ] || fail "a new hash was not found"
  confirm "$work/list" "file://$here" || fail "a right hash was not confirmed"
  new_hashes "$work/$hash.xml" "$work/$wrong.xml" >"$work/list"
  if confirm "$work/list" "file://$here"; then fail "a wrong hash was confirmed"; fi
  [ -z "$(new_hashes "$work/$hash.xml" "$work/$hash.xml")" ] || fail "an old hash was new"
}

check_files() {
  local file
  test_confirm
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

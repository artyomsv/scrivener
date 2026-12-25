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

# Runs a command again only after the server said 429 or 5xx. The six tries of Gradle for one file last half
# a minute, and Maven Central can refuse a machine for longer.
pauses=(60 180)
with_tries() { # command...
  local pause
  for pause in "${pauses[@]}" last; do
    if "$@" 2>&1 | tee "$work/log"; then return; fi
    if [ "$pause" = last ] || ! grep -qE 'Received status code (429|5[0-9][0-9]) from server' "$work/log"; then
      return 1
    fi
    echo "The package server refused. The next try starts with an empty Gradle home in $pause s"
    sleep "$pause"
  done
}

# Gradle only adds to old files, and it records no hash for a file that it does not load. So the
# old files go away first, and the Gradle home is empty.
run_gradle() {
  local file
  rm -rf "${work:?}/home"
  dependency_files | while IFS= read -r file; do rm -f -- "$file"; done
  GRADLE_USER_HOME="$work/home" ./gradlew --no-daemon --no-configuration-cache --rerun-tasks \
    --init-script ci/resolve-dependencies.init.gradle.kts \
    --write-verification-metadata sha256 --write-locks \
    resolveDependencies spotlessJava \
    :build-logic:resolveDependencies :build-logic:spotlessJava \
    :build-logic:spotlessKotlin :build-logic:spotlessKotlinGradle
}

write_files() {
  with_tries run_gradle || fail "Gradle stopped"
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

# Fails with the text until it was called this often. Each call is one line in the file "calls".
planted_command() { # number of the good call, text
  echo call >>"$work/calls"
  echo "$2"
  [ "$(wc -l <"$work/calls")" -ge "$1" ]
}

tries() { # wanted result, wanted number of calls, number of the good call, text
  local result=red pauses=(0 0)
  rm -f "$work/calls"
  if with_tries planted_command "$3" "$4" >/dev/null; then result=green; fi
  [ "$result $(wc -l <"$work/calls")" = "$1 $2" ] ||
    fail "'$4': $result after $(wc -l <"$work/calls") tries, wanted is $1 after $2"
}

test_tries() {
  tries green 1 1 "TEST-good"
  tries green 3 3 "Received status code 429 from server: Too Many Requests"
  tries green 2 2 "Received status code 503 from server: Service Unavailable"
  tries red 3 9 "Received status code 429 from server: Too Many Requests"
  tries red 1 9 "Received status code 404 from server: Not Found"
  tries red 1 9 "Dependency verification failed for configuration ':TEST'"
  tries red 1 9 "Resolved 'TEST' which is not part of the dependency lock state"
}

# A small project with a folder in the place of the server. It uses the Gradle home of the run before.
test_range() {
  local here=$work/planted folder version code
  folder=$here/server/test/group/TEST-a
  mkdir -p "$folder/1.0"
  echo '<project><modelVersion>4.0.0</modelVersion><groupId>test.group</groupId><artifactId>TEST-a</artifactId><version>1.0</version><packaging>pom</packaging></project>' \
    >"$folder/1.0/TEST-a-1.0.pom"
  echo '<metadata><groupId>test.group</groupId><artifactId>TEST-a</artifactId><versioning><versions><version>1.0</version></versions></versioning></metadata>' \
    >"$folder/maven-metadata.xml"
  echo 'rootProject.name = "TEST"' >"$here/settings.gradle.kts"
  for version in 1.0 '[1.0,2.0)'; do
    echo "plugins { base }
      repositories { maven(uri(\"server\")) }
      val planted by configurations.creating
      dependencies { planted(\"test.group:TEST-a:$version\") }" >"$here/build.gradle.kts"
    code=0
    GRADLE_USER_HOME="$work/home" ./gradlew --no-daemon --no-configuration-cache -p "$here" \
      --init-script "$PWD/ci/resolve-dependencies.init.gradle.kts" resolveDependencies >"$work/log" 2>&1 || code=$?
    case "$version $code" in
      '1.0 0') echo "OK: a fixed version passes" ;;
      '[1.0,2.0) 1')
        grep -qF 'planted: test.group:TEST-a:[1.0,2.0)' "$work/log" || { cat "$work/log" && fail "another reason"; }
        echo "OK: a range of versions is found"
        ;;
      *) cat "$work/log" && fail "the version $version: exit code $code" ;;
    esac
  done
}

check_files() {
  local file
  test_confirm
  test_tries
  write_files
  test_range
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

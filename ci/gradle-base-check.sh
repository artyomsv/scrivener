#!/usr/bin/env bash
# Checks of the Gradle base. ci/wrapper-check.sh looks at the wrapper.
# Each command ends with exit code 1 when its rule is broken.
set -euo pipefail
cd "$(dirname "$0")/.."

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fail() {
  echo "FAIL: $*" >&2
  exit 1
}

copy_of_head() {
  mkdir "$1"
  git archive HEAD | tar -x -C "$1"
}

red=0
note_red() {
  echo "FAIL: $*" >&2
  red=1
}

# Gradle must stop with both texts in its output.
stops() { # title, text, text, Gradle arguments...
  local title=$1 one=$2 two=$3
  shift 3
  if ./gradlew "$@" --console=plain >"$work/log" 2>&1; then
    note_red "$title: the build passed"
  elif grep -qF -- "$one" "$work/log" && grep -qF -- "$two" "$work/log"; then
    echo "OK: $title"
  else
    cat "$work/log"
    note_red "$title: the build stopped for another reason"
  fi
}

# Changes one file, expects that Gradle stops, and brings the file back.
plant() { # file, sed command, title, text, text, Gradle arguments...
  local file=$1 edit=$2
  shift 2
  cp "$file" "$work/original"
  sed -i "$edit" "$file"
  if cmp -s "$file" "$work/original"; then
    note_red "$1: nothing was planted in $file"
  else
    stops "$@"
  fi
  cp "$work/original" "$file"
}

changed_hash() { # name of a file without its version, Gradle arguments...
  local name=$1
  shift
  plant gradle/verification-metadata.xml \
    "/<artifact name=\"$name-[0-9][^\"]*\.jar\"/,/<\/artifact>/s/value=\"[0-9a-f]\{8\}/value=\"00000000/" \
    "a changed hash of $name stops the build" 'Dependency verification failed' "$name-" "$@"
}

missing_lock() { # lock file, group and name, Gradle arguments...
  local file=$1 name=$2
  shift 2
  plant "$file" "/^$name:/d" "$name without an entry in $file stops the build" \
    'not part of the dependency lock state' "$name" "$@"
}

# An unknown or changed file and a missing lock entry stop the build: for a library, a tool, a
# plugin and the plugins of build-logic.
check_dependencies() {
  copy_of_head "$work/copy"
  cd "$work/copy"
  local all=(help :vault-crypto:compileTestJava :vault-crypto:spotlessJava)
  ./gradlew "${all[@]}" --console=plain

  changed_hash tink "${all[@]}"
  changed_hash error_prone_core "${all[@]}"
  changed_hash google-java-format "${all[@]}"
  changed_hash spotless-plugin-gradle "${all[@]}"
  changed_hash gradle-kotlin-dsl-plugins "${all[@]}"
  plant gradle/verification-metadata.xml 's/<artifact name="tink-/<artifact name="TEST-/' \
    "a file without a hash stops the build" 'Dependency verification failed' 'tink-' "${all[@]}"

  missing_lock vault-crypto/gradle.lockfile com.google.crypto.tink:tink "${all[@]}"
  missing_lock buildscript-gradle.lockfile com.diffplug.spotless:spotless-plugin-gradle "${all[@]}"
  missing_lock build-logic/gradle.lockfile com.diffplug.spotless:spotless-plugin-gradle "${all[@]}"
  missing_lock build-logic/buildscript-gradle.lockfile com.diffplug.spotless:spotless-plugin-gradle \
    "${all[@]}"
  plant vault-crypto/gradle.lockfile d "a module without lock entries stops the build" \
    'does not have lock state' ':vault-crypto:' "${all[@]}"

  ./gradlew "${all[@]}" --console=plain
  [ "$red" -eq 0 ] || fail "see above"
}

# build-logic keeps the rules that it gives to the modules, and never runs without the hashes.
# shellcheck disable=SC2016 # "$a" is a sed command: append after the last line.
check_build_logic() {
  copy_of_head "$work/copy"
  cd "$work/copy"
  local tests=build-logic/src/test/java/docvault/gradle main=build-logic/src/main/kotlin
  ./gradlew :build-logic:spotlessCheck :build-logic:testClasses --console=plain

  plant "$main/docvault/gradle/TestTier.kt" 's/^  FAST(/      FAST(/' \
    "a wrong format in Kotlin" ':build-logic:spotlessKotlinCheck' 'TestTier.kt' \
    :build-logic:spotlessCheck
  plant "$main/docvault.java-library.gradle.kts" 's/^  id(/      id(/' \
    "a wrong format in a plugin script" ':build-logic:spotlessKotlinGradleCheck' \
    'docvault.java-library.gradle.kts' :build-logic:spotlessCheck
  plant "$tests/TestTierTest.java" 's/^    @TempDir/  @TempDir/' \
    "a wrong format in Java" ':build-logic:spotlessJavaCheck' 'TestTierTest.java' \
    :build-logic:spotlessCheck
  plant "$main/docvault/gradle/TestTier.kt" \
    '$a @Deprecated("TEST-") internal fun planted() = 1\ninternal fun warned() = planted()' \
    "a Kotlin warning" ':build-logic:compileKotlin' '-Werror' help
  plant "$tests/TestTierTest.java" '$a class Planted { java.util.List values; }' \
    "a Java warning" ':build-logic:compileTestJava' '[rawtypes]' :build-logic:testClasses
  plant "$tests/TestTierTest.java" \
    '$a class Planted { void test() { new IllegalStateException("TEST-"); } }' \
    "an Error Prone finding" ':build-logic:compileTestJava' '[DeadException]' :build-logic:testClasses
  stops "build-logic alone" 'Start build-logic from the root folder' 'build-logic' \
    -p build-logic help
  [ "$red" -eq 0 ] || fail "see above"
}

# Gradle decides for the whole task, so one rule shows it. All rules run in "gradlew build".
one_rule=(:arch:testFast --tests '*NoGitInGradleTest')

arch_runs_again() { # yes or no, title
  local run=no
  ./gradlew "${one_rule[@]}" --no-build-cache --console=plain >"$work/log" 2>&1 ||
    {
      cat "$work/log"
      fail "$2: the tests failed"
    }
  if grep -qx '> Task :arch:testFast' "$work/log"; then
    run=yes
  elif ! grep -qx '> Task :arch:testFast UP-TO-DATE' "$work/log"; then
    cat "$work/log"
    fail "$2: unknown result"
  fi
  if [ "$run" == "$1" ]; then echo "OK: $2, run: $run"; else note_red "$2, run: $run"; fi
}

# A change in each kind of scanned file starts the tests of arch again.
check_arch() {
  local file
  copy_of_head "$work/copy"
  cd "$work/copy"
  arch_runs_again yes "the first run"
  arch_runs_again no "nothing changed"
  # Planted files: a real one can move in a pull request that does not start this check.
  mkdir -p vault-crypto/build/TEST vault-crypto/src/main/java/TEST vault-crypto/src/main/resources deploy/images/TEST
  echo TEST- >vault-crypto/build/TEST/output.md
  arch_runs_again no "a new file in a build folder"
  for file in vault-crypto/src/main/java/TEST/Planted.java \
    vault-crypto/src/main/resources/TEST.sql .github/workflows/ci.yml \
    deploy/images/TEST/Dockerfile.dockerignore docs/decisions.md; do
    echo >>"$file"
    arch_runs_again yes "a change in $file"
  done
  arch_runs_again no "nothing changed after the changes"
  file=arch/src/test/java/docvault/arch/NoGitInGradleTest.java
  plant "$file" '/^ *List\.of($/,/\\n")),$/c\List.of(),' \
    "a rule without a self-test" 'has no self-test' 'NoGitInGradleTest' "${one_rule[@]}"
  plant "$file" 's/^ *List\.of());$/List.of(new Allowed("TEST-a", "TEST-b", "TEST-c")));/' \
    "an unused exception" 'has an unused exception' 'NoGitInGradleTest' "${one_rule[@]}"
  echo 'internal val planted = "ratchetFrom"' >build-logic/src/main/kotlin/docvault/gradle/Planted.kt
  stops "a file that breaks a rule" 'T-ARC-30 is broken' 'Planted.kt:1' "${one_rule[@]}"
  [ "$red" -eq 0 ] || fail "see above"
}

catalogue_is_fixed() {
  local versions
  if grep -qiwE 'check|latest|strictly|require|prefer|reject' "$1"; then return 1; fi
  versions=$(
    sed -n '/^\[versions\]/,/^\[libraries\]/p' "$1" | sed -nE 's/^[a-z0-9-]+ *= *"([^"]*)".*/\1/p'
    sed -nE 's/.*[ ,{]version *= *"([^"]*)".*/\1/p' "$1"
    sed -nE 's/.*"[^":]+:[^":]+:([^"]*)".*/\1/p' "$1"
  )
  [ -n "$versions" ] || return 1
  if grep -qvE '^[0-9]+(\.[0-9]+)*$' <<<"$versions"; then return 1; fi
}

# The catalogue holds only fixed numbers.
check_catalogue() {
  local catalogue=gradle/libs.versions.toml planted
  catalogue_is_fixed "$catalogue" || fail "$catalogue holds a version that is not a fixed number"
  for planted in 'check' 'latest.release' '[1.0,2.0)' '1.+' '1.0-SNAPSHOT'; do
    sed "s/^tink = \"[^\"]*\"/tink = \"$planted\"/" "$catalogue" >"$work/planted.toml"
    cmp -s "$catalogue" "$work/planted.toml" && fail "nothing was planted"
    if catalogue_is_fixed "$work/planted.toml"; then fail "the version $planted was not found"; fi
  done
  echo "OK: the catalogue holds only fixed numbers, and each planted version is found"
}

# Two builds of the same commit, in two folders and with other file rights, give the same jar bytes.
check_jars() {
  local copy
  for copy in one two; do
    copy_of_head "$work/$copy"
  done
  chmod -R go-rwx "$work/two"
  for copy in one two; do
    (cd "$work/$copy" && ./gradlew jar --no-build-cache)
    (cd "$work/$copy" && sha256sum -- */build/libs/*.jar) | tee "$work/$copy.sums"
  done
  diff "$work/one.sums" "$work/two.sums" || fail "the jar bytes are different"
  echo "OK: two builds give the same jar bytes"
}

# All modules build, and the fast tests need no Docker. The caller stops Docker first.
check_build_without_docker() {
  if docker info >/dev/null 2>&1; then fail "Docker still answers"; fi
  # "--rerun" is only for testFast: a result from the cache says nothing about Docker.
  ./gradlew testFast --rerun build --console=plain | tee "$work/log"
  grep -q '^> Task :vault-crypto:testFast$' "$work/log" || fail "no fast test ran"
  if grep -E '^> Task :[^:]+:testFast [A-Z]' "$work/log"; then fail "a fast test did not run"; fi
  if docker info >/dev/null 2>&1; then fail "Docker answers again, so a fast test could use it"; fi
  echo "OK: all modules build, and testFast runs without Docker"
}

reuses_cache() { # Gradle arguments...
  ./gradlew "$@" --console=plain | tee "$work/log" &&
    grep -q 'Configuration cache entry reused' "$work/log"
}

# A class of part 3 of java-services, where this check runs. Only the run with all tests starts it.
has_all_tests() { [[ -s $1/TEST-docvault.service.db.StartFaultsTest.xml ]]; } # folder with results

# The second run of one command takes the build of the Quarkus module from the configuration cache.
# It starts one test class and deletes the results of the run with all tests. So their copy with the
# name "all-tests" goes into the reports of the job.
check_quarkus_cache() {
  local build=vault-service/build tests=(:vault-service:testServices --tests '*HealthPathsTest') kind
  for kind in test-results reports/tests; do
    rm -rf "$build/$kind/all-tests"
    cp -R "$build/$kind/testServices" "$build/$kind/all-tests" || fail "run testServices first"
  done
  ./gradlew "${tests[@]}" --console=plain
  reuses_cache "${tests[@]}" || fail "the entry was not reused"
  if reuses_cache help --no-configuration-cache; then
    fail "a run without the configuration cache was not found"
  fi
  echo "OK: quarkusBuild and a Quarkus test reuse the configuration cache"
  has_all_tests "$build/test-results/all-tests" || fail "the reports do not have the results of all tests"
  # The folder that the run above wrote is the planted fault.
  if has_all_tests "$build/test-results/testServices"; then fail "reports without a known class were not found"; fi
  echo "OK: the reports have the results of all tests"
}

# A server that always answers "503". It writes each request to the file "requests".
start_server() { # folder. Sets "server", the process
  node -e '
    const fs = require("node:fs");
    const [requests, port] = process.argv.slice(1);
    fs.writeFileSync(requests, "");
    const server = require("node:http").createServer((request, response) => {
      fs.appendFileSync(requests, request.url + "\n");
      response.writeHead(503).end();
    });
    server.listen(0, "127.0.0.1", () => {
      fs.writeFileSync(port + ".new", String(server.address().port));
      fs.renameSync(port + ".new", port);
    });
  ' "$1/requests" "$1/port" >&2 &
  server=$!
  # shellcheck disable=SC2016 # the inner shell reads "$0"
  timeout 20 bash -c 'until [ -s "$0" ]; do sleep 0.1; done' "$1/port" || fail "no test server"
}

# Asks this server for a plugin, and prints how often Gradle tried.
tries_of_gradle() { # folder with gradle.properties
  local server stopped=yes
  start_server "$1"
  cat >"$1/settings.gradle.kts" <<EOF
pluginManagement {
  repositories {
    maven {
      url = uri("http://127.0.0.1:$(<"$1/port")")
      isAllowInsecureProtocol = true
    }
  }
}
EOF
  echo 'plugins { id("test.planted") version "1.0" }' >"$1/build.gradle.kts"
  # An own wrapper: it also reads the gradle.properties beside it.
  mkdir "$1/gradle"
  cp gradlew "$1/"
  cp -R gradle/wrapper "$1/gradle/"
  if (cd "$1" && ./gradlew help --no-configuration-cache --console=plain \
    -Dorg.gradle.internal.repository.initial.backoff=10) >"$1/log" 2>&1; then
    stopped=no
  fi
  kill "$server"
  if [ "$stopped" = no ] || ! grep -qF "could not resolve plugin artifact 'test.planted:" "$1/log"; then
    cat "$1/log" >&2
    fail "the build did not stop because of the missing plugin"
  fi
  grep -c '\.pom$' "$1/requests" || true
}

# Gradle knows the setting for its tries, and it has an effect.
check_retries() {
  local setting=systemProp.org.gradle.internal.repository.max.tentatives with without
  mkdir "$work/with" "$work/without"
  cp gradle.properties "$work/with/"
  sed "/^$setting=/d" gradle.properties >"$work/without/gradle.properties"
  with=$(tries_of_gradle "$work/with")
  without=$(tries_of_gradle "$work/without")
  [ "$with" = 6 ] || fail "Gradle tried $with times, not 6"
  [ "$without" = 3 ] || fail "without the setting Gradle tried $without times, not 3"
  echo "OK: Gradle tries a download $with times, and $without times without the setting"
}

# A small build with our settings, and a plugin that has our name and does not exist.
asks_for_our_name() { # sed command for the settings, yes or no, title
  local small=$work/small server asked=no
  rm -rf "$small"
  mkdir -p "$small/gradle"
  cp gradlew "$small/"
  cp -R gradle/wrapper "$small/gradle/"
  start_server "$small"
  sed -n '/^pluginManagement/,/^}/p' settings.gradle.kts |
    sed -e '/includeBuild/d' -e 's/maven(it) {/& isAllowInsecureProtocol = true;/' -e "$1" >"$small/settings.gradle.kts"
  echo 'plugins { id("docvault.TEST") version "1.0" }' >"$small/build.gradle.kts"
  if (cd "$small" && MAVEN_CENTRAL_COPY=http://127.0.0.1:$(<port) ./gradlew help --no-configuration-cache \
    --console=plain -Dorg.gradle.internal.repository.initial.backoff=10) >"$work/log" 2>&1; then
    fail "a plugin that does not exist was found"
  fi
  kill "$server"
  grep -qF "'docvault.TEST', version: '1.0'] was not found" "$work/log" || {
    cat "$work/log"
    fail "the small build stopped for another reason"
  }
  if grep -q '/docvault/TEST/' "$small/requests"; then asked=yes; fi
  if [ "$asked" = "$2" ]; then echo "OK: $3"; else note_red "$3"; fi
}

# CI asks a copy of Maven Central first. The hashes and a missing plugin still stop the build.
check_mirror() {
  local file home=$work/home
  copy_of_head "$work/copy"
  cd "$work/copy"
  for file in settings.gradle.kts build-logic/settings.gradle.kts; do
    [ "$(grep -c 'maven(it) { content { excludeGroupByRegex("docvault.*") } }' "$file")" = "$(grep -c '^ *mavenCentral()$' "$file")" ] ||
      note_red "$file does not ask the copy before each mavenCentral()"
  done
  # An empty home, but with the Gradle program, so each file is loaded. Nothing listens on port 9:
  # if Gradle asked Maven Central first, the build would be green.
  mkdir "$home"
  ln -s "${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper" "$home/wrapper"
  GRADLE_USER_HOME=$home plant gradle/verification-metadata.xml \
    '/<artifact name="com.diffplug.spotless.gradle.plugin-/,/<\/artifact>/s/value="[0-9a-f]\{8\}/value="00000000/' \
    "a wrong hash of a file from the copy stops the build" 'Dependency verification failed' \
    ".gradle.plugin:8.12.0) from repository maven" help --no-daemon
  rm -rf "$home/caches"
  GRADLE_USER_HOME=$home MAVEN_CENTRAL_COPY=https://localhost:9/maven2 \
    stops "Gradle asks the copy first, and is red when it stops to answer" 'was not found in any of the following' 'maven(https://localhost:9/maven2)' \
    help --no-daemon -Dorg.gradle.internal.repository.initial.backoff=10
  asks_for_our_name "" no "our own names are not asked at the copy"
  asks_for_our_name 's/ content { .* } }$/ }/' yes "without the filter they are"
  plant gradle/libs.versions.toml '/^spotless = /s/version = "[^"]*"/version = "0.0.1"/' \
    "a plugin that does not exist stops the build" "'com.diffplug.spotless', version: '0.0.1'" \
    'was not found in any of the following' help
  [ "$red" -eq 0 ] || fail "see above"
}

case "${1:-}" in
  catalogue) check_catalogue ;;
  jars) check_jars ;;
  build-without-docker) check_build_without_docker ;;
  dependencies) check_dependencies ;;
  build-logic) check_build_logic ;;
  arch) check_arch ;;
  quarkus-cache) check_quarkus_cache ;;
  retries) check_retries ;;
  mirror) check_mirror ;;
  *) fail "usage: $0 catalogue|jars|build-without-docker|dependencies|build-logic|arch|quarkus-cache|retries|mirror" ;;
esac

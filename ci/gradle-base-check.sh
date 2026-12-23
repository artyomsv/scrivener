#!/usr/bin/env bash
# Checks of the Gradle base. Each command ends with exit code 1 when its rule is broken.
set -euo pipefail
cd "$(dirname "$0")/.."

# Published at https://services.gradle.org/distributions/gradle-9.9.3-wrapper.jar.sha256
wrapper_jar_sha256=621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fail() {
  echo "FAIL: $*" >&2
  exit 1
}

# A changed distributionSha256Sum stops the wrapper.
check_wrapper() {
  echo "$wrapper_jar_sha256  gradle/wrapper/gradle-wrapper.jar" | sha256sum --check
  mkdir -p "$work/clone/gradle"
  cp gradlew "$work/clone/"
  cp -r gradle/wrapper "$work/clone/gradle/"
  sed -i "s/^distributionSha256Sum=.*/distributionSha256Sum=$(printf '0%.0s' {1..64})/" \
    "$work/clone/gradle/wrapper/gradle-wrapper.properties"
  if (cd "$work/clone" && GRADLE_USER_HOME="$work/home" ./gradlew --version) >"$work/log" 2>&1; then
    fail "the wrapper started with a wrong hash"
  fi
  cat "$work/log"
  grep -q 'Verification of Gradle distribution failed' "$work/log" ||
    fail "the wrapper stopped for another reason"
  echo "OK: a changed distributionSha256Sum stops the wrapper"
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
    mkdir "$work/$copy"
    git archive HEAD | tar -x -C "$work/$copy"
  done
  chmod -R go-rwx "$work/two"
  for copy in one two; do
    (cd "$work/$copy" && ./gradlew jar --no-build-cache)
    (cd "$work/$copy" && sha256sum -- */build/libs/*.jar) | tee "$work/$copy.sums"
  done
  diff "$work/one.sums" "$work/two.sums" || fail "the jar bytes are different"
  echo "OK: two builds give the same jar bytes"
}

# The fast tests need no Docker. The caller stops Docker first.
check_no_docker() {
  if docker info >/dev/null 2>&1; then fail "Docker still answers"; fi
  ./gradlew testFast --rerun-tasks --no-build-cache --console=plain | tee "$work/log"
  grep -q '^> Task :vault-crypto:testFast$' "$work/log" || fail "no fast test ran"
  echo "OK: testFast runs without Docker"
}

# Answers for docs/UNVERIFIED.md if the configuration cache works with Quarkus.
check_quarkus_cache() {
  local app="$work/quarkus" run
  mkdir -p "$app/gradle" "$app/src/main/java/docvault/sample"
  cp gradlew gradle.properties "$app/"
  cp -r gradle/wrapper gradle/libs.versions.toml "$app/gradle/"
  cat >"$app/settings.gradle.kts" <<'KTS'
pluginManagement { repositories { mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { mavenCentral() } }
rootProject.name = "TEST-quarkus"
KTS
  cat >"$app/build.gradle.kts" <<'KTS'
plugins {
  java
  alias(libs.plugins.quarkus)
}
dependencies {
  implementation(enforcedPlatform("io.quarkus:quarkus-bom:${libs.versions.quarkus.get()}"))
  implementation("io.quarkus:quarkus-rest")
}
KTS
  cat >"$app/src/main/java/docvault/sample/SampleResource.java" <<'JAVA'
package docvault.sample;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

@Path("/")
public class SampleResource {
    @GET
    public String text() {
        return "TEST-";
    }
}
JAVA
  for run in first second; do
    (cd "$app" && ./gradlew quarkusBuild --configuration-cache --console=plain) 2>&1 |
      tee "$work/$run.log"
  done
  grep -q 'Configuration cache entry stored' "$work/first.log" || fail "no entry was stored"
  grep -q 'Configuration cache entry reused' "$work/second.log" || fail "the entry was not reused"
  echo "OK: quarkusBuild stores and reuses the configuration cache"
}

case "${1:-}" in
  wrapper) check_wrapper ;;
  catalogue) check_catalogue ;;
  jars) check_jars ;;
  no-docker) check_no_docker ;;
  quarkus-cache) check_quarkus_cache ;;
  *) fail "usage: $0 wrapper|catalogue|jars|no-docker|quarkus-cache" ;;
esac

#!/usr/bin/env bash
# The Gradle wrapper is a program in Git that nobody reads. Its bytes must be the published ones, and
# it must check the hash of the Gradle that it loads.
set -euo pipefail
cd "$(dirname "$0")/.."

# Published at https://services.gradle.org/distributions/gradle-9.9.3-wrapper.jar.sha256
jar_sha256=621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8

sha256sum --check <<<"$jar_sha256  gradle/wrapper/gradle-wrapper.jar"
if ! grep -qE '^distributionSha256Sum=[0-9a-f]{64}$' gradle/wrapper/gradle-wrapper.properties; then
  echo "RED  gradle-wrapper.properties has no distributionSha256Sum" >&2
  exit 1
fi
echo "ok   Gradle wrapper"

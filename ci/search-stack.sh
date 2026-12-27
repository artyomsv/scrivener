#!/usr/bin/env bash
# Searches markers in the containers of a running local stack: logs, own files, volumes and what Docker
# knows about them (part 10, section 8). First it sends markers to the app and to the login. A
# person of create-user.sh makes a vault, and the unlock keys are markers too. Then it
# stops the stack, so nothing runs in it at the end. A helper container holds the control markers
# (T-CAN-04). The same run tests the search program with each form of a planted marker.
# Before that, while the stack still runs, it makes a backup and searches the copy (T-CPY-05).
#
#   ci/search-stack.sh <folder of ci/browser-set.sh>
#
# Needs the JDK and Linux with Docker. The project name of the stack is docvault-e2e.
# Exit code 1: a marker was found, a place could not be read, or a control marker was not found.
set -euo pipefail

[[ $# -eq 1 && -f $1/deploy/local/compose.yml ]] || {
  echo "usage: $0 <folder of ci/browser-set.sh>" >&2
  exit 2
}
local=$(realpath -- "$1")/deploy/local
cd "$(dirname "$0")/.."

# TRIAL, never merge.
arrived() {
  docker logs docvault-e2e-vault-service-1 2>&1 | grep -F '"route":"/api/uploads"' |
    jq -c '[.method, .status]' | sort | uniq -c || true
}
(cd e2e &&
  node node_modules/@playwright/test/cli.js install-deps firefox webkit >/dev/null 2>&1) || echo "TRIAL no packages"
docker ps --format '{{.Names}}'
for name in chromium firefox webkit; do
  echo "TRIAL $name: arrived before"
  arrived
  E2E_BROWSER=$name timeout 500 ci/browser-tests.sh "$local/secrets/tls/ca.crt" --project "full-$name" \
    --reporter list tests/trial/earlyAnswer.spec.ts || echo "TRIAL $name: exit code $?"
  echo "TRIAL $name: arrived after"
  arrived
done

results=stack-tests/build/test-results/testStack
rm -rf "$results"
# The Java tests read the name and the password of the person here.
(umask 077 && COMPOSE_PROJECT_NAME=docvault-e2e "$local/create-user.sh" TEST-search >"$local/login")
code=0
./gradlew :stack-tests:testStack "-PstackFolder=$local" -PsearchedStack=docvault-e2e --console=plain || code=$?
grep -hoE '<(testsuite|testcase) name="[^"]*"( tests="[0-9]+" skipped="[0-9]+" failures="[0-9]+" errors="[0-9]+"| [^>]*time="[0-9.]+")?' \
  "$results"/*.xml || code=1
exit "$code"

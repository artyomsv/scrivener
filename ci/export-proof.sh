#!/usr/bin/env bash
# The proof of an export in a running local stack (T-DOC-11, T-DOC-22; part 05, section 18).
# A person loads all parts of an export with a slow line. A small program that knows only README.txt reads
# them. The tests search the containers while a part is on its way, after it and after the stop of the stack.
# The flag "export" is off by default. Only here the service gets it, with small parts: a new container of
# vault-service replaces the old one. Nothing of the stack runs at the end.
#
#   ci/export-proof.sh <folder of ci/browser-set.sh>
#
# Needs the JDK, PowerShell and Linux with Docker. The project name of the stack is docvault-e2e.
# Exit code 1: a test is red, or the service does not start with the flag.
set -euo pipefail

[[ $# -eq 1 && -f $1/deploy/local/compose.yml ]] || {
  echo "usage: $0 <folder of ci/browser-set.sh>" >&2
  exit 2
}
local=$(realpath -- "$1")/deploy/local
cd "$(dirname "$0")/.."
export COMPOSE_PROJECT_NAME=docvault-e2e
export COMPOSE_FILE=$local/compose.yml:$local/compose.e2e.yml:$local/export-proof.yml

cat >"$local/export-proof.yml" <<'EOF'
services:
  vault-service:
    environment:
      DOCVAULT_FEATURES_EXPORT: "true"
      DOCVAULT_EXPORT_PART_BYTES: "1000000"
EOF
if ! started=$(docker compose up --detach --wait --wait-timeout 90 --no-deps vault-service 2>&1); then
  echo "$started" >&2
  docker compose logs --no-color --tail 40 vault-service >&2
  echo "FAIL vault-service does not start with the flag" >&2
  exit 1
fi

# Each process of nginx learns the new address on its own. A new connection can meet each of them.
good=0
for ((tries = 0; tries < 300 && good < 40; tries++)); do
  if curl -sSf --max-time 5 --cacert "$local/secrets/tls/ca.crt" -o /dev/null \
    https://app.localhost:8443/api/public-config 2>/dev/null; then
    good=$((good + 1))
  else
    good=0
    sleep 0.2
  fi
done
[[ $good -eq 40 ]] || {
  echo "FAIL web does not find the new vault-service" >&2
  exit 1
}

results=stack-tests/build/test-results/testStack
rm -rf "$results" "$local/measured"
# The Java tests read the name and the password of this person.
(umask 077 && "$local/create-user.sh" TEST-export >"$local/login-export")
code=0
./gradlew :stack-tests:testStack "-PstackFolder=$local" -PexportStack=docvault-e2e --console=plain || code=$?
# Only numbers and names of our own.
[[ ! -e $local/measured ]] || cat "$local/measured"
grep -hoE '<(testsuite|testcase) name="[^"]*"( tests="[0-9]+" skipped="[0-9]+" failures="[0-9]+" errors="[0-9]+"| [^>]*time="[0-9.]+")?' \
  "$results"/*.xml || code=1
exit "$code"

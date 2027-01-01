#!/usr/bin/env bash
# Searches markers in the containers of a running local stack: logs, own files, volumes and what Docker
# knows about them (part 10, section 8). First it sends markers to the app and to the login. A
# person of create-user.sh makes a vault, and the unlock keys are markers too. The person sends files, one
# with 50 MB, and the search looks while they are on their way (T-UPL-02, T-UPL-03). For this it changes the
# settings of the running "web" for a moment, gives the connections small buffers, and stops the storage and
# starts it again. Then it
# stops the stack, so nothing runs in it at the end. A helper container holds the control markers
# (T-CAN-04). The same run tests the search program with each form of a planted marker.
# Before that, while the stack still runs, it takes a copy of the databases, the file storage and all secrets, and
# tries each value of it on two vaults (T-CPY-02). Then it makes a backup and searches the copy (T-CPY-05).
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

results=stack-tests/build/test-results/testStack
rm -rf "$results"
# The Java tests read the names and the passwords of these persons.
for person in login:TEST-search login-refused:TEST-refused login-locked:TEST-locked login-open:TEST-open; do
  (umask 077 && COMPOSE_PROJECT_NAME=docvault-e2e "$local/create-user.sh" "${person#*:}" >"$local/${person%%:*}")
done
code=0
./gradlew :stack-tests:testStack "-PstackFolder=$local" -PsearchedStack=docvault-e2e --console=plain || code=$?
# Which moments the searches met, and how many bytes they read. Only numbers and names of our own.
[[ ! -e $local/measured ]] || cat "$local/measured"
grep -hoE '<(testsuite|testcase) name="[^"]*"( tests="[0-9]+" skipped="[0-9]+" failures="[0-9]+" errors="[0-9]+"| [^>]*time="[0-9.]+")?' \
  "$results"/*.xml || code=1

# T-CPY-02: no report holds a secret of the server or a key of the tests. It prints only names of files.
with_key() { # folder
  grep -rlaF -f <(printf '%s\n' "$keys") "$1"
}
keys=$({ cat "$local/keys-of-the-tests" && find "$local/secrets" -type f -exec sed -s '$a\' {} +; } |
  grep -aE '.{16}' | grep -av '^-----')
planted=$(mktemp -d)
trap 'rm -rf "$planted"' EXIT
printf 'TEST%sTEST' "${keys%%$'\n'*}" >"$planted/TEST"
if [[ $(with_key "$planted") != "$planted/TEST" ]]; then
  echo "FAIL the search for keys in the reports does not find a planted key" >&2
  code=1
elif with_key "$results"; then
  echo "FAIL a report holds a key or a secret" >&2
  code=1
else
  echo "ok   no report holds a key of $(wc -l <<<"$keys") lines, and a planted one is found"
fi
exit "$code"

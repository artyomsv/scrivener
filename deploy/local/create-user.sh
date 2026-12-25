#!/usr/bin/env bash
# Makes a login in the Keycloak of the local stack, which must run. It shows the random password once
# and writes it to no file and no log. At the first login, Keycloak sets up the second factor.
#
#   deploy/local/create-user.sh TEST-user-1
set -euo pipefail
cd "$(dirname "$0")"

fail() {
  echo "create-user.sh: $*" >&2
  exit 1
}

[[ $# -eq 1 && $1 =~ ^[A-Za-z0-9][A-Za-z0-9._-]{2,63}$ ]] ||
  fail "give one name: 3 to 64 letters, digits, dots, - or _"
password=$(od -An -v -N16 -tx1 /dev/urandom | tr -d ' \n')
[[ ${#password} -eq 32 ]] || fail "no random numbers"

# The standard input, because other processes can see the words of a command. "printf" is a part of Bash.
# Without MSYS_NO_PATHCONV, Git Bash makes a path of Windows from the path in the container.
printf -v user '{"username": "%s", "enabled": true, "credentials": [{"type": "password", "value": "%s", "temporary": false}]}' \
  "$1" "$password"
printf '%s' "$user" |
  MSYS_NO_PATHCONV=1 docker compose exec -T keycloak \
    java -Xmx128m /docvault/keycloak/LocalClient.java create-user "${#user}" ||
  fail "no login was made. 409 means: the name exists already"

echo "Name:     $1"
echo "Password: $password"
echo "Nobody can show this password again. Keep it in your password app."

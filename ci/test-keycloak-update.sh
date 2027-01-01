#!/usr/bin/env bash
# An operator goes from the Keycloak before to the one of deploy/images.lock, on the same database
# (docs/runbooks/R10-update.md). The local stack starts with the version before and with the realm file of
# that time. A TEST- user sets up a second factor. Then the new version starts, and this user must log in
# as before. A planted fault must turn the named cases red. Needs Linux with Docker, bash, curl, git, jq,
# Node, openssl and the image ops-tools of ci/build.sh. Not as root. It prints no password, code or token.
# shellcheck disable=SC2016 # Texts for the shell in the container.
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
root=$(dirname "$(dirname "$self")")
work=$(mktemp -d)
local=$work/deploy/local
export ca=$local/secrets/tls/ca.crt
address=https://id.localhost:8444
callback=https://app.localhost:8443/api/auth/callback
export COMPOSE_PROJECT_NAME=docvault-update
export COMPOSE_FILE=$local/compose.yml
cases=0
red=0
# shellcheck source=ci/keycloak-login.sh
. "$root/ci/keycloak-login.sh"

clean_up() {
  if [[ -f $local/.env ]]; then docker compose down --volumes >/dev/null 2>&1 || true; fi
  rm -rf "$work"
}
trap clean_up EXIT

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

image_of() { awk -v name="$1" '$1 == name { print $3 }' "$root/deploy/images.lock"; } # name

copy_files() { git -C "$root" archive HEAD deploy | tar -x -C "$work"; }

# The version before does not know the scope, so the realm file of that time did not name it.
use_version_before() {
  local realm=$work/deploy/keycloak/realm-docvault.json
  sed -i "s|$(image_of keycloak)|$(image_of keycloak-before)|" "$local/compose.yml"
  jq '(.clients[] | select(.clientId == "docvault-accounts") | .defaultClientScopes) -= ["kc-admin-api"]' \
    "$realm" >"$work/realm.json"
  cat "$work/realm.json" >"$realm"
}

start() { # name in deploy/images.lock. Prints yes when this image runs and the realm answers
  local end=$((SECONDS + 300)) id
  if docker compose up --detach keycloak >"$work/up" 2>&1; then
    id=$(docker compose ps --all --quiet keycloak)
    while [[ $SECONDS -lt $end ]]; do
      if [[ $(docker inspect -f '{{.Config.Image}} {{.State.Health.Status}}' "$id") == "$(image_of "$1") healthy" ]]; then
        echo yes
        return
      fi
      sleep 2
    done
  fi
  echo no
  tail -n 20 "$work/up" >&2
  docker compose logs --no-color --tail 60 db-init keycloak >&2
}

query() { # SQL for the database of Keycloak
  docker compose exec --index 1 -T postgres bash -c 'PGPASSWORD=$(cat /run/secrets/db_superuser) exec psql -X -q -w -At -d "$1" -c "$2"' psql \
    "host=postgres.localhost user=postgres dbname=keycloak sslmode=verify-full sslrootcert=/run/secrets/tls_ca" "$1" 2>&1
}

database_version() { query "SELECT version FROM migration_model ORDER BY update_time DESC, version DESC LIMIT 1"; }

client() { # word for LocalClient.java. Prints the exit code
  local code=0
  docker compose exec --index 1 -T keycloak java -Xmx128m /docvault/keycloak/LocalClient.java "$1" >"$work/client" 2>&1 || code=$?
  echo "exit $code$(grep -oE 'Keycloak answers [0-9]+' "$work/client" | sed 's/^/, /' || true)"
}

# Name and password as a person types them. Prints what the browser shows then.
type_password() {
  openssl rand -hex 32 | tr -d '\n' >"$work/verifier"
  login_page -d code_challenge_method=S256 \
    -d "code_challenge=$(openssl dgst -sha256 -binary <"$work/verifier" | openssl base64 -A | tr '+/' '-_' | tr -d '=')" >/dev/null
  send_form -d username=test-user-1 --data-urlencode "password@$work/password"
}

set_up_second_factor() {
  local code
  code=$(one_time_code)
  sed -nE 's/.*name="totpSecret" value="([^"]+)".*/\1/p' "$work/page" | tr -d '\n' >"$work/totp-secret"
  send_form --data-urlencode "totpSecret@$work/totp-secret" -d "totp=$code" -d userLabel=TEST
  used=$(($(date +%s) / 30))
}

# Keycloak takes each code once, so it must be one of the next 30 seconds.
type_code() {
  while [[ $(($(date +%s) / 30)) -le $used ]]; do sleep 1; done
  printf 'name="totpSecret" value="%s"' "$(<"$work/totp-secret")" >"$work/key-page"
  send_form -d "otp=$(key_page=$work/key-page one_time_code)"
}

# The app changes the code for the tokens. Prints the "sub", the name of this login for the app.
subject() {
  ask -d grant_type=authorization_code -d client_id=docvault-web --data-urlencode "client_secret@$local/secrets/oidc_web" \
    --data-urlencode "redirect_uri=$callback" --data-urlencode "code_verifier@$work/verifier" \
    -d "code=$(sed -nE 's/.*[?&]code=([^& ]+).*/\1/p' "$work/answer")" "$address/realms/docvault/protocol/openid-connect/token" |
    jq -r '.id_token // "" | split(".")[1] // "" | gsub("-"; "+") | gsub("_"; "/") | @base64d | fromjson? | .sub'
}

# As the app does it at the end of an account deletion. Prints the status, and whether the answer with the
# token names the scope. The start check of the app reads this name.
delete_login() { # sub
  ask -d grant_type=client_credentials -d client_id=docvault-accounts --data-urlencode "client_secret@$local/secrets/oidc_accounts" \
    "$address/realms/docvault/protocol/openid-connect/token" >"$work/token"
  jq -r '"Authorization: Bearer \(.access_token)"' "$work/token" >"$work/bearer"
  ask -X DELETE -H "@$work/bearer" -o /dev/null -w '%{http_code}' "$address/admin/realms/docvault/users/$1"
  jq -r 'if (.scope // "" | split(" ") | index("kc-admin-api")) then ", scope" else ", no scope" end' "$work/token"
}

before_update() {
  "$local/create-user.sh" TEST-user-1 >"$work/login" 2>&1 || true
  sed -n 's/^Password: //p' "$work/login" | tr -d '\n' >"$work/password"
  same "before: the user sets up a second factor" "set-up of the second factor" "$(type_password)"
  set_up_second_factor >"$work/shown"
  same "before: the user is in the app" "code for the app" "$(<"$work/shown")"
  sub=$(subject)
  same "before: the app gets the name of the login" yes "$([[ $sub =~ ^[0-9a-f-]{36}$ ]] && echo yes || echo no)"
  version=$(database_version)
}

after_update() {
  local now
  now=$(database_version)
  same "after: Keycloak changed its database" yes "$([[ $now =~ ^26\. && $now != "$version" ]] && echo yes || echo "$version $now")"
  same "after: the same password works" "form for the one-time code" "$(type_password)"
  same "after: the same second factor works" "code for the app" "$(type_code)"
  same "after: the app gets the same name of the login" "$sub" "$(subject)"
  same "after: without the step by hand no login can be deleted" "401, no scope" "$(delete_login "$sub")"
  same "after: the step by hand works, also a second time" "exit 0 exit 0" "$(client give-scope) $(client give-scope)"
  same "after: then the app can delete the login" "204, scope" "$(delete_login "$sub")"
  same "after: a deleted user cannot log in" "form for the password" "$(type_password)"
}

plant() { # name of the fault, titles of all cases that must turn red
  local out code=0 title
  out=$(FAULT=$1 "$self" 2>&1) || code=$?
  shift
  for title in "$@"; do
    if [[ $code -eq 1 ]] && grep -qxF "FAIL $title" <<<"$out"; then
      same "planted fault: $title" found found
    else
      same "planted fault: $title" found "not found, exit $code"
      printf '  | %s\n' "${out//$'\n'/$'\n  | '}"
    fi
  done
}

copy_files
"$local/init.sh" >/dev/null
use_version_before
started=$(start keycloak-before)
same "the version before starts with its realm" yes "$started"
if [[ $started == yes ]]; then
  before_update
  copy_files
  # The planted fault: the new version gets an empty database.
  if [[ -n ${FAULT:-} ]]; then docker compose down --volumes >/dev/null 2>&1; fi
  started=$(start keycloak)
  same "the new version starts on the same database" yes "$started"
  if [[ $started == yes ]]; then after_update; fi
fi
if [[ -z ${FAULT:-} && $red -eq 0 ]]; then
  docker compose down --volumes >/dev/null 2>&1
  plant empty-database \
    "after: the same password works" \
    "after: the same second factor works" \
    "after: the app gets the same name of the login" \
    "after: without the step by hand no login can be deleted" \
    "after: then the app can delete the login"
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]

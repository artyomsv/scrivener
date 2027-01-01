#!/usr/bin/env bash
# Fills the realm template of deploy/keycloak with the image ops-tools and loads it into the Keycloak of
# deploy/images.lock, in its normal start mode with TLS. Then it asks this server what it took over, and
# does what a person or a thief would do (part 09, section 11). The text of the template is the work of
# the rule T-ARC-19 in arch. Planted faults must turn the named cases red. Needs the images of ci/build.sh, Linux
# with Docker, bash, curl, jq, Node and openssl. No token, code or password is printed.
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
root=$(dirname "$(dirname "$self")")
template=$root/deploy/keycloak/realm-docvault.json
# THEME, KNOWN_PAGE and FEATURES_OFF are only for the planted faults.
theme=${THEME:-$root/deploy/keycloak/theme/docvault}
blacklists=/opt/keycloak/data/password-blacklists
work=$(mktemp -d)
# shellcheck source=ci/keycloak-login.sh
. "$root/ci/keycloak-login.sh"
# shellcheck source=ci/accounts-right-cases.sh
. "$root/ci/accounts-right-cases.sh"
container=
address=
cases=0
red=0

clean_up() {
  if [[ -n $container ]]; then docker rm --force --volumes "$container" >/dev/null 2>&1 || true; fi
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

make_files() {
  local name
  mkdir "$work/secrets" "$work/realm" "$work/tls"
  for name in oidc_web oidc_runner oidc_accounts admin password; do
    printf 'TEST-%s' "$(openssl rand -hex 32)" >"$work/secrets/$name"
  done
  openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -noenc -days 2 -subj "/CN=TEST" \
    -addext "subjectAltName=DNS:localhost" -keyout "$work/tls/tls.key" -out "$work/tls/tls.crt" 2>/dev/null
  if [[ -n ${FAULT:-} ]]; then
    jq "$FAULT" "$template" >"$work/template.json"
  else
    cp "$template" "$work/template.json"
  fi
}

# Runs the script in the image, as a job of the stack runs. Prints its exit code.
fill() { # folder of the secrets, public host, template
  local code=0
  docker run --rm --network none --read-only --cap-drop ALL --security-opt no-new-privileges \
    --tmpfs /tmp:size=1m,mode=1777,noexec,nosuid --user "$(id -u):0" \
    --volume "$1:/run/secrets:ro" --volume "$3:/ops/realm-docvault.json:ro" --volume "$work/realm:/realm" \
    --env "DOCVAULT_PUBLIC_HOST_PORT=$2" --env "DOCVAULT_BRAND_NAME=${brand-TEST-app}" --env DOCVAULT_REALM_DIR=/realm \
    ops-tools:local /ops/keycloak-realm.sh >"$work/fill" 2>&1 || code=$?
  cat "$work/fill" >>"$work/output"
  echo "exit $code"
}

refused() { # title, text of the refusal, then as for "fill"
  same "$1" "exit 1 1 0" "$(fill "${@:3}") $(grep -cF -e "$2" "$work/fill") $(find "$work/realm" -type f | wc -l)"
}

test_refusals() {
  local host name bad=$work/bad
  for host in http://app.localhost 'app.localhost/a' '*.localhost' 'app.localhost"'; do
    refused "fill: the address $host is refused" "is not a host" "$work/secrets" "$host" "$template"
  done
  # shellcheck disable=SC2016 # Keycloak would replace the last one, not this script.
  for name in 'TEST"' "TEST\\" '<b>TEST</b>' 'TEST&amp;' '@OIDC_WEB@' '${TEST}' "$(printf 'TEST%.0s' {1..16})"; do
    brand=$name refused "fill: the name $name is refused" "DOCVAULT_BRAND_NAME has" "$work/secrets" app.localhost "$template"
  done
  cp -R "$work/secrets" "$bad"
  printf 'TEST-short' >"$bad/oidc_runner"
  refused "fill: a short secret is refused" "oidc_runner needs 32" "$bad" app.localhost:8443 "$template"
  rm "$bad/oidc_runner"
  refused "fill: a missing secret is refused" "oidc_runner is missing" "$bad" app.localhost:8443 "$template"
  jq '.displayNameHtml = "@TEST_NAME@"' "$template" >"$work/unknown.json"
  refused "fill: an unknown placeholder is refused" "nobody fills @TEST_NAME@" "$work/secrets" app.localhost:8443 "$work/unknown.json"
}

test_fill() {
  local name file=$work/realm/realm-docvault.json
  same "fill: without a name of the app it works too" "exit 0" "$(brand='' fill "$work/secrets" app.localhost:8443 "$template")"
  same "fill: the login pages then show a neutral word" "App 1" \
    "$(jq -r .displayName "$file") $(grep -c 'DOCVAULT_BRAND_NAME is missing' "$work/fill")"
  same "fill: the script works" "exit 0" "$(fill "$work/secrets" app.localhost:8443 "$work/template.json")"
  same "fill: only this user can read the file" "600 $(id -u) realm-docvault.json" \
    "$(cd "$work/realm" && stat -c '%a %u %n' -- *)"
  same "fill: no placeholder is left" 0 "$(grep -cE '@[A-Z_]+@' "$file" || true)"
  for name in web runner accounts; do
    same "fill: docvault-$name gets its secret" yes \
      "$(jq -r --rawfile secret "$work/secrets/oidc_$name" --arg client "docvault-$name" \
        'if any(.clients[]; .clientId == $client and .secret == $secret) then "yes" else "no" end' "$file")"
  done
  same "fill: the output holds no secret" 0 "$(count_secrets "$work/output")"
  cat "$work/output" "$work/secrets/oidc_web" >"$work/planted"
  same "fill: a planted secret is found" 1 "$(count_secrets "$work/planted")"
}

count_secrets() { # file: lines with one of our secrets
  for name in "$work"/secrets/*; do cat "$name" && echo; done >"$work/values"
  grep -cF -f "$work/values" "$1" || true
}

# The first client is only for this test: it reads the realm and makes the TEST- users.
start_keycloak() {
  local image end=$((SECONDS + 180))
  image=$(awk '$1 == "keycloak" { print $3 }' "$root/deploy/images.lock")
  container=$(docker run --detach --user "$(id -u):0" --cap-drop ALL --security-opt no-new-privileges \
    --publish 127.0.0.1::8443 --volume "$work/tls:/run/tls:ro" \
    --volume "$work/realm/realm-docvault.json:/opt/keycloak/data/import/realm-docvault.json:ro" \
    --volume "$root/deploy/keycloak/refused-passwords.txt:$blacklists/refused-passwords.txt:ro" \
    --volume "$theme:/opt/keycloak/themes/docvault:ro" \
    --env KC_DB=dev-file --env KC_DB_USERNAME=TEST --env KC_DB_PASSWORD=TEST --env KC_HOSTNAME_STRICT=false \
    --env KC_HTTPS_CERTIFICATE_FILE=/run/tls/tls.crt --env KC_HTTPS_CERTIFICATE_KEY_FILE=/run/tls/tls.key \
    ${FEATURES_OFF:+--env "KC_FEATURES_DISABLED=$FEATURES_OFF"} \
    --env KC_BOOTSTRAP_ADMIN_CLIENT_ID=TEST-admin --env "KC_BOOTSTRAP_ADMIN_CLIENT_SECRET=$(<"$work/secrets/admin")" \
    "$image" start --import-realm)
  address=https://localhost:$(docker port "$container" 8443/tcp | sed 's/.*://')
  until [[ $(ask -o /dev/null -w '%{http_code}' "$address/realms/docvault" 2>/dev/null) == 200 ]]; do
    if [[ $SECONDS -ge $end || $(docker inspect -f '{{.State.Running}}' "$container") != true ]]; then
      docker logs --tail 60 "$container" >&2
      return 1
    fi
    sleep 1
  done
}

# Prints the answer to a client that shows its secret.
token() { # realm, client, name of its secret, curl option...
  ask -d "client_id=$2" --data-urlencode "client_secret@$work/secrets/$3" "${@:4}" \
    "$address/realms/$1/protocol/openid-connect/token"
}

bearer() { # as for "token". Writes the header with the access token into a file
  token "$@" -d grant_type=client_credentials | jq -r '"Authorization: Bearer \(.access_token)"' >"$work/bearer"
}

# A token of the admin lives one minute, so each call gets a new one.
admin() { # curl option..., path below the realm
  bearer master TEST-admin admin
  ask -H "@$work/bearer" "${@:1:$#-1}" "$address/admin/realms/docvault${!#}"
}

claims() { # filter; an answer with an access token comes from the standard input
  jq -c ".access_token // \"\" | split(\".\")[1] // \"\" | gsub(\"-\"; \"+\") | gsub(\"_\"; \"/\") | @base64d | fromjson? | $1"
}

# The names of the settings that the server does not have like the file. A list can have more entries on
# the server only where Keycloak adds its own. It never shows a secret.
differences() { # file, export of the server
  jq -rn --slurpfile file "$1" --slurpfile server "$2" '
    def within($big):
      . as $small
      | if type == "object" then ($big | type) == "object" and all(keys[]; . as $key | $small[$key] | within($big[$key]))
        elif type == "array" then ($big | type) == "array" and length == ($big | length)
          and all(.[]; . as $item | any($big[]; . as $other | $item | within($other)))
        else . == $big end;
    def missing($name; $big): .[] | . as $item | select(any($big[]?; . as $other | $item | within($other)) | not)
      | "\($name) \(.clientId // .alias // .name // .client)";
    ($file[0] | del(.attributes.CreateDefaultClientScopes, .clients[].secret)) as $file | $server[0] as $server
    | ["authenticationFlows", "clientScopes", "clients", "requiredActions", "scopeMappings"] as $lists
    | [ ($file | del(.roles, .[$lists[]]) | to_entries[] | . as $entry | select(.value | within($server[$entry.key]) | not) | .key),
        ($lists[] as $list | $file[$list] | missing($list; $server[$list])),
        ($file.roles.realm | missing("roles"; $server.roles.realm)) ] | join(", ")'
}

compare_realm() { # title
  admin -X POST '/partial-export?exportClients=true&exportGroupsAndRoles=true' >"$work/server.json"
  same "$1" "" "$(differences "$work/realm/realm-docvault.json" "$work/server.json")"
}

test_import() {
  compare_realm "each setting of the file is in Keycloak"
  jq '.failureFactor = 11 | .clients[0].redirectUris = [] | .roles.realm[0].name = "TEST"' \
    "$work/realm/realm-docvault.json" >"$work/other.json"
  same "a setting that Keycloak does not have is found" "failureFactor, clients docvault-web, roles TEST" \
    "$(differences "$work/other.json" "$work/server.json")"
  same "the default role holds no other role" "[]" "$(admin /roles/default-roles-docvault/composites | jq -c 'map(.name)')"
}

make_user() { # name, file with the password. Prints the status
  jq -n --arg name "$1" --rawfile password "$2" \
    '{username: $name, enabled: true, credentials: [{type: "password", value: $password, temporary: false}]}' |
    send_json -X POST /users
}

send_json() { # curl option..., path below the realm. Prints the status
  admin -H 'Content-Type: application/json' --data-binary @- -o /dev/null -w '%{http_code}' "$@"
}

user() { admin "/users?exact=true&username=$1" | jq -r ".[0] | $2"; } # name, filter

# TEST-user-1 is like each user that an operator makes. The operator took the task to set up the second
# factor from TEST-user-2, so only the login flow can still ask for it.
test_users() {
  printf 'passwordpassword' >"$work/refused"
  printf 'TEST-short1' >"$work/short"
  same "a password of the list and a short one are refused" "400 400" \
    "$(make_user TEST-refused "$work/refused") $(make_user TEST-refused "$work/short")"
  same "an operator can make users" "201 201 201" \
    "$(make_user TEST-user-1 "$work/secrets/password") $(make_user TEST-user-2 "$work/secrets/password") $(make_user TEST-user-3 "$work/secrets/password")"
  same "a new user must set up the second factor" '["CONFIGURE_TOTP"]' "$(user test-user-1 '.requiredActions | tojson')"
  same "an operator can take this task away" "204 []" \
    "$(send_json -X PUT "/users/$(user test-user-2 .id)" <<<'{"requiredActions": []}') $(user test-user-2 '.requiredActions | tojson')"
}

test_service_clients() {
  same "docvault-runner: audience, role and life of its token" '["docvault-internal",{"roles":["sandbox-runner"]},null,300]' \
    "$(token docvault docvault-runner oidc_runner -d grant_type=client_credentials | claims '[.aud, .realm_access, .resource_access, .exp - .iat]')"
  same "docvault-accounts: its token holds no role" '[null,null,300]' \
    "$(token docvault docvault-accounts oidc_accounts -d grant_type=client_credentials | claims '[.realm_access, .resource_access, .exp - .iat]')"
  same "a wrong secret gets no token" unauthorized_client \
    "$(token docvault docvault-runner oidc_web -d grant_type=client_credentials | jq -r .error)"
  same "docvault-runner cannot delete a user, docvault-accounts can" "401 204" "$(delete_user runner) $(delete_user accounts)"
  # Since 26.8 the server has this second interface for users by default. Each realm must switch it on.
  same "the realm has no second interface for users (SCIM)" 404 \
    "$(ask -o /dev/null -w '%{http_code}' "$address/realms/docvault/scim/v2/Users")"
}

delete_user() { # name of the client without "docvault-". Prints the status
  local id
  id=$(user test-user-3 .id)
  bearer docvault "docvault-$1" "oidc_$1"
  ask -X DELETE -H "@$work/bearer" -o /dev/null -w '%{http_code}' "$address/admin/realms/docvault/users/$id"
}

test_password_grant() {
  local grant=(-d grant_type=password -d username=test-user-2 --data-urlencode "password@$work/secrets/password")
  same "docvault-web has no password grant" unauthorized_client "$(token docvault docvault-web oidc_web "${grant[@]}" | jq -r .error)"
  # Keycloak gives this client the password grant in each realm.
  same "admin-cli gets no token for the right password" "401 0" \
    "$(ask -d client_id=admin-cli "${grant[@]}" -o "$work/grant" -w '%{http_code}' \
      "$address/realms/docvault/protocol/openid-connect/token") $(grep -c access_token "$work/grant" || true)"
}

# The privacy page of the app names what the login cookie holds. It holds these two tokens.
test_tokens() {
  local client id kind
  jq -n '{username: "TEST-mail", enabled: true, email: "test-mail@example.invalid", firstName: "TEST-first", lastName: "TEST-last"}' |
    send_json -X POST /users >/dev/null
  same "Keycloak knows the email of a user" test-mail@example.invalid "$(user test-mail .email)"
  id=$(user test-mail .id)
  client=$(admin '/clients?clientId=docvault-web' | jq -r '.[0].id')
  for kind in id access; do
    same "docvault-web: the $kind token holds the name and the login name, and no email" \
      '["TEST-first TEST-last","test-mail",null,0]' \
      "$(admin "/clients/$client/evaluate-scopes/generate-example-$kind-token?scope=openid&userId=$id" |
        jq -c '[.name, .preferred_username, .email, (tostring | [scan("example\\.invalid")] | length)]')"
  done
}

test_login() {
  local pkce=(-d "code_challenge=$(printf TEST | openssl dgst -sha256 -binary | openssl base64 -A | tr '+/' '-_' | tr -d '=')" -d code_challenge_method=S256)
  local password=(--data-urlencode "password@$work/secrets/password") key
  same "login: without PKCE it is refused" "error=invalid_request" "$(login_page)"
  same "login: PKCE with the method plain is refused" "error=invalid_request" \
    "$(login_page -d "code_challenge=$(openssl rand -hex 32)" -d code_challenge_method=plain)"
  same "login: another address is refused" "status 400" \
    "$(redirect=https://app.localhost:8443/api/auth/callback/TEST login_page "${pkce[@]}")"
  same "login: nobody can register" "status 400" "$(page=registrations login_page "${pkce[@]}")"
  same "login: the first page asks for the password" "form for the password" "$(login_page "${pkce[@]}")"
  same "login: a wrong password opens nothing" "form for the password" "$(send_form -d username=test-user-2 -d password=TEST-wrong)"
  # Keycloak counts the failure before it answers (since 26.8), so nobody must wait here.
  same "login: the right password alone opens nothing" "set-up of the second factor" \
    "$(send_form -d username=test-user-2 "${password[@]}")"
  key=$(one_time_code)
  same "login: password and one-time code open it" "code for the app" "$(send_second_factor "$key")"
  login_page "${pkce[@]}" >/dev/null
  same "login: the next one asks for the one-time code" "form for the one-time code" \
    "$(send_form -d username=test-user-2 "${password[@]}")"
  same "login: the same one-time code does not work again" "form for the one-time code" "$(send_form -d "otp=$key")"
}

# The names of the cookies that the browser still has in more than one minute, with their end. A session
# cookie has the end 0. KC_AUTH_SESSION_HASH lives one minute from the login page on, so it is never here.
cookies() {
  awk -F '\t' -v now="$(date +%s)" 'NF >= 7 && ($5 == 0 || $5 > now + 60) {
    print $6 " " ($5 == 0 ? "until the browser closes" : int(($5 - now) / 3600 + 0.5) " h") }' "$work/cookies" |
    LC_ALL=C sort | paste -sd , -
}

login_id_in_cookie() { # AUTH_SESSION_ID is the ID and its signature in base64url, then the name of the server
  awk -F '\t' '$6 == "AUTH_SESSION_ID" { print $7 }' "$work/cookies" |
    jq -Rr 'split(".")[0] | gsub("-"; "+") | gsub("_"; "/") | @base64d | split(".")[0]'
}

is_id() { if [[ $1 =~ ^[A-Za-z0-9_-]{20,}$ ]]; then echo yes; else echo "no: ${#1} characters"; fi; } # text

app=https://app.localhost:8443

# A person logs in for the first time. The ID token stays in a file, as the app keeps it in its cookie.
# With "again", the person opens the login page a second time in the same browser and uses this one.
log_in() { # user. Prints what the browser shows at the end
  local verifier
  verifier=$(openssl rand -hex 32)
  local page_options=(-d "code_challenge=$(printf %s "$verifier" | openssl dgst -sha256 -binary | openssl base64 -A | tr '+/' '-_' | tr -d '=')"
    -d code_challenge_method=S256 -d ui_locales=en)
  login_page "${page_options[@]}" >/dev/null
  if [[ -n ${again:-} ]]; then keep=yes login_page "${page_options[@]}" >/dev/null; fi
  send_form -d "username=$1" --data-urlencode "password@$work/secrets/password" >/dev/null
  send_second_factor "$(one_time_code)"
  sed -nE 's/.*[?&]code=([^&]+).*/\1/p' "$work/answer" | tr -d '\n' >"$work/code"
  token docvault docvault-web oidc_web -d grant_type=authorization_code --data-urlencode "code@$work/code" \
    -d "code_verifier=$verifier" --data-urlencode "redirect_uri=$app/api/auth/callback" | jq -j '.id_token // ""' >"$work/id-token"
}

log_out() { # prints the status and the address that the browser opens next
  ask --cookie "$work/cookies" --cookie-jar "$work/cookies" -A "$phone" -o "$work/page" -w '%{http_code} %{redirect_url}' \
    --get --data-urlencode "id_token_hint@$work/id-token" --data-urlencode "post_logout_redirect_uri=$app/" \
    "$address/realms/docvault/protocol/openid-connect/logout"
}

# Both are an ID, and the cookie holds the one of the login that the ID token names.
compare_ids() {
  local login cookie
  login=$(jq -Rr 'split(".")[1] // "" | gsub("-"; "+") | gsub("_"; "/") | @base64d | fromjson? | .sid' "$work/id-token")
  cookie=$(login_id_in_cookie)
  echo "$(is_id "$login") $(is_id "$cookie") $([[ $cookie == "$login" ]] && echo yes || echo no)"
}

# The privacy page of the app says which cookie stays after the logout, and that a login stores no language.
test_logout() {
  local pkce=(-d "code_challenge=$(openssl rand -hex 32)" -d code_challenge_method=S256)
  same "logout: a person is logged in" "code for the app" "$(log_in test-user-1)"
  same "logout: the cookies of an open login" \
    "AUTH_SESSION_ID until the browser closes,KEYCLOAK_IDENTITY until the browser closes,KEYCLOAK_SESSION 10 h" "$(cookies)"
  # Without this action, Keycloak never writes a language to a person, also not after a choice.
  same "login: the realm has no action that stores a language for the person" "yes no" \
    "$(admin /authentication/required-actions | jq -r 'map(.alias) | [any(. == "CONFIGURE_TOTP"), any(. == "update_user_locale")]
      | map(if . then "yes" else "no" end) | join(" ")')"
  same "logout: Keycloak sends the browser back to the app" "302 $app/" "$(log_out)"
  same "logout: only this cookie of Keycloak stays" "AUTH_SESSION_ID until the browser closes" "$(cookies)"
  # Since 26.8.2 it is mostly a new random ID. test_more_login_pages has the two ways to keep the old one.
  same "logout: it holds an ID, and not the one of the ended login" "yes yes no" "$(compare_ids)"
  same "logout: it opens nothing" "form for the password" "$(keep=yes login_page "${pkce[@]}")"
  # Our theme hides this choice (part 09, section 11.3). It shows that the search for cookies can find a language.
  browse "$address$(grep -oE '(https://[^/"]+)?/realms/[^"]*kc_locale=en[^"]*' "$work/page" | head -n 1 | sed -E 's|^https://[^/]+||; s/&amp;/\&/g')" >/dev/null
  same "login: only the hidden choice of Keycloak stores a language" yes \
    "$(grep -q 'KEYCLOAK_LOCALE until the browser closes' <<<"$(cookies)" && echo yes || echo no)"
}

# What the logout leaves when the browser had more than one login page. KC_RESTART is an encrypted cookie that
# describes a login page. The ID is still the one of the ended login when Keycloak still holds another login
# page of this browser. So the privacy page names both, and promises only that they open nothing.
test_more_login_pages() {
  local pkce=(-d "code_challenge=$(openssl rand -hex 32)" -d code_challenge_method=S256) name
  for name in 4 5 6; do
    same "logout: person $name is there" 201 "$(make_user "TEST-user-$name" "$work/secrets/password")"
  done
  # As with "back" and "Log in" again. Keycloak keeps the first page for one minute after the login.
  same "logout: a person who opened the login page twice is logged in" "code for the app" "$(again=yes log_in test-user-4)"
  after_logout "after two login pages" "yes yes yes"
  # As the app asks for a fresh login (part 01, section 12.1), and the person leaves this page.
  same "logout: another person is logged in" "code for the app" "$(log_in test-user-5)"
  same "logout: the app asks this person for the password again" "form for the password" \
    "$(keep=yes login_page "${pkce[@]}" -d prompt=login)"
  after_logout "after an unused fresh login" "yes yes yes"
  # As "Log in" when only the login of the app has ended. Keycloak then asks for nothing.
  same "logout: a third person is logged in" "code for the app" "$(log_in test-user-6)"
  same "logout: this person logs in again without a password" "code for the app" "$(keep=yes login_page "${pkce[@]}")"
  after_logout "after a login without a password" "yes yes no"
}

after_logout() { # words for the titles, what compare_ids must print
  same "logout $1: Keycloak sends the browser back to the app" "302 $app/" "$(log_out)"
  same "logout $1: only these two cookies of Keycloak stay" \
    "AUTH_SESSION_ID until the browser closes,KC_RESTART until the browser closes" "$(cookies)"
  same "logout $1: an ID of the ended login or a new one" "$2" "$(compare_ids)"
  same "logout $1: they open nothing" "form for the password" "$(keep=yes login_page "${pkce[@]}")"
}

# Our page for the second factor stands in the place of this one. When Keycloak changes its page, read
# the change, take it over into ours if it is needed, and write the new hash here.
replaced=theme/keycloak.v2/login/login-config-totp.ftl
replaced_hash=${KNOWN_PAGE:-182a0e44f35be72d5cca2446c275c722f4bd60dc0cb21b08314aa9bd5338be1d}

# Our copy of this file has this comment and this label. All the rest must be equal.
copied=theme/keycloak.v2/login/field.ftl
our_comment='<#-- A copy of the file of Keycloak with one change: the label of the user name that the page only shows
  names its field. In the original it names no field, so a screen reader has no name for it.
  ci/test-keycloak-realm.sh takes the change back and compares the rest. -->'
our_label='(name == "username" && auth?has_content && auth.showUsername() && !auth.showResetCredentials())?then("kc-attempted-username", name)'

without_our_change() { # our copy. Prints the original
  local text
  text=$(<"$1")
  text=${text#"$our_comment"$'\n'}
  printf '%s\n' "${text/"$our_label"/name}"
}

hash_of() { sha256sum "$1" | cut -d ' ' -f 1; } # file, or "-" for the input

seen_words() { # the text of the last page, without its styles and scripts
  tr '\n' ' ' <"$work/page" | sed -E 's/<(script|style)[^>]*>([^<]|<[^\/])*<\/(script|style)>/ /g; s/<[^>]*>/ /g'
}

test_theme() {
  local pkce=(-d "code_challenge=$(openssl rand -hex 32)" -d code_challenge_method=S256) language button
  local files=$theme/login/resources file
  docker exec "$container" bash -c 'cat /opt/keycloak/lib/lib/main/org.keycloak.keycloak-themes-2*.jar' >"$work/themes.jar"
  same "theme: the page that ours replaces is the one that we know" "$replaced_hash" \
    "$(unzip -p "$work/themes.jar" "$replaced" | hash_of -)"
  same "theme: our copy has only the change that we know" "$(unzip -p "$work/themes.jar" "$copied")" \
    "$(without_our_change "$theme/login/field.ftl")"
  same "theme: the font is the one of the app" \
    "$(hash_of "$root/ui/src/design/fonts/archivo-latin.woff2")" "$(hash_of "$files/fonts/archivo-latin.woff2")"
  for language in de en; do
    if [[ $language == de ]]; then button=Anmelden; else button="Log in"; fi
    same "theme: the login page in $language" "form for the password" \
      "$(login_page "${pkce[@]}" -d "ui_locales=$language" -H 'Accept-Language: fr')"
    same "theme: the title in $language has the name of the app" "<title>$button - TEST-app</title>" \
      "$(tr '\n' ' ' <"$work/page" | grep -oE '<title>[^<]*</title>')"
    same "theme: the page in $language does not show the code name" 0 "$(seen_words | grep -ci docvault || true)"
  done
  for file in css/docvault.css css/tokens.css fonts/archivo-latin.woff2 img/favicon.svg; do
    same "theme: Keycloak gives $file" 200 "$(theme_file "$file")"
  done
  # The theme cannot change this header, so a weaker one comes from the realm or from a new Keycloak.
  same "theme: the CSP is the one of Keycloak" "frame-src 'self'; frame-ancestors 'self'; object-src 'none';" \
    "$(
      login_page "${pkce[@]}" -D "$work/head" >/dev/null
      tr -d '\r' <"$work/head" | sed -nE 's/^content-security-policy: //Ip' | tail -n 1
    )"
}

# As an operator does it for a realm that was made before it had our look (part 09, section 11.3).
test_older_realm() {
  local pkce=(-d "code_challenge=$(openssl rand -hex 32)" -d code_challenge_method=S256) name result=
  for name in keycloak.v2 docvault; do
    result+="$(jq -n --arg name "$name" '{loginTheme: $name}' | send_json -X PUT '') "
    login_page "${pkce[@]}" >/dev/null
    result+="$(grep -c 'css/docvault\.css' "$work/page" || true) "
  done
  same "theme: a realm that exists gets the look with one setting" "204 0 204 1 " "$result"
  compare_realm "theme: this change leaves each other setting of the file as it was"
}

theme_file() { # path below "resources". Prints the status. The page has the address of the folder
  local folder
  folder=$(grep -oE 'href="[^"]*/css/docvault\.css"' "$work/page" | head -n 1 | sed -E 's|^href="(https://[^/]*)?||; s|css/docvault\.css"$||')
  ask -o /dev/null -w '%{http_code}' "$address$folder$1"
}

test_log() {
  docker logs "$container" >"$work/log" 2>&1
  same "the log of Keycloak holds no secret, no password and no name of a user" "0 0" \
    "$(count_secrets "$work/log") $(grep -ci test-user "$work/log" || true)"
  # Keycloak does this by itself when an operator types a refused password. It also shows that the search works.
  same "the log of Keycloak names the user with a refused password" yes \
    "$(grep -qi test-refused "$work/log" && echo yes || echo no)"
}

# The privacy page of the app names these data (architecture.md, section 4.9). The rows stand in the
# database of Keycloak, so this stops the server and reads its file.
test_stored_login() {
  local jar=/opt/keycloak/lib/lib/main image
  login_page -d "code_challenge=$(openssl rand -hex 32)" -d code_challenge_method=S256 >/dev/null
  send_form -d username=test-user-1 -d password=TEST-wrong >/dev/null
  image=$(docker inspect -f '{{.Config.Image}}' "$container")
  mkdir "$work/db"
  docker stop --time 60 "$container" >/dev/null
  docker cp "$container:/opt/keycloak/data/h2/keycloakdb.mv.db" "$work/db/" >/dev/null
  docker run --rm --network none --user "$(id -u):0" --volume "$work/db:/db" --entrypoint bash "$image" -c "
    java -cp $jar/com.h2database.h2-*.jar org.h2.tools.Shell -url 'jdbc:h2:file:/db/keycloakdb;IFEXISTS=TRUE' \
      -user TEST -password TEST -sql \"CALL CSVWRITE('/db/rows',
        'SELECT RAWTOHEX(STRINGTOUTF8(CAST(DATA AS VARCHAR))) AS HEX, CREATED_ON, LAST_SESSION_REFRESH,
          (SELECT USERNAME FROM USER_ENTITY WHERE ID = USER_ID) AS NAME FROM OFFLINE_USER_SESSION');
      CALL CSVWRITE('/db/failures',
        'SELECT NUM_FAILURES, LAST_FAILURE, LAST_IP_FAILURE,
          (SELECT USERNAME FROM USER_ENTITY WHERE ID = USER_ID) AS NAME FROM LOGIN_FAILURE')\"" \
    >"$work/h2" 2>&1 || cat "$work/h2" >&2
  same "Keycloak stores the address, the times, the browser, the system and the device of an open login" \
    "typed name: no, address: yes, times: yes, Mobile Safari/18.5, iOS 18.5, iPhone" "$(stored_login)"
  same "Keycloak stores the number, the time and the address of the wrong passwords" \
    "number: 1, time: yes, address: yes" "$(stored_failures)"
}

stored_failures() { # reads the rows. Prints no address
  node -e '
    const lines = require("node:fs").readFileSync(process.argv[1], "utf8").trim().split("\n").slice(1);
    const rows = lines.map((line) => line.split(",").map((cell) => cell.replaceAll("\"", "")));
    const row = rows.find(([, , , name]) => name === "test-user-1");
    if (row === undefined) { console.log("no row of this user, but " + rows.length + " others"); process.exit(); }
    const [number, time, address] = row;
    const word = (isThere) => (isThere ? "yes" : "no");
    console.log("number: " + number + ", time: " + word(Date.now() - Number(time) < 600000) +
      ", address: " + word(/^[0-9a-f.:]{3,}$/i.test(address)));' "$work/db/failures" 2>&1
}

stored_login() { # reads the rows. Prints no address
  node -e '
    const lines = require("node:fs").readFileSync(process.argv[1], "utf8").trim().split("\n").slice(1);
    const rows = lines.map((line) => {
      const [data, start, last, name] = line.split(",").map((cell) => cell.replaceAll("\"", ""));
      return { ...JSON.parse(Buffer.from(data, "hex")), start: Number(start), last: Number(last), name };
    });
    const row = rows.find(({ name }) => name === "test-user-2");
    if (row === undefined) { console.log("no row of this login, but " + rows.length + " others"); process.exit(); }
    const device = JSON.parse(Buffer.from(row.notes.KC_DEVICE_NOTE ?? "e30=", "base64"));
    const word = (isThere) => (isThere ? "yes" : "no");
    console.log(["typed name: " + word(row.loginUsername), "address: " + word(row.ipAddress && device.ipAddress),
      "times: " + word(row.start > 0 && row.last >= row.start),
      device.browser, device.os + " " + device.osVersion, device.device].join(", "));' "$work/db/rows" 2>&1
}

plant() { # jq filter for the template, titles of all cases that must turn red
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

# Each case of the theme turns red in one of two runs. In the first, Keycloak cannot make a page.
plant_theme() {
  local bad=$work/theme
  cp -R "$theme" "$bad"
  # shellcheck disable=SC2016 # Keycloak reads this, and nobody gives the value.
  sed -i '4s/^/${TEST}/' "$bad/login/field.ftl"
  THEME=$bad plant . \
    "theme: the login page in de" \
    "theme: the login page in en" \
    "theme: a realm that exists gets the look with one setting"
  cp "$theme/login/field.ftl" "$bad/login/field.ftl"
  sed -i '3s/$/<b>TEST<\/b>/' "$bad/login/field.ftl"
  rm -r "$bad/login/resources"
  THEME=$bad KNOWN_PAGE=TEST FEATURES_OFF=persistent-user-sessions plant '.displayName = "docvault"
    | .bruteForceProtected = false
    | .scimApiEnabled = true
    | .ssoSessionMaxLifespan = 72000
    | .users = [{username: "service-account-docvault-accounts", enabled: true,
        serviceAccountClientId: "docvault-accounts", clientRoles: {"realm-management": ["view-users"]}}]
    | .clients[0].attributes["post.logout.redirect.uris"] = "https://TEST.invalid/"
    | .requiredActions += [{alias: "update_user_locale", name: "TEST", providerId: "update_user_locale", enabled: true, defaultAction: false, priority: 30}]
    | .browserSecurityHeaders.contentSecurityPolicy = "object-src '"'none'"';"' \
    "theme: the page that ours replaces is the one that we know" \
    "theme: our copy has only the change that we know" \
    "theme: the font is the one of the app" \
    "theme: the title in de has the name of the app" \
    "theme: the title in en has the name of the app" \
    "theme: the page in de does not show the code name" \
    "theme: the page in en does not show the code name" \
    "theme: Keycloak gives css/docvault.css" \
    "theme: Keycloak gives css/tokens.css" \
    "theme: Keycloak gives fonts/archivo-latin.woff2" \
    "theme: Keycloak gives img/favicon.svg" \
    "theme: the CSP is the one of Keycloak" \
    "logout: Keycloak sends the browser back to the app" \
    "logout: the cookies of an open login" \
    "logout: only this cookie of Keycloak stays" \
    "the realm has no second interface for users (SCIM)" \
    "our clients have no role of the admin API" \
    "Keycloak stores the number, the time and the address of the wrong passwords" \
    "logout: it holds an ID, and not the one of the ended login" \
    "logout: it opens nothing" \
    "logout after two login pages: they open nothing" \
    "logout after an unused fresh login: they open nothing" \
    "logout after a login without a password: only these two cookies of Keycloak stay" \
    "logout after a login without a password: an ID of the ended login or a new one" \
    "logout after a login without a password: they open nothing" \
    "login: the realm has no action that stores a language for the person" \
    "Keycloak stores the address, the times, the browser, the system and the device of an open login"
}

make_files
if [[ -z ${FAULT:-} ]]; then test_refusals; fi
test_fill
started=no
if start_keycloak; then started=yes; fi
same "Keycloak starts with the realm" yes "$started"
if [[ $started == yes ]]; then
  test_import
  test_users
  test_service_clients
  test_password_grant
  test_tokens
  test_login
  test_logout
  test_more_login_pages
  test_theme
  test_older_realm
  test_accounts_right
  test_log
  test_stored_login
fi
if [[ -z ${FAULT:-} && $red -eq 0 ]]; then
  plant '.clients[2].protocolMappers = .clients[1].protocolMappers
    | .clients[4].authorizationSettings.policies[0].config.clients = "[\"docvault-runner\"]"
    | del(.clients[3], .directGrantFlow, .clients[1].protocolMappers, .clients[0].attributes["pkce.code.challenge.method"])
    | .clients[0].redirectUris = ["https://@PUBLIC_HOST_PORT@/*"]
    | .clients[0].defaultClientScopes += ["email"]
    | .authenticationFlows[1].authenticationExecutions[1].requirement = "DISABLED"
    | .requiredActions[0].defaultAction = false
    | .registrationAllowed = true
    | .passwordPolicy = "notUsername(undefined)"
    | .eventsListeners = ["jboss-logging"]' \
    "the default role holds no other role" \
    "a password of the list and a short one are refused" \
    "a new user must set up the second factor" \
    "docvault-runner: audience, role and life of its token" \
    "docvault-accounts: its token holds no role" \
    "docvault-web: the id token holds the name and the login name, and no email" \
    "docvault-web: the access token holds the name and the login name, and no email" \
    "docvault-runner cannot delete a user, docvault-accounts can" \
    "what docvault-accounts can and cannot do" \
    "a user who is gone is told from a missing right" \
    "test request: a user who is gone" \
    "test request: a second permission refuses one user" \
    "test request: a user who is there and whom the service may delete" \
    "admin-cli gets no token for the right password" \
    "login: without PKCE it is refused" \
    "login: another address is refused" \
    "login: nobody can register" \
    "login: the right password alone opens nothing" \
    "the log of Keycloak holds no secret, no password and no name of a user"
  plant_theme
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]

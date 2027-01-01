#!/usr/bin/env bash
# Cases for the right of docvault-accounts: it deletes the user of Keycloak at the end of an account
# deletion (part 09, section 11.1). ci/test-keycloak-realm.sh reads this file and has the functions
# "same", "bearer", "admin", "user" and "make_user". The others are in ci/keycloak-login.sh.
# shellcheck disable=SC2154 # "address" is set there after the start of Keycloak.
set -euo pipefail

work=${work:?set by ci/test-keycloak-realm.sh}

# Title, method, path below the realm, body. ID is a new TEST- user, ROLE is the ID of "operator".
rights_list='
list the users|GET|/users|
count the users|GET|/users/count|
read a user|GET|/users/ID|
read the credentials of a user|GET|/users/ID/credentials|
read the logins of a user|GET|/users/ID/sessions|
read the rights of a user|GET|/users/ID/role-mappings|
read the login events|GET|/events|
read the realm|GET||
read the clients|GET|/clients|
make a client|POST|/clients|{"clientId": "TEST-client"}
make a user an operator|POST|/users/ID/role-mappings/realm|[{"id": "ROLE", "name": "operator"}]
act as a user|POST|/users/ID/impersonation|
make a user|POST|/users|{"username": "NAME"}
end the logins of a user|POST|/users/ID/logout|
reset a password|PUT|/users/ID/reset-password|{"type": "password", "value": "TEST-new-password"}
set a password with other data|PUT|/users/ID|{"credentials": [{"type": "password", "value": "TEST-other-password"}]}
block a user|PUT|/users/ID|{"enabled": false}
end the wait after wrong passwords|DELETE|/attack-detection/brute-force/users|
delete a user|DELETE|/users/ID|
delete a user again|DELETE|/users/ID|
make a user without a name|POST|/users|{}'

as_client() { # client, curl option..., path below the realm. Prints the status
  local secret=oidc_accounts
  if [[ $1 == docvault-runner ]]; then secret=oidc_runner; fi
  bearer docvault "$1" "$secret"
  ask -H "@$work/bearer" -o /dev/null -w '%{http_code}' "${@:2:$#-2}" "$address/admin/realms/docvault${!#}"
}

new_user() { # name. Prints the ID
  make_user "$1" "$work/secrets/password" >/dev/null
  user "$1" .id
}

rights_of() { # client. Prints the status and the title of each request
  local id role title method path body
  id=$(new_user "test-for-${1,,}")
  role=$(admin /roles/operator | jq -r .id)
  while IFS='|' read -r title method path body; do
    if [[ -z $title ]]; then continue; fi
    body=${body/ROLE/"$role"}
    body=${body/NAME/"test-made-by-${1,,}"}
    echo "$(as_client "$1" -X "$method" -H 'Content-Type: application/json' -d "$body" "${path/ID/"$id"}") $title"
  done <<<"$rights_list"
}

user_without_name() { # client. Prints the status. Nobody is made
  as_client "$1" -X POST -H 'Content-Type: application/json' -d '{}' /users
}

# The account of a new client gets a role of "realm-management". Since 26.7.1 the admin API ignores a role that
# is only in the token.
give_role() { # client, ID of "realm-management", role
  local client account
  client=$(admin "/clients?clientId=$1" | jq -r '.[0].id')
  account=$(admin "/clients/$client/service-account-user" | jq -r .id)
  admin "/clients/$2/roles/$3" | jq '[{id, name}]' | send_json -X POST "/users/$account/role-mappings/clients/$2" >/dev/null
}

# A client like docvault-accounts whose account has one role that is made of others. It shows that the
# search for the roles finds one.
planted_admin_role() {
  make_client TEST-admin-roles
  give_role TEST-admin-roles "$(admin '/clients?clientId=realm-management' | jq -r '.[0].id')" view-users
  admin_roles TEST-admin-roles
}

# It has the scope for the admin API and may use each role of its account, so only the role decides.
make_client() { # name
  jq --arg name "$1" '.clients[1] | .clientId = $name | .secret = $secret
      | del(.protocolMappers[1]) | .fullScopeAllowed = true
      | .defaultClientScopes += ["kc-admin-api"]' \
    --rawfile secret "$work/secrets/oidc_accounts" "$work/realm/realm-docvault.json" |
    send_json -X POST /clients >/dev/null
}

# A client with each role of "realm-management", one after the other. Prints the roles that can delete.
roles_that_delete() {
  local realm_management role id=
  realm_management=$(admin '/clients?clientId=realm-management' | jq -r '.[0].id')
  for role in $(admin "/clients/$realm_management/roles" | jq -r '.[].name' | sort); do
    make_client "TEST-$role"
    give_role "TEST-$role" "$realm_management" "$role"
    if [[ -z $id ]]; then id=$(new_user "test-for-role-$role"); fi
    if [[ $(as_client "TEST-$role" -X DELETE "/users/$id") == 204 ]]; then
      echo "$role"
      id=
    fi
  done
}

# The roles of the admin API that the account of a client has, also those inside of another role.
admin_roles() { # client...
  local client realm_management account
  realm_management=$(admin '/clients?clientId=realm-management' | jq -r '.[0].id')
  for client in "$@"; do
    account=$(admin "/clients/$(admin "/clients?clientId=$client" | jq -r '.[0].id')/service-account-user" | jq -r .id)
    echo "$client $(admin "/users/$account/role-mappings/clients/$realm_management/composite" | jq -c 'map(.name) | sort')"
  done
}

# "realm-admin" is a role made of all others. Keycloak refuses to take a part out of it (403). So
# one client gets all its parts without "manage-users", and then this one too. Prints what is missing in
# "realm-admin", and the status of a deletion before and after.
parts_of_realm_admin() {
  local realm_management id role
  realm_management=$(admin '/clients?clientId=realm-management' | jq -r '.[0].id')
  id=$(new_user test-for-parts)
  admin "/clients/$realm_management/roles" | jq -r '.[].name' | grep -vx realm-admin | LC_ALL=C sort >"$work/roles"
  admin "/clients/$realm_management/roles/realm-admin/composites" | jq -r '.[].name' | LC_ALL=C sort >"$work/parts"
  make_client TEST-parts
  while read -r role; do give_role TEST-parts "$realm_management" "$role" </dev/null; done < <(grep -vx manage-users "$work/parts")
  echo "$(grep -cx manage-users "$work/parts") $(LC_ALL=C comm -3 "$work/roles" "$work/parts" | wc -l)" \
    "$(as_client TEST-parts -X DELETE "/users/$id")" \
    "$(give_role TEST-parts "$realm_management" manage-users && as_client TEST-parts -X DELETE "/users/$id")"
}

make_operator() { # name of the user. Prints the status
  admin /roles/operator | jq '[{id, name}]' | send_json -X POST "/users/$(user "$1" .id)/role-mappings/realm"
}

# Without a secret, Keycloak refuses each login of a client. The first answer shows that it tells of one.
has_secret() { admin "/clients?clientId=$1" | jq -r '.[0] | .secret != null'; } # client

# Sets a password and adds an own second factor. Then the thief logs in as this user.
take_over() { # name of the user. Prints what the browser of the thief shows
  local id code choice
  id=$(user "$1" .id)
  printf 'TEST-%s' "$(openssl rand -hex 16)" >"$work/thief"
  jq -n --rawfile secret "$work/thief" '{credentials: [{type: "password", value: $secret},
      {type: "otp", secretData: ({value: $secret} | tojson),
       credentialData: ({subType: "totp", digits: 6, counter: 0, period: 30, algorithm: "HmacSHA1"} | tojson)}]}' >"$work/new-login"
  as_client docvault-accounts -X PUT -H 'Content-Type: application/json' -d "@$work/new-login" "/users/$id" >/dev/null
  printf 'name="totpSecret" value="%s"' "$(<"$work/thief")" >"$work/page"
  code=$(one_time_code)
  login_page -d "code_challenge=$(openssl rand -hex 32)" -d code_challenge_method=S256 >/dev/null
  send_form -d "username=$1" --data-urlencode "password@$work/thief" >/dev/null
  # The page offers both second factors of the user. The one of the thief is the last.
  choice=$(sed -nE "s/.*toggleOTP\([0-9]+, *'([^']+)'.*/\1/p" "$work/page" | tail -n 1)
  send_form -d "otp=$code" -d "selectedCredentialId=$choice"
}

# The test request of the service: it ends the wait after wrong passwords of one user. Keycloak looks at the
# right for this user, or for all users when it does not know the ID.
ask_right() { # client, ID. Prints the status
  as_client "$1" -X DELETE "/attack-detection/brute-force/users/$2"
}

# Prints the answers to the deletion, to the same one again, and to the test request after it.
proof_for_gone_user() {
  local id
  id=$(new_user test-for-gone)
  echo "$(as_client docvault-accounts -X DELETE "/users/$id") $(as_client docvault-accounts -X DELETE "/users/$id")" \
    "$(ask_right docvault-accounts "$id")"
}

# The client with the role "view-realm" may ask the admin API, and docvault-runner may not. Prints the
# answers for a user who is there and for one who is gone.
proof_without_right() {
  local id client
  id=$(new_user test-for-no-right)
  for client in TEST-view-realm docvault-runner; do
    echo "$client $(ask_right "$client" "$id") $(ask_right "$client" 00000000-0000-4000-8000-000000000001)"
  done
}

# The test request does not delete the user, and the service can still do it.
proof_for_user_who_is_there() {
  local id
  id=$(new_user test-for-there)
  echo "$(ask_right docvault-accounts "$id") $([[ $(user test-for-there .id) == "$id" ]] && echo there || echo gone)" \
    "$(as_client docvault-accounts -X DELETE "/users/$id")"
}

make_part() { # kind in the rules of the admin API, its JSON. Prints the ID
  admin -X POST -H 'Content-Type: application/json' -d "$2" "/clients/$rules/authz/resource-server/$1" | jq -r .id
}

refuse_scope() { # title, scope, user or nothing for all users. Prints the ID of a permission that refuses it
  make_part permission/scope "$(jq -n --arg title "$1" --arg scope "$2" --arg user "${3:-}" --arg policy "$policy" \
    '{name: $title, resourceType: "Users", scopes: [$scope], policies: [$policy]}
      + if $user == "" then {} else {resources: [$user]} end')"
}

take_back() { # ID of a permission. Prints the status. Keycloak deletes it with its only user
  admin -X DELETE -o /dev/null -w '%{http_code}' "/clients/$rules/authz/resource-server/permission/scope/$1"
}

set_password() { # ID of a user. Prints the status
  as_client docvault-accounts -X PUT -H 'Content-Type: application/json' -d '{"type": "password", "value": "TEST-new-password"}' \
    "/users/$1/reset-password"
}

# An operator adds a second permission that refuses one scope for one user. Prints the scope, if the permission
# was made, and the answers to a new password, to the test request, to the deletion, and to "make a user
# without a name". Then the permission goes, and the last answer is the one to the deletion. The test request
# and the first deletion must always agree. The last line is a permission for all users.
proof_with_second_permission() { # scope...
  local id client rules policy permission scope
  rules=$(admin '/clients?clientId=admin-permissions' | jq -r '.[0].id')
  client=$(admin '/clients?clientId=docvault-accounts' | jq -r '.[0].id')
  policy=$(make_part policy/client "$(jq -n --arg client "$client" \
    '{name: "TEST-not-this-client", logic: "NEGATIVE", clients: [$client]}')")
  for scope in "$@"; do
    id=$(new_user "test-for-refused-$scope")
    permission=$(refuse_scope "TEST-refuse-$scope" "$scope" "$id")
    echo "$scope: $(is_id "$permission") $(set_password "$id") $(ask_right docvault-accounts "$id")" \
      "$(as_client docvault-accounts -X DELETE "/users/$id") $(user_without_name docvault-accounts)" \
      "$(take_back "$permission") $(as_client docvault-accounts -X DELETE "/users/$id")"
  done
  id=$(new_user test-for-refused-all)
  permission=$(refuse_scope TEST-refuse-all reset-password)
  echo "reset-password of all: $(is_id "$permission") $(set_password "$id") $(ask_right docvault-accounts "$id")" \
    "$(as_client docvault-accounts -X DELETE "/users/$id") $(user_without_name docvault-accounts) $(take_back "$permission")"
}

# The first list decides what the service may use, and what the risk list of docs/policies says.
test_accounts_right() {
  local start=$SECONDS
  same "our clients have no role of the admin API" 'docvault-accounts []
docvault-runner []
TEST-admin-roles ["query-groups","query-users","view-users"]' \
    "$(admin_roles docvault-accounts docvault-runner)
$(planted_admin_role)"
  same "what docvault-accounts can and cannot do" "403 list the users
403 count the users
403 read a user
403 read the credentials of a user
403 read the logins of a user
403 read the rights of a user
403 read the login events
403 read the realm
403 read the clients
403 make a client
403 make a user an operator
403 act as a user
201 make a user
204 end the logins of a user
204 reset a password
204 set a password with other data
204 block a user
204 end the wait after wrong passwords
204 delete a user
403 delete a user again
400 make a user without a name" "$(rights_of docvault-accounts | tee "$work/rights")"
  # A new name here is a new way to delete a user. Read what the role is before you write it down.
  same "only these roles of Keycloak can delete a user" "manage-users realm-admin" "$(roles_that_delete | paste -sd ' ' -)"
  same "realm-admin holds manage-users and each other role, and the others together cannot do it" "1 0 403 204" \
    "$(parts_of_realm_admin)"
  # The client with the role "view-realm" may ask the admin API, and docvault-runner may not.
  same "a user who is gone is told from a missing right" "400 403 401" \
    "$(user_without_name docvault-accounts) $(user_without_name TEST-view-realm) $(user_without_name docvault-runner)"
  same "test request: a user who is gone" "204 403 204" "$(proof_for_gone_user)"
  same "test request: a missing right, for a user who is there and for one who is gone" "TEST-view-realm 403 403
docvault-runner 401 401" "$(proof_without_right)"
  same "test request: a second permission refuses one user" "manage: yes 403 403 403 400 204 204
reset-password: yes 403 204 204 400 404 403
view: yes 204 204 204 400 404 403
impersonate: yes 204 204 204 400 404 403
map-roles: yes 204 204 204 400 404 403
manage-group-membership: yes 204 204 204 400 404 403
reset-password of all: yes 403 403 403 400 204" \
    "$(proof_with_second_permission manage reset-password view impersonate map-roles manage-group-membership)"
  same "test request: a user who is there and whom the service may delete" "204 there 204" "$(proof_for_user_who_is_there)"
  same "the role manage-users can do more" "200 list the users
200 count the users
200 read a user
200 read the credentials of a user
200 read the logins of a user
200 read the rights of a user
200 read the realm
204 make a user an operator
404 delete a user again" \
    "$(rights_of TEST-manage-users | grep -vxF -f "$work/rights")"
  same "a thief who knows the ID and the name can take over a login, also of an operator" "204 code for the app" \
    "$(make_operator test-user-2) $(take_over test-user-2)"
  same "nobody gets a token of the client that holds the right" "true false unauthorized_client" \
    "$(has_secret docvault-web) $(has_secret admin-permissions) $(ask -d client_id=admin-permissions -d client_secret= -d grant_type=client_credentials \
      "$address/realms/docvault/protocol/openid-connect/token" | jq -r .error)"
  echo "     the cases for docvault-accounts took $((SECONDS - start)) s"
}

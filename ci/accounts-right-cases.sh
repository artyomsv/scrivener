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

# The account of a new client gets a role of "realm-management". Since 26.8 the admin API ignores a role that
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

# "realm-admin" is a role made of all others. Without "manage-users" inside, its client may not delete a user.
# Prints the status of a deletion without it and with it again.
realm_admin_without_manage_users() {
  local realm_management id method
  realm_management=$(admin '/clients?clientId=realm-management' | jq -r '.[0].id')
  id=$(new_user test-for-realm-admin)
  admin "/clients/$realm_management/roles/manage-users" | jq '[{id, name}]' >"$work/role"
  for method in DELETE POST; do
    send_json -X "$method" "/clients/$realm_management/roles/realm-admin/composites" <"$work/role"
    echo " $method"
    admin "/clients/$realm_management/roles/realm-admin/composites" | jq -c 'map(.name) | sort'
    jq -c . "$work/role"
    token docvault TEST-realm-admin oidc_accounts -d grant_type=client_credentials | claims '.resource_access'
    as_client TEST-realm-admin -X DELETE "/users/$id"
    echo
  done | paste -sd ' ' -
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
  same "realm-admin can do it only because it holds manage-users" "403 204" "$(realm_admin_without_manage_users)"
  # The client with the role "view-realm" may ask the admin API, and docvault-runner may not.
  same "a user who is gone is told from a missing right" "400 403 401" \
    "$(user_without_name docvault-accounts) $(user_without_name TEST-view-realm) $(user_without_name docvault-runner)"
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

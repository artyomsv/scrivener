#!/usr/bin/env bash
# Fills the placeholders of the realm template (docs/spec/09-build-deploy-operate.md, section 11) and
# writes realm-docvault.json with the mode 600 into the folder DOCVAULT_REALM_DIR. The file holds three
# client secrets, so only Keycloak may get it. It runs in the image ops-tools, and in
# the local stack in the image of Keycloak (deploy/keycloak/start.sh).
# DOCVAULT_PUBLIC_HOST_PORT is the address of the app, for example app.localhost:8443. DOCVAULT_BRAND_NAME
# is the name of the app that the login pages and the authenticator app of the user show. Without it they
# show the neutral word "App", because a missing name must not stop the login. The secrets are
# files in the folder DOCVAULT_SECRETS. It prints names, never a value.
set -euo pipefail
umask 077

: "${DOCVAULT_PUBLIC_HOST_PORT:?}" "${DOCVAULT_REALM_DIR:?}"
secrets=${DOCVAULT_SECRETS:-/run/secrets}
folder=$(dirname "${BASH_SOURCE[0]}")
template=$folder/realm-docvault.json
# In the repository the template is in another folder than in the image.
if [[ ! -e $template ]]; then template=$folder/../keycloak/realm-docvault.json; fi
target=$DOCVAULT_REALM_DIR/realm-docvault.json

fail() {
  echo "keycloak-realm.sh: $*" >&2
  exit 1
}

[[ $DOCVAULT_PUBLIC_HOST_PORT =~ ^[a-z0-9]([a-z0-9.-]*[a-z0-9])?(:[0-9]{1,5})?$ ]] ||
  fail "DOCVAULT_PUBLIC_HOST_PORT is not a host with an optional port"
if [[ -z ${DOCVAULT_BRAND_NAME:-} ]]; then
  echo 'keycloak-realm.sh: DOCVAULT_BRAND_NAME is missing, so the login pages show "App"' >&2
  DOCVAULT_BRAND_NAME=App
fi
# The name stands in JSON and in HTML, and Keycloak replaces ${...} in this file.
refused='["\<>&{}$@]|[[:cntrl:]]'
[[ ${#DOCVAULT_BRAND_NAME} -le 60 && ! $DOCVAULT_BRAND_NAME =~ $refused ]] ||
  fail 'DOCVAULT_BRAND_NAME has more than 60 letters, or one of " \ < > & { } $ @'
realm=$(<"$template")
realm=${realm//@BRAND_NAME@/"$DOCVAULT_BRAND_NAME"}
realm=${realm//@PUBLIC_HOST_PORT@/"$DOCVAULT_PUBLIC_HOST_PORT"}
for name in oidc_web oidc_runner oidc_accounts; do
  [[ -s $secrets/$name ]] || fail "$secrets/$name is missing or empty"
  value=$(<"$secrets/$name")
  # These letters need no change in JSON.
  [[ $value =~ ^[A-Za-z0-9_-]{32,}$ ]] || fail "$secrets/$name needs 32 or more letters, digits, - or _"
  realm=${realm//"@${name^^}@"/"$value"}
done
if [[ $realm =~ @[A-Z_]+@ ]]; then fail "nobody fills ${BASH_REMATCH[0]}"; fi

# Keycloak never sees a half file.
new=$(mktemp "$DOCVAULT_REALM_DIR/new.XXXXXX")
trap 'rm -f "$new"' EXIT
printf '%s\n' "$realm" >"$new"
mv "$new" "$target"
echo "keycloak-realm.sh: wrote $target"

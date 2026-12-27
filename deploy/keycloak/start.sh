#!/usr/bin/env bash
# Starts Keycloak in the local stack (docs/spec/09-build-deploy-operate.md, section 11). It runs in the
# image of Keycloak. All that this script writes is in /tmp, which is in memory. The chart also uses it
# and gives the address of its database in DOCVAULT_DB_ADDRESS.
set -euo pipefail
umask 077

folder=$(dirname "${BASH_SOURCE[0]}")
secrets=/run/secrets
image=/opt/keycloak
home=/tmp/keycloak
database=${DOCVAULT_DB_ADDRESS:-postgres.localhost:5432}

# At the start, Keycloak writes its program again for the settings below. The root is read-only, and
# the user can have any ID. So this part is a copy, and the large libraries are only links.
mkdir -p "$home"/{bin,conf/truststores,data/import,data/password-blacklists,lib,themes}
cp "$image/bin/kc.sh" "$home/bin/"
cp -R "$image"/lib/{app,quarkus,quarkus-run.jar} "$home/lib/"
ln -s "$image/lib/lib" "$home/lib/lib"
ln -s "$image/providers" "$home/"
# The own themes of Keycloak are in its libraries.
cp -R "$folder/theme/docvault" "$home/themes/"

# For the logout, Keycloak calls the app.
cp "$secrets/tls_ca" "$home/conf/truststores/ca.pem"
ln -s "$folder/refused-passwords.txt" "$home/data/password-blacklists/"
DOCVAULT_REALM_DIR=$home/data/import bash "$folder/../ops/keycloak-realm.sh"

# In a file, because other processes can see the words of a command and its environment.
# The first account is a client and no person: a person would need a second factor. The log shows no
# name of a user. Without its last three settings, Keycloak writes the name after a refused password
# and after a failed login in the realm "master".
cat >"$home/conf/keycloak.conf" <<CONF
db=postgres
db-url=jdbc:postgresql://$database/keycloak?sslmode=verify-full&sslrootcert=$secrets/tls_ca
db-username=keycloak
db-password=$(<"$secrets/db_keycloak")
db-pool-max-size=20
cache=local
bootstrap-admin-client-id=docvault-setup
bootstrap-admin-client-secret=$(<"$secrets/keycloak_admin")
https-port=8444
https-certificate-file=$secrets/tls_keycloak_crt
https-certificate-key-file=$secrets/tls_keycloak_key
log-level=WARN,org.keycloak.services.resources.admin:ERROR
spi-events-listener--jboss-logging--success-level=debug
spi-events-listener--jboss-logging--error-level=debug
CONF
exec sh "$home/bin/kc.sh" start --import-realm

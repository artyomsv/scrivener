#!/usr/bin/env bash
# Prepares the empty storage of the local stack (docs/spec/09-build-deploy-operate.md, section 10.1):
# the databases docvault and keycloak with their roles, and the buckets. It makes only what is
# missing, so it can be repeated. It runs in the image ops-tools.
# PostgreSQL: the superuser, with the PG* variables of libpq. S3: DOCVAULT_S3_ENDPOINT and the key
# "admin"; RCLONE_CA_CERT is the CA. DOCVAULT_S3_BUCKET_VAULT and ..._CONTROL: other names after a restore.
# The passwords are files in the folder DOCVAULT_SECRETS.
set -euo pipefail
umask 077

: "${PGHOST:?}" "${PGUSER:?}" "${DOCVAULT_S3_ENDPOINT:?}"
secrets=${DOCVAULT_SECRETS:-/run/secrets}
folder=$(dirname "${BASH_SOURCE[0]}")
# The last two are the backup place and the place of the copied delete list, only here on the same
# storage (section 20.3).
buckets=("${DOCVAULT_S3_BUCKET_VAULT:-vault}" corpus "${DOCVAULT_S3_BUCKET_CONTROL:-control}" backup backup-control)

fail() {
  echo "db-init.sh: $*" >&2
  exit 1
}

# In the repository the file is in another folder than in the image.
# shellcheck source=deploy/postgres/passwords.sh
. "$folder/passwords.sh"

# Both tools read their secret from a file, so no secret is in a variable of the environment.
write_logins() {
  export PGPASSFILE=/tmp/pgpass RCLONE_CONFIG=/tmp/rclone.conf
  printf '*:*:*:%s:%s\n' "$PGUSER" "$(sed 's/[\\:]/\\&/g' "$secrets/db_superuser")" >"$PGPASSFILE"
  cat >"$RCLONE_CONFIG" <<CONF
[s3]
type = s3
provider = SeaweedFS
endpoint = $DOCVAULT_S3_ENDPOINT
access_key_id = admin
secret_access_key = $(cat "$secrets/s3_admin")
CONF
}

# Keycloak owns its database and cannot connect to docvault: 01-roles.sh takes that right from PUBLIC.
# The same holds for its backup role, which may read all data where it can connect.
make_databases() {
  PGDATABASE=postgres run_sql <<'SQL'
SET client_min_messages = warning;
SELECT format('CREATE ROLE %I', name)
  FROM unnest(ARRAY['keycloak', 'keycloak_backup']) AS name
 WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = name)
\gexec
ALTER ROLE keycloak        LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS;
ALTER ROLE keycloak_backup LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS;
GRANT pg_read_all_data TO keycloak_backup;
SELECT 'CREATE DATABASE docvault'
 WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'docvault')
\gexec
SELECT 'CREATE DATABASE keycloak OWNER keycloak'
 WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'keycloak')
\gexec
REVOKE ALL ON DATABASE keycloak FROM PUBLIC;
GRANT CONNECT ON DATABASE keycloak TO keycloak_backup;
SQL
}

make_buckets() {
  local bucket there
  there=$(rclone lsf --dirs-only s3:)
  for bucket in "${buckets[@]}"; do
    if grep -qxF "$bucket/" <<<"$there"; then continue; fi
    rclone mkdir "s3:$bucket"
    echo "bucket $bucket: made"
  done
}

for name in db_superuser db_keycloak db_keycloak_backup s3_admin; do
  [[ -s $secrets/$name ]] || fail "$secrets/$name is missing or empty"
done
write_logins
make_databases
PGDATABASE=docvault "$folder/01-roles.sh"
PGDATABASE=keycloak ensure_password keycloak "$secrets/db_keycloak"
PGDATABASE=keycloak ensure_password keycloak_backup "$secrets/db_keycloak_backup"
make_buckets
echo "db-init.sh: the databases, roles and buckets are ready"

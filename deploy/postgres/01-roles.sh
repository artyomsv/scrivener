#!/usr/bin/env bash
# Makes the five database roles (docs/spec/02-data-model.md, section 2). Can be repeated.
# It connects as the superuser with the PG* variables of libpq. PGDATABASE is the database that
# gets the rights. The passwords are the files db_migrate, db_app, db_worker, db_logclean and
# db_backup in the folder DOCVAULT_SECRETS. No password is in an argument or in the output.
set -euo pipefail

: "${PGDATABASE:?name of the database}"
secrets=${DOCVAULT_SECRETS:-/run/secrets}
roles=(migrate app worker logclean backup)

fail() {
  echo "01-roles.sh: $*" >&2
  exit 1
}

# shellcheck source=deploy/postgres/passwords.sh
. "$(dirname "$0")/passwords.sh"

make_roles() {
  run_sql <<'SQL'
SET client_min_messages = warning;
BEGIN;
SELECT format('CREATE ROLE %I', name)
  FROM unnest(ARRAY['docvault_migrate', 'docvault_app', 'docvault_worker', 'docvault_logclean',
                    'docvault_backup']) AS name
 WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = name)
\gexec
ALTER ROLE docvault_migrate  LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS;
ALTER ROLE docvault_app      LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS NOINHERIT;
ALTER ROLE docvault_worker   LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS NOINHERIT;
ALTER ROLE docvault_logclean LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS NOINHERIT;
ALTER ROLE docvault_backup   LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE BYPASSRLS;
GRANT pg_read_all_data TO docvault_backup;

REVOKE ALL ON DATABASE :"DBNAME" FROM PUBLIC;
GRANT CONNECT ON DATABASE :"DBNAME"
   TO docvault_migrate, docvault_app, docvault_worker, docvault_logclean, docvault_backup;
GRANT CREATE ON DATABASE :"DBNAME" TO docvault_migrate;
REVOKE ALL ON SCHEMA public FROM PUBLIC;

ALTER ROLE docvault_app    SET statement_timeout = '15s';
ALTER ROLE docvault_app    SET lock_timeout = '5s';
ALTER ROLE docvault_app    SET idle_in_transaction_session_timeout = '30s';
ALTER ROLE docvault_worker SET statement_timeout = '15s';
ALTER ROLE docvault_worker SET lock_timeout = '5s';
ALTER ROLE docvault_worker SET idle_in_transaction_session_timeout = '30s';
COMMIT;
SQL
}

for role in "${roles[@]}"; do
  [ -s "$secrets/db_$role" ] || fail "$secrets/db_$role is missing or empty"
done

make_roles

for role in "${roles[@]}"; do
  ensure_password "docvault_$role" "$secrets/db_$role"
done
echo "01-roles.sh: the five roles are ready"

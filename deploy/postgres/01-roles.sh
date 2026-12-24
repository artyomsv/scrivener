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

run_sql() {
  psql -X -q -w -v ON_ERROR_STOP=1 -v VERBOSITY=terse "$@"
}

logs_in() { # role, password
  PGPASSWORD=$2 psql -X -q -w -U "docvault_$1" -c 'SELECT 1' >/dev/null 2>&1
}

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

# psql reads the file itself. The server must not log the statement, whatever its settings are.
set_password() { # role
  PASSWORD_FILE=$secrets/db_$1 run_sql -v role="docvault_$1" <<'SQL'
SET log_statement = 'none';
SET log_min_duration_statement = -1;
SET log_min_error_statement = panic;
SET password_encryption = 'scram-sha-256';
\set password `cat "$PASSWORD_FILE"`
ALTER ROLE :"role" PASSWORD :'password';
SQL
}

for role in "${roles[@]}"; do
  [ -s "$secrets/db_$role" ] || fail "$secrets/db_$role is missing or empty"
done

make_roles

# A new password is set only when the old one does not work, so a second run changes nothing.
for role in "${roles[@]}"; do
  password=$(cat "$secrets/db_$role")
  if ! logs_in "$role" "$password"; then
    set_password "$role"
    logs_in "$role" "$password" || fail "docvault_$role cannot log in"
    echo "docvault_$role: password set"
  fi
  if logs_in "$role" "$password-wrong"; then
    fail "the server lets docvault_$role in with a wrong password"
  fi
done
echo "01-roles.sh: the five roles are ready"

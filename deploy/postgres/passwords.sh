#!/usr/bin/env bash
# Functions for the passwords of database roles. 01-roles.sh and deploy/ops/db-init.sh read this
# file. They set the PG* variables of libpq and have a function "fail".
# No password is in an argument, in the output or in the log of the server.
set -euo pipefail

run_sql() { # option of psql...
  psql -X -q -w -v ON_ERROR_STOP=1 -v VERBOSITY=terse "$@"
}

logs_in() { # role, password
  PGPASSWORD=$2 psql -X -q -w -U "$1" -c 'SELECT 1' >/dev/null 2>&1
}

# psql reads the file itself. The server must not log the statement, whatever its settings are.
set_password() { # role, file
  PASSWORD_FILE=$2 run_sql -v role="$1" <<'SQL'
SET log_statement = 'none';
SET log_min_duration_statement = -1;
SET log_min_error_statement = panic;
SET password_encryption = 'scram-sha-256';
\set password `cat "$PASSWORD_FILE"`
ALTER ROLE :"role" PASSWORD :'password';
SQL
}

# Sets a password only when the one of the file does not work, so a second run changes nothing.
ensure_password() { # role, file
  local password
  password=$(cat "$2")
  if ! logs_in "$1" "$password"; then
    set_password "$1" "$2"
    logs_in "$1" "$password" || fail "$1 cannot log in"
    echo "$1: password set"
  fi
  if logs_in "$1" "$password-wrong"; then
    fail "the server lets $1 in with a wrong password"
  fi
}

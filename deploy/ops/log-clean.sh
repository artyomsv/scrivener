#!/usr/bin/env bash
# Deletes the old lines of the access log (docs/spec/09-build-deploy-operate.md, section 10.1). It runs once a
# day as docvault_logclean. Which lines are old stands only in the database, in the policy "old_rows"
# (part 02, section 7.3). So this script has no setting for it, and the role sees no newer line.
# PostgreSQL: PGHOST, PGPORT and PGSSLROOTCERT. The password is the file db_logclean in DOCVAULT_SECRETS.
# Output: the number of deleted lines. An error is a fixed code and never a message of a tool.
set -euo pipefail
umask 077

secrets=${DOCVAULT_SECRETS:-/run/secrets}

fail() {
  echo "log-clean.sh: $*" >&2
  exit 1
}

for name in PGHOST PGSSLROOTCERT; do
  [[ -n ${!name:-} ]] || fail config_not_valid "$name"
done
[[ -s $secrets/db_logclean ]] || fail config_not_valid db_logclean

# psql reads the password from a file in memory, so it is in no variable of the environment.
export PGPASSFILE=/tmp/pgpass
printf '*:*:docvault:docvault_logclean:%s\n' "$(sed 's/[\\:]/\\&/g' "$secrets/db_logclean")" >"$PGPASSFILE"
# Not settings: no value of the environment changes the role or makes the check of the certificate weaker.
# The policy counts 12 months in the time zone of the connection, so this is fixed too.
export PGUSER=docvault_logclean PGDATABASE=docvault PGSSLMODE=verify-full PGTZ=UTC PGOPTIONS=

answer=$(psql -X -w -c 'DELETE FROM audit.access_log' 2>/dev/null) || fail delete_failed
[[ $answer =~ ^DELETE\ ([0-9]+)$ ]] || fail delete_failed
echo "log-clean.sh: deleted ${BASH_REMATCH[1]}"

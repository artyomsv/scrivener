#!/usr/bin/env bash
# The backup job, step 1 (docs/spec/09-build-deploy-operate.md, section 20.2): sends the dumps of the
# databases docvault and keycloak, locked with the public key, to the backup place. Both stand in one
# folder with the ID of the run. The other steps come later, so it writes no status file yet.
# PostgreSQL: PGHOST and PGSSLROOTCERT. Backup place: DOCVAULT_BACKUP_S3_*; RCLONE_CA_CERT is the CA
# when it is not a public one. The passwords and the public key are files in DOCVAULT_SECRETS.
# Output: the ID of the run and the hashes. An error is a fixed code and never a message of a tool.
set -euo pipefail
umask 077

secrets=${DOCVAULT_SECRETS:-/run/secrets}
folder=$(dirname "${BASH_SOURCE[0]}")

fail() {
  echo "backup.sh: $*" >&2
  exit 1
}

check_config() {
  local name
  for name in PGHOST PGSSLROOTCERT DOCVAULT_BACKUP_S3_ENDPOINT DOCVAULT_BACKUP_S3_PROVIDER \
    DOCVAULT_BACKUP_S3_KEY_ID DOCVAULT_BACKUP_S3_BUCKET; do
    [[ -n ${!name:-} ]] || fail config_not_valid "$name"
  done
  [[ $DOCVAULT_BACKUP_S3_ENDPOINT == https://* ]] || fail config_not_valid DOCVAULT_BACKUP_S3_ENDPOINT
  for name in backup_recipient db_backup db_keycloak_backup s3_backup; do
    [[ -s $secrets/$name ]] || fail config_not_valid "$name"
  done
}

login() { # database, role, file with the password
  printf '*:*:%s:%s:%s\n' "$1" "$2" "$(sed 's/[\\:]/\\&/g' "$secrets/$3")"
}

# Both tools read their secret from a file in memory, so no secret is in a variable of the environment.
write_logins() {
  export PGPASSFILE=/tmp/pgpass RCLONE_CONFIG=/tmp/rclone.conf
  {
    login docvault docvault_backup db_backup
    login keycloak keycloak_backup db_keycloak_backup
  } >"$PGPASSFILE"
  cat >"$RCLONE_CONFIG" <<CONF
[backup]
type = s3
provider = $DOCVAULT_BACKUP_S3_PROVIDER
endpoint = $DOCVAULT_BACKUP_S3_ENDPOINT
access_key_id = $DOCVAULT_BACKUP_S3_KEY_ID
secret_access_key = $(cat "$secrets/s3_backup")
CONF
}

send_dump() { # database, role
  local hashes
  hashes=$(PGDATABASE=$1 PGUSER=$2 "$folder/dump-stream.sh" "$secrets/backup_recipient" \
    "backup:$DOCVAULT_BACKUP_S3_BUCKET/dumps/$run/$1.dump.age") || fail "${1}_failed"
  echo "$1 ${hashes//$'\n'/$'\n'"$1 "}"
}

check_config
write_logins
# Not settings: no value of the environment makes the check of the certificates weaker.
export PGSSLMODE=verify-full RCLONE_NO_CHECK_CERTIFICATE=false
run=$(date -u +%Y%m%dT%H%M%SZ)
echo "run $run"
send_dump docvault docvault_backup
send_dump keycloak keycloak_backup

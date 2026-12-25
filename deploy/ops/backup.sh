#!/usr/bin/env bash
# The backup job, steps 1 to 4 (docs/spec/09-build-deploy-operate.md, section 20.2). It sends the dumps of
# the databases docvault and keycloak, locked with the public key, to the backup place. Then it copies
# the new objects of the live buckets and the delete list, and moves away what is gone on the live side.
# The other steps come later, so it writes no status file yet.
# PostgreSQL: PGHOST and PGSSLROOTCERT. Live buckets: DOCVAULT_S3_*, with a key that can only read.
# Backup place: DOCVAULT_BACKUP_S3_*. RCLONE_CA_CERT is the CA when it is not a public one. The
# passwords and the public key are files in DOCVAULT_SECRETS.
# Output: the ID of the run, the hashes and two numbers. An error is a fixed code and never a message
# of a tool.
set -euo pipefail
umask 077

secrets=${DOCVAULT_SECRETS:-/run/secrets}
folder=$(dirname "${BASH_SOURCE[0]}")
# These live buckets are in the normal backup. "control" has its own place.
buckets=(vault corpus)
# The job stops when more of the copied objects are gone, in percent.
max_gone=20

fail() {
  echo "backup.sh: $*" >&2
  exit 1
}

check_config() {
  local name
  for name in PGHOST PGSSLROOTCERT DOCVAULT_S3_ENDPOINT DOCVAULT_S3_PROVIDER DOCVAULT_S3_KEY_ID \
    DOCVAULT_S3_BUCKET_VAULT DOCVAULT_S3_BUCKET_CORPUS DOCVAULT_S3_BUCKET_CONTROL \
    DOCVAULT_BACKUP_S3_ENDPOINT DOCVAULT_BACKUP_S3_PROVIDER DOCVAULT_BACKUP_S3_KEY_ID \
    DOCVAULT_BACKUP_S3_BUCKET DOCVAULT_BACKUP_S3_BUCKET_CONTROL; do
    [[ -n ${!name:-} ]] || fail config_not_valid "$name"
  done
  for name in DOCVAULT_S3_ENDPOINT DOCVAULT_BACKUP_S3_ENDPOINT; do
    [[ ${!name} == https://* ]] || fail config_not_valid "$name"
  done
  # A restore must not bring back an old delete list, so it never lies beside the dumps.
  [[ $DOCVAULT_BACKUP_S3_BUCKET_CONTROL != "$DOCVAULT_BACKUP_S3_BUCKET" ]] ||
    fail config_not_valid DOCVAULT_BACKUP_S3_BUCKET_CONTROL
  for name in backup_recipient db_backup db_keycloak_backup s3_backup s3_backup_read; do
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
[live]
type = s3
provider = $DOCVAULT_S3_PROVIDER
endpoint = $DOCVAULT_S3_ENDPOINT
access_key_id = $DOCVAULT_S3_KEY_ID
secret_access_key = $(cat "$secrets/s3_backup_read")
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

# The slash at the end of a folder says that it is no object. Else rclone asks for an object first.
copy() { # source, target. An object that is there stays, so a changed live object never replaces it.
  rclone copy --ignore-existing --fast-list --s3-no-check-bucket "$1" "$2" >/dev/null 2>&1
}

list() { # folder. An error is an error here, and never an empty list.
  rclone lsf --recursive --files-only --fast-list "$1" 2>/dev/null
}

live_bucket() { # name of the bucket in the specification
  local name=DOCVAULT_S3_BUCKET_${1^^}
  echo "live:${!name}/"
}

# The names as in the folder "current" of the backup place: the bucket, then the key.
list_live() {
  local bucket
  for bucket in "${buckets[@]}"; do
    list "$(live_bucket "$bucket")" | sed "s|^|$bucket/|" || return 1
  done
}

# An object that came after the first list is not in it, so it can neither count nor move. The new
# objects and the delete list are safe before the job can stop at the limit.
copy_objects() {
  local bucket before gone place=backup:$DOCVAULT_BACKUP_S3_BUCKET
  list "$place/current/" | LC_ALL=C sort >/tmp/copied || fail list_failed
  for bucket in "${buckets[@]}"; do
    copy "$(live_bucket "$bucket")" "$place/current/$bucket/" || fail copy_failed "$bucket"
  done
  copy "$(live_bucket control)deleted/" "backup:$DOCVAULT_BACKUP_S3_BUCKET_CONTROL/deleted/" ||
    fail copy_failed control
  list_live | LC_ALL=C sort >/tmp/live || fail list_failed
  LC_ALL=C comm -23 /tmp/copied /tmp/live >/tmp/gone || fail list_failed
  before=$(wc -l </tmp/copied)
  gone=$(wc -l </tmp/gone)
  echo "objects $before gone $gone"
  ((gone * 100 <= before * max_gone)) || fail too_many_gone
  [[ $gone -gt 0 ]] || return 0
  rclone move --files-from-raw /tmp/gone --no-traverse --s3-no-check-bucket "$place/current/" \
    "$place/removed/${run:0:4}-${run:4:2}-${run:6:2}/" >/dev/null 2>&1 || fail move_failed
}

check_config
write_logins
# Not settings: no value of the environment makes the check of the certificates weaker.
export PGSSLMODE=verify-full RCLONE_NO_CHECK_CERTIFICATE=false
run=$(date -u +%Y%m%dT%H%M%SZ)
echo "run $run"
send_dump docvault docvault_backup
send_dump keycloak keycloak_backup
# Only now: so each object that a row of the dump names is in the copy.
copy_objects

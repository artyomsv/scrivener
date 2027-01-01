#!/usr/bin/env bash
# The backup job (docs/spec/09-build-deploy-operate.md, section 20.2). It sends the dumps of
# the databases docvault and keycloak, locked with the public key, to the backup place. Then it copies
# the new objects of the live buckets and the delete list, and moves away what is gone on the live side.
# At the end it reads the dumps back, deletes what is too old and writes the status file. When too many
# objects are gone at once, it moves and deletes nothing until a person has looked (R02).
#   backup.sh                    the daily run
#   backup.sh request            an extra dump, only if the app asked for one after the last good run
#   backup.sh look               for a person: shows a stop, and changes nothing
#   backup.sh confirm <state>    for a person: ends the stop for exactly the state that "look" showed
# PostgreSQL: PGHOST and PGSSLROOTCERT. Live buckets: DOCVAULT_S3_*, with a key that can only read, and
# one that can write only the status file.
# Backup place: DOCVAULT_BACKUP_S3_*. RCLONE_CA_CERT is the CA when it is not a public one. The
# passwords and the public key are files in DOCVAULT_SECRETS.
# Output: the ID of the run, the hashes and some numbers. An error is a fixed code and never a message
# of a tool.
set -euo pipefail
umask 077

# The form of a backup. A new number when an older restore cannot read it. release.json takes it from
# this line (part 11, section 11.2).
# shellcheck disable=SC2034
backup_format=1

secrets=${DOCVAULT_SECRETS:-/run/secrets}
folder=$(dirname "${BASH_SOURCE[0]}")
# These live buckets are in the normal backup. "control" has its own place.
buckets=(vault corpus)

fail() {
  echo "backup.sh: $*" >&2
  exit 1
}

# shellcheck source=deploy/ops/backup-keep.sh
. "$folder/backup-keep.sh"
# shellcheck source=deploy/ops/backup-stop.sh
. "$folder/backup-stop.sh"

check_config() {
  local name
  for name in PGHOST PGSSLROOTCERT DOCVAULT_S3_ENDPOINT DOCVAULT_S3_PROVIDER DOCVAULT_S3_KEY_ID \
    DOCVAULT_S3_STATUS_KEY_ID DOCVAULT_S3_BUCKET_VAULT DOCVAULT_S3_BUCKET_CORPUS DOCVAULT_S3_BUCKET_CONTROL \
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
  for name in backup_recipient db_backup db_keycloak_backup s3_backup s3_backup_read s3_backup_status; do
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
[status]
type = s3
provider = $DOCVAULT_S3_PROVIDER
endpoint = $DOCVAULT_S3_ENDPOINT
access_key_id = $DOCVAULT_S3_STATUS_KEY_ID
secret_access_key = $(cat "$secrets/s3_backup_status")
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
    "$place/dumps/$run/$1.dump.age") || fail "${1}_failed"
  written[$1]=${hashes##*object }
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

copy_objects() {
  local bucket
  for bucket in "${buckets[@]}"; do
    copy "$(live_bucket "$bucket")" "$place/current/$bucket/" || fail copy_failed "$bucket"
  done
  copy "$(live_bucket control)deleted/" "backup:$DOCVAULT_BACKUP_S3_BUCKET_CONTROL/deleted/" ||
    fail copy_failed control
}

# Before the copy. An object that comes later is not in this list, so it can neither count nor move.
list_copied() {
  list "$place/current/" | LC_ALL=C sort >/tmp/copied || fail list_failed
}

# Before the copy too. An object that goes later counts in the next run.
count_gone() {
  list_live | LC_ALL=C sort >/tmp/live || fail list_failed
  LC_ALL=C comm -23 /tmp/copied /tmp/live >/tmp/gone || fail list_failed
  before=$(wc -l </tmp/copied)
  gone=$(wc -l </tmp/gone)
  echo "objects $before gone $gone"
}

# After the copy: the new objects and the delete list are safe first.
move_gone() {
  [[ $gone -gt 0 ]] || return 0
  rclone move --files-from-raw /tmp/gone --no-traverse --s3-no-check-bucket "$place/current/" \
    "$place/removed/${run:0:4}-${run:4:2}-${run:6:2}/" >/dev/null 2>&1 || fail move_failed
}

send_dumps() {
  echo "run $run"
  send_dump docvault docvault_backup
  send_dump keycloak keycloak_backup
  read_clocks
}

read_dumps_back() {
  read_back docvault "${written[docvault]}"
  read_back keycloak "${written[keycloak]}"
}

# The objects come after the dumps: so each object that a row of the dump names is in the copy. With a
# wrong clock nothing moves, because the name of the folder would be wrong, and nothing is deleted.
# Only a run whose dumps were read back well deletes something. During a stop the run ends before it moves
# or deletes, and the old status file stays. So the alarm stays too.
daily_run() {
  send_dumps
  list_copied
  count_gone
  decide_stop
  copy_objects
  check_clocks
  if [[ -n $hold ]]; then
    read_dumps_back
    fail "$hold"
  fi
  check_stop
  move_gone
  end_stop
  read_dumps_back
  check_stop
  delete_old
  write_status
}

# It copies new objects too, so it counts and decides as the daily run. Else the next daily run would count a
# larger copy and could miss a loss. This comes before the dumps: a run that ends here is tried again every
# 30 minutes, and each try would leave one more dump.
extra_run() {
  if ! is_requested; then
    echo "no request"
    return 0
  fi
  run=$run-extra
  list_copied
  count_gone
  decide_stop
  send_dumps
  copy_objects
  check_clocks
  read_dumps_back
  read_stop
  # During a stop the older extra dump stays too. "daily_run" stays old in the status file, so the alarm stays.
  if [[ $stop == no ]]; then replace_extra; fi
  write_status
  [[ $stop == no || $stop == yes ]] || fail stop_not_read
}

mode=${1:-daily}
[[ $mode =~ ^(daily|request|look|confirm)$ ]] || fail config_not_valid mode
check_config
write_logins
place=backup:$DOCVAULT_BACKUP_S3_BUCKET
declare -A written
# Not settings: no value of the environment makes the check of the certificates weaker.
export PGSSLMODE=verify-full RCLONE_NO_CHECK_CERTIFICATE=false
# rclone shows times in this zone.
export TZ=UTC
run=$(date -u +%Y%m%dT%H%M%SZ)
case $mode in
  daily) daily_run ;;
  request) extra_run ;;
  look) show_stop ;;
  confirm) sign_stop "${2:-}" ;;
esac

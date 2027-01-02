#!/usr/bin/env bash
# Restores a backup into empty databases and empty buckets (docs/spec/09-build-deploy-operate.md, section 21).
# A person starts one part after the other; the runbook R03 has the steps. Without --real a part only looks.
# A part can be started again after a stop: it goes on where it stopped.
#   restore.sh look                             which backups are there, and what is done
#   restore.sh database --real --ai-cost 0.01   both dumps and after-restore.sql. The offline key is the input
#   restore.sh objects --real                   the files that the rows name
#   restore.sh lists --real                     the delete list: the copy and the old live one together
#   restore.sh finish --real                    all is there, before the service starts
# More words: --run <ID of a run>, else the newest complete one. --accept <code>: the yes of the owner to a line
# "stop <code>". The code has the number, so the yes is only for what was seen.
#
# It writes only into the databases of PGHOST and into the buckets DOCVAULT_S3_BUCKET_VAULT and ..._CONTROL.
# The backup place (DOCVAULT_BACKUP_S3_*), the old live bucket (DOCVAULT_OLD_S3_*) and the old database
# (DOCVAULT_OLD_PGHOST, optional) are only read. Give it keys that cannot write there.
# The opened dumps and the offline key are only in pipes and in memory. Output: codes, IDs, numbers and times.
set -euo pipefail
umask 077

secrets=${DOCVAULT_SECRETS:-/run/secrets}
folder=$(dirname "${BASH_SOURCE[0]}")
day=86400
# One file in each bucket says whose it is (part 02, section 12.4).
marker=installation.json
id_form='[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}'

fail() {
  echo "restore.sh: $*" >&2
  exit 1
}

# shellcheck source=deploy/ops/restore-database.sh
. "$folder/restore-database.sh"
# shellcheck source=deploy/ops/restore-objects.sh
. "$folder/restore-objects.sh"
# shellcheck source=deploy/ops/restore-lists.sh
. "$folder/restore-lists.sh"

read_words() {
  part=${1:-} real='' wanted_run='' ai_cost='' accepted=()
  [[ $part =~ ^(look|database|objects|lists|finish)$ ]] || fail config_not_valid part
  shift
  while [[ $# -gt 0 ]]; do
    case $1 in
      --real) real=yes ;;
      --run) wanted_run=${2:-} && shift ;;
      --ai-cost) ai_cost=${2:-} && shift ;;
      --accept) accepted+=("${2:-}") && shift ;;
      *) fail config_not_valid word ;;
    esac
    shift || fail config_not_valid word
  done
}

check_config() {
  local name other
  for name in PGHOST PGSSLROOTCERT \
    DOCVAULT_S3_{ENDPOINT,PROVIDER,KEY_ID,BUCKET_VAULT,BUCKET_CONTROL} \
    DOCVAULT_OLD_S3_{ENDPOINT,PROVIDER,KEY_ID,BUCKET_CONTROL} \
    DOCVAULT_BACKUP_S3_{ENDPOINT,PROVIDER,KEY_ID,BUCKET,BUCKET_CONTROL}; do
    [[ -n ${!name:-} ]] || fail config_not_valid "$name"
  done
  for name in DOCVAULT_S3_ENDPOINT DOCVAULT_OLD_S3_ENDPOINT DOCVAULT_BACKUP_S3_ENDPOINT; do
    [[ ${!name} == https://* ]] || fail config_not_valid "$name"
  done
  for name in db_superuser s3_new s3_old s3_backup; do
    [[ -s $secrets/$name ]] || fail config_not_valid "$name"
  done
  [[ ${DOCVAULT_DELETE_LIST_DAYS:-40} =~ ^[1-9][0-9]{0,2}$ ]] || fail config_not_valid DOCVAULT_DELETE_LIST_DAYS
  # The new buckets are the only ones that it writes into, so neither may be a bucket with the last good data.
  for name in "$DOCVAULT_S3_BUCKET_VAULT" "$DOCVAULT_S3_BUCKET_CONTROL"; do
    [[ $name =~ ^[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]$ ]] || fail config_not_valid DOCVAULT_S3_BUCKET
    for other in "$DOCVAULT_OLD_S3_BUCKET_CONTROL" "$DOCVAULT_BACKUP_S3_BUCKET" "$DOCVAULT_BACKUP_S3_BUCKET_CONTROL"; do
      [[ $name != "$other" ]] || fail bucket_not_new "$name"
    done
  done
  [[ $DOCVAULT_S3_BUCKET_VAULT != "$DOCVAULT_S3_BUCKET_CONTROL" ]] || fail bucket_not_new "$DOCVAULT_S3_BUCKET_VAULT"
}

remote() { # name of the remote, start of its settings, file with the secret
  local endpoint=$2_ENDPOINT provider=$2_PROVIDER key=$2_KEY_ID
  printf '[%s]\ntype = s3\nprovider = %s\nendpoint = %s\naccess_key_id = %s\nsecret_access_key = %s\n' \
    "$1" "${!provider}" "${!endpoint}" "${!key}" "$(cat "$secrets/$3")"
}

pg_login() { # role, file with the password
  printf '*:*:*:%s:%s\n' "$1" "$(sed 's/[\\:]/\\&/g' "$secrets/$2")"
}

# Both tools read their secret from a file in memory, so no secret is in a variable of the environment.
write_logins() {
  export PGPASSFILE=/tmp/pgpass RCLONE_CONFIG=/tmp/rclone.conf PGUSER=${PGUSER:-postgres}
  {
    pg_login "$PGUSER" db_superuser
    if [[ -s $secrets/db_backup ]]; then pg_login docvault_backup db_backup; fi
  } >"$PGPASSFILE"
  {
    remote new DOCVAULT_S3 s3_new
    remote old DOCVAULT_OLD_S3 s3_old
    remote backup DOCVAULT_BACKUP_S3 s3_backup
  } >"$RCLONE_CONFIG"
}

# The statements are the input. An error is only a code, because the message can hold a value.
sql() { # database
  psql -X -q -w -At -v ON_ERROR_STOP=1 -d "$1" 2>/dev/null
}

# "size;name" of each file. An error is an error here, and never an empty list.
list() { # folder
  rclone lsf --recursive --files-only --fast-list --format sp "$1" 2>/dev/null
}

# The only command that writes into a bucket. A file that is there stays. The names are the input.
copy_named() { # source, name of the new bucket in the specification, folder in it
  local bucket=DOCVAULT_S3_BUCKET_${2^^}
  rclone copy --files-from-raw - --no-traverse --ignore-existing --s3-no-check-bucket \
    "$1" "new:${!bucket}/$3" >/dev/null 2>&1
}

seconds_of() { # "2000-01-31 23:59:59" in UTC
  date -u -d "$1" +%s
}

# What is done stands in the comment of each database: "restore run=<ID> step=<step> <name>=<value>...". Nothing
# else in the database changes, and a database with another comment is not ours.
read_record() {
  local line database form='^[a-z]+\|(restore run=[0-9A-Za-z-]+( [a-z]+=[0-9A-Za-z._-]+)*)?$'
  declare -gA record=()
  while read -r line; do
    database=${line%%|*}
    [[ $line =~ $form ]] || fail database_not_empty "$database"
    record[$database]=${line#*|}
  done < <(sql postgres <<<"SELECT datname || '|' || coalesce(shobj_description(oid, 'pg_database'), '')
    FROM pg_database WHERE datname IN ('docvault', 'keycloak')" || true)
  [[ ${#record[@]} -eq 2 ]] || fail database_not_reached
}

field() { # name, database
  local text=" ${record[${2:-docvault}]}"
  if [[ $text =~ \ $1=([^ ]+) ]]; then echo "${BASH_REMATCH[1]}"; fi
}

set_field() { # name, value
  local text
  text=$(sed -E "s/ $1=[^ ]+//" <<<"${record[docvault]}")
  sql docvault <<<"COMMENT ON DATABASE docvault IS '$text $1=$2'" || fail database_failed
  record[docvault]="$text $1=$2"
}

# A stop that only the owner can lift. All of them are shown before the part ends.
stops=()
asked=' '
ask() { # code, what it means
  local code
  asked+="$1 "
  for code in "${accepted[@]}"; do
    if [[ $code == "$1" ]]; then
      echo "accepted $1"
      return 0
    fi
  done
  echo "stop $1: $2"
  stops+=("$1")
}

# A yes to something that is not there any more stops too. An old database that was stopped after the yes asks nothing,
# and the false entry that it named would go into the new bucket.
end_of_questions() {
  local code
  [[ ${#stops[@]} -eq 0 ]] || fail "${stops[*]}"
  for code in "${accepted[@]}"; do
    [[ $asked == *" $code "* ]] || fail yes_without_question "$code"
  done
}

# With another program in the database nobody knows what its rows say.
require_nobody() {
  local count
  count=$(sql postgres <<<"SELECT count(*) FROM pg_stat_activity
    WHERE usename IN ('docvault_app', 'docvault_worker', 'keycloak')") || fail database_not_reached
  [[ $count == 0 ]] || fail service_runs
}

# After the first start of the service the deleted records are gone. Then a file that comes back is a fault.
require_database() {
  local step
  step=$(field step)
  [[ $step == cleaned || $step == finished ]] || fail database_not_done
  [[ $(sql docvault <<<'SELECT restored_at IS NOT NULL FROM ops.installation') == t ]] || fail service_has_started
}

look() {
  local database
  show_runs
  for database in keycloak docvault; do
    if [[ -n ${record[$database]} ]]; then
      echo "database $database ${record[$database]}"
    elif [[ $(is_empty "$database") == t ]]; then
      echo "database $database empty"
    else
      echo "database $database not_empty"
    fi
  done
  look_at_bucket vault
  look_at_bucket control
  case $(field step) in
    '' | rows) echo "next database" ;;
    finished) echo "next start of the service" ;;
    *) next_part ;;
  esac
}

next_part() {
  if [[ -z $(field files) ]]; then
    echo "next objects"
  elif [[ -z $(field entries) ]]; then
    echo "next lists"
  else
    echo "next finish"
  fi
}

look_at_bucket() { # name of the bucket in the specification
  local bucket=DOCVAULT_S3_BUCKET_${1^^} names
  if names=$(list "new:${!bucket}/"); then
    echo "bucket $1 ${!bucket} files $(grep -c . <<<"$names" || true)"
  else
    echo "bucket $1 ${!bucket} not_reached"
  fi
}

# The last look before the service deletes by the list.
finish() {
  require_nobody
  require_database
  require_objects
  [[ -n $(field entries) ]] || fail lists_not_done
  require_markers
  [[ $(sql docvault <<<'SELECT confirmed_list IS NOT NULL FROM ops.installation') == t ]] || fail list_not_confirmed
  echo "run $(field run) files $(field files) missing $(field missing) entries $(field entries)"
  echo "planned account deletions taken back: $(field planned)"
  if [[ -n $real ]]; then set_field step finished; fi
}

read_words "$@"
check_config
write_logins
# Not settings: no value of the environment makes the check of the certificates weaker.
export PGSSLMODE=verify-full RCLONE_NO_CHECK_CERTIFICATE=false
export PGCONNECT_TIMEOUT=10 RCLONE_CONTIMEOUT=10s
# The times of rclone and of the dumps are in this zone.
export TZ=UTC
place=backup:$DOCVAULT_BACKUP_S3_BUCKET
read_record
case $part in
  look) look ;;
  database) restore_database ;;
  objects) restore_objects ;;
  lists) restore_lists ;;
  finish) finish ;;
esac
if [[ $part == look ]]; then exit 0; fi
if [[ -n $real ]]; then echo "$part: done"; else echo "$part: only looked. Nothing was written"; fi

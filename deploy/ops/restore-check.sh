#!/usr/bin/env bash
# Looks at a restored system before people come back (docs/spec/09-build-deploy-operate.md, section 21, step 9).
# A person starts it after restore.sh, when the service is ready and the public paths are still closed.
#   restore-check.sh            only looks
#   restore-check.sh --real     the same, and after a good look it writes the entry "restore_test"
# --accept <code>: the yes of the owner to a line "stop <code>", as in restore.sh. Not each stop has one.
#
# It changes nothing but this one entry of the status file, and it has only the rights for that: the two database
# roles and the two S3 keys of the backup job that can read, and the key for the status file. It has no superuser
# and no key that deletes or that reaches the backup place.
# Output: codes, IDs and numbers. No content, and no name of a file but its random ID.
set -euo pipefail
umask 077

secrets=${DOCVAULT_SECRETS:-/run/secrets}
folder=$(dirname "${BASH_SOURCE[0]}")
# shellcheck disable=SC2034 # For restore-common.sh
program=restore-check.sh
# So far this clock and the one of the database may be apart, in seconds
clock_slack=3600

# shellcheck source=deploy/ops/restore-common.sh
. "$folder/restore-common.sh"
# For "list_wanted" and "read_list"
# shellcheck source=deploy/ops/restore-objects.sh
. "$folder/restore-objects.sh"
# shellcheck source=deploy/ops/restore-lists.sh
. "$folder/restore-lists.sh"

read_words() {
  real='' accepted=()
  while [[ $# -gt 0 ]]; do
    case $1 in
      --real) real=yes ;;
      --accept) accepted+=("${2:-}") && shift ;;
      *) fail config_not_valid word ;;
    esac
    shift || fail config_not_valid word
  done
}

check_config() {
  local name
  for name in PGHOST PGSSLROOTCERT \
    DOCVAULT_S3_{ENDPOINT,PROVIDER,KEY_ID,STATUS_KEY_ID,BUCKET_VAULT,BUCKET_CONTROL}; do
    [[ -n ${!name:-} ]] || fail config_not_valid "$name"
  done
  [[ $DOCVAULT_S3_ENDPOINT == https://* ]] || fail config_not_valid DOCVAULT_S3_ENDPOINT
  for name in db_backup db_keycloak_backup s3_backup_read s3_backup_status; do
    [[ -s $secrets/$name ]] || fail config_not_valid "$name"
  done
}

write_logins() {
  export PGPASSFILE=/tmp/pgpass RCLONE_CONFIG=/tmp/rclone.conf PGUSER=docvault_backup
  {
    pg_login docvault_backup db_backup
    pg_login keycloak_backup db_keycloak_backup
  } >"$PGPASSFILE"
  {
    remote new DOCVAULT_S3 s3_backup_read
    remote status DOCVAULT_S3 s3_backup_status DOCVAULT_S3_STATUS
  } >"$RCLONE_CONFIG"
}

# restore.sh has ended, with these buckets, and the service has deleted by the list. Before that each deleted record
# is still there, and this is right.
require_ready() {
  local state
  [[ $(field step) == finished && -n $(field began) ]] || fail restore_not_finished
  [[ $(field vault) == "$DOCVAULT_S3_BUCKET_VAULT" ]] || fail other_bucket vault
  [[ $(field control) == "$DOCVAULT_S3_BUCKET_CONTROL" ]] || fail other_bucket control
  # The question of the service (RestoreDao), and each other running deletion: the entry of an upload comes before its
  # file is gone. It does not wait for an old unlock method or a login.
  state=$(sql docvault <<<"SELECT CASE WHEN restored_at IS NOT NULL THEN 'waits'
      WHEN EXISTS (SELECT FROM vault.deletion_task WHERE (state = 'RUNNING' OR (after_restore AND state = 'PLANNED'))
        AND target_type <> 'UNLOCK_METHOD' AND NOT (target_type = 'ACCOUNT' AND step IN ('ROWS', 'LOGIN'))) THEN 'open'
      ELSE 'ended' END FROM ops.installation") || fail database_failed
  [[ $state != waits ]] || fail service_not_started
  [[ $state == ended ]] || fail deletions_open
}

# A date of tomorrow in the status file would hide an old restore test for longer than it may.
require_clock() {
  local theirs apart
  theirs=$(sql docvault <<<'SELECT extract(epoch FROM now())::bigint') || fail database_failed
  now=$(date -u +%s)
  apart=$((now - theirs))
  ((${apart#-} <= clock_slack && now >= $(field began))) || fail clock_wrong
}

show_rows() {
  sql docvault <<<"SELECT 'rows users ' || (SELECT count(*) FROM vault.app_user)
    || ' vaults ' || (SELECT count(*) FROM vault.vault)
    || ' uploads ' || (SELECT count(*) FROM vault.upload)
    || ' documents ' || (SELECT count(*) FROM vault.document)
    || ' files ' || (SELECT count(*) FROM vault.stored_object WHERE state = 'STORED')" || fail database_failed
}

# The service can delete an old file in this moment: the file goes first and its row after it. So the bucket is read
# before and after the rows, and only what both lists say counts.
compare_files() {
  local bucket=new:$DOCVAULT_S3_BUCKET_VAULT/
  list "$bucket" >/tmp/first || fail bucket_not_reached vault
  list_wanted
  sql docvault >/tmp/named <<<"SELECT 'o/' || object_name FROM vault.stored_object" || fail database_failed
  list "$bucket" >/tmp/second || fail bucket_not_reached vault
  awk -v marker="$marker" '
    FILENAME == "/tmp/named" { named[$1]; next }
    FILENAME == "/tmp/wanted" { size[$1] = $2; next }
    { bytes = $0; sub(/;.*/, "", bytes); key = $0; sub(/^[0-9]*;/, "", key); seen[key]++; has[key] = bytes }
    END {
      for (key in size) {
        if (!(key in seen)) print "no_object " key
        else if (has[key] != size[key]) print "wrong_size " key
      }
      for (key in seen) if (seen[key] == 2 && key != marker && !(key in named)) print "no_row " key
    }' /tmp/named /tmp/wanted /tmp/first /tmp/second >/tmp/files || fail list_failed
  # Only the service writes a name that says nothing.
  sed -E "/^no_row o\/$id_form\$/!s/^no_row .*/no_row another_name/" /tmp/files | LC_ALL=C sort
}

count_of() { # first word of a line, file
  grep -c "^$1 " "$2" || true
}

look_at_files() {
  local count
  echo "files there $(grep -cv ";$marker\$" /tmp/second || true), restored $(field files), missing then $(field missing)"
  count=$(count_of no_object /tmp/files)
  [[ $count == 0 ]] ||
    ask "rows_without_object_$count" "the files of these rows are in no place. Nobody can open them"
  count=$(count_of wrong_size /tmp/files)
  [[ $count == 0 ]] || ask "objects_wrong_size_$count" "these files are damaged. Nobody can open them"
  count=$(count_of no_row /tmp/files)
  [[ $count == 0 ]] || halt "objects_without_row_$count" "nobody knows these files. They can be deleted ones"
}

# Both tables are in no backup, so each row is from a person who was here after the restore.
look_at_sessions() {
  local counts sessions checks
  counts=$(sql docvault <<<"SELECT (SELECT count(*) FROM session.vault_session) || ' ' ||
    (SELECT count(*) FROM session.unlock_check)") || fail database_failed
  read -r sessions checks <<<"$counts"
  [[ $sessions == 0 ]] || halt "sessions_there_$sessions" "somebody has opened a vault. The way in is not closed"
  [[ $checks == 0 ]] || halt "unlock_checks_there_$checks" "somebody has tried to open a vault. The way in is not closed"
}

# All IDs of Keycloak, for the two questions below
read_logins() {
  PGUSER=keycloak_backup sql keycloak >/tmp/all-logins <<<'SELECT id FROM user_entity' || fail database_failed
  logins=$(grep -xE "$id_form" /tmp/all-logins) || true
}

# What an entry names must be gone. The login of an account can go later, when its task is still there. An old unlock
# method stays, but only with its task: without it the service does not know that it is an old one.
compare_list() {
  local entries
  # read_list takes only lines of IDs and known words, so nothing here can end the text of the statement.
  entries=$(cut -d ' ' -f 1-4 /tmp/new-list)
  sql docvault >/tmp/back <<<"WITH entry AS (
      SELECT part[1] AS key, part[2] AS type, nullif(part[3], '-')::uuid AS of_vault, part[4]::uuid AS target
        FROM string_to_table('$entries', E'\\n') AS line, string_to_array(line, ' ') AS part),
    found AS (
      SELECT key, type, CASE type
          WHEN 'DOCUMENT' THEN target IN (SELECT id FROM vault.document)
          WHEN 'UPLOAD' THEN target IN (SELECT id FROM vault.upload)
            OR target IN (SELECT owner_id FROM vault.stored_object WHERE owner_type = 'upload')
          WHEN 'UNLOCK_METHOD' THEN target IN (SELECT id FROM vault.unlock_method)
            AND target NOT IN (SELECT target_id FROM vault.deletion_task
              WHERE target_type = 'UNLOCK_METHOD' AND state IN ('PLANNED', 'RUNNING'))
          ELSE of_vault IN (SELECT id FROM vault.vault) OR target::text IN (SELECT owner_sub FROM vault.vault)
        END OR (type <> 'UNLOCK_METHOD' AND target IN (SELECT record_id FROM vault.data_key)) AS is_back,
        type = 'ACCOUNT' AND (target::text IN (SELECT sub FROM vault.app_user)
          OR target::text IN (SELECT string_to_table('$logins', E'\\n'))) AS has_login,
        target::text IN (SELECT sub FROM vault.deletion_task
          WHERE target_type = 'ACCOUNT' AND state = 'RUNNING') AS has_task
        FROM entry)
    SELECT CASE WHEN has_login AND has_task AND is_back IS NOT TRUE THEN 'login_waits' ELSE 'is_back' END
        || ' deleted/' || key || ' ' || type
      FROM found WHERE is_back OR has_login ORDER BY 1" || fail database_failed
  cat /tmp/back
}

look_at_list() {
  local count
  read_list "new:$DOCVAULT_S3_BUCKET_CONTROL" new || fail bucket_not_reached control
  echo "entries $(wc -l </tmp/new-list), confirmed $(field entries)"
  count=$(wc -l </tmp/new-bad)
  [[ $count == 0 ]] || halt "entries_not_valid_$count" "nobody can read these files of the delete list"
  compare_list
  count=$(count_of is_back /tmp/back)
  [[ $count == 0 ]] || halt "deleted_there_$count" "these entries name something that is there again"
  count=$(count_of login_waits /tmp/back)
  [[ $count == 0 ]] || ask "logins_wait_$count" "Keycloak still has the login of these deleted accounts"
}

# The service says the same at an unlock, but then it is too late for another backup. Not here: a damaged key or check
# value, which only an open vault can see.
compare_vaults() {
  sql docvault >/tmp/closed <<<"SELECT 'closed_vault ' || id || ' ' || reason FROM (
      SELECT v.id, CASE
        WHEN NOT EXISTS (SELECT FROM vault.unlock_method m
          WHERE m.vault_id = v.id AND m.state = 'ACTIVE' AND m.epoch = v.epoch) THEN 'no_method'
        WHEN NOT EXISTS (SELECT FROM vault.data_key k WHERE k.vault_id = v.id AND k.record_type = 'vault'
          AND k.record_id = v.id AND k.epoch = v.epoch) THEN 'no_content_key'
        WHEN EXISTS (SELECT FROM vault.key_change c WHERE c.vault_id = v.id AND c.state <> 'DONE')
          AND NOT EXISTS (SELECT FROM vault.old_vault_key o
            WHERE o.vault_id = v.id AND o.old_epoch = v.epoch - 1) THEN 'no_old_key'
        WHEN v.owner_sub NOT IN (SELECT string_to_table('$logins', E'\\n')) THEN 'no_login'
      END AS reason FROM vault.vault v WHERE v.state = 'ACTIVE') AS vaults
    WHERE reason IS NOT NULL ORDER BY 1" || fail database_failed
  cat /tmp/closed
}

# Since these methods work when no other one does, such a vault is no stop. Its person must hear it (R05, section 8).
show_old_methods() {
  sql docvault <<<"SELECT 'old_method vault ' || vault_id || CASE WHEN bool_and(is_old) THEN ' works' ELSE ' refused' END
    FROM (SELECT m.vault_id, EXISTS (SELECT FROM vault.deletion_task t WHERE t.target_type = 'UNLOCK_METHOD'
        AND t.target_id = m.id AND t.state IN ('PLANNED', 'RUNNING')) AS is_old
      FROM vault.unlock_method m WHERE m.state = 'ACTIVE') AS methods
    GROUP BY vault_id HAVING bool_or(is_old) ORDER BY 1" || fail database_failed
}

look_at_vaults() {
  local count
  compare_vaults
  count=$(wc -l </tmp/closed)
  [[ $count == 0 ]] || ask "vaults_closed_$count" "no method, no key or no login is left that opens these vaults"
  show_old_methods
}

# Prints the status file, or nothing when it is not there. Another form is a fault: the backup job also reads it by
# lines, and nothing of it may get lost here.
read_status() {
  local names text entry='\{"kind":"[a-z_]+","endedAt":"[0-9TZ:-]{20}"[^{}]*\}'
  names=$(list "new:$DOCVAULT_S3_BUCKET_CONTROL/ops/") || fail status_not_read
  grep -qE '^[0-9]+;backup-status[.]json$' <<<"$names" || return 0
  text=$(rclone cat "new:$DOCVAULT_S3_BUCKET_CONTROL/ops/backup-status.json" 2>/dev/null) || fail status_not_read
  [[ $(head -n 1 <<<"$text") == '[' && $(tail -n 1 <<<"$text") == ']' ]] || fail status_not_read
  # Not "grep -q": it ends early, and then the pipe is no good answer.
  if sed '1d;$d' <<<"$text" | grep -vE "^$entry,?\$" >/dev/null; then fail status_not_read; fi
  echo "$text"
}

# All other entries stay as they are. The first good check of a restore counts: a later one is no new restore, and a
# new date would hide for months that nobody has tried one.
write_entry() {
  local old ended seconds text before others target=$DOCVAULT_S3_BUCKET_CONTROL/ops/backup-status.json
  old=$(read_status)
  before=$(sed -nE 's/^\{"kind":"restore_test","endedAt":"([0-9-]{10})T([0-9:]{8})Z".*/\1 \2/p' <<<"$old" | head -n 1)
  if [[ -n $before ]] && (($(seconds_of "$before") >= $(field began))); then
    echo "restore_test was written before"
    return 0
  fi
  seconds=$((now - $(field began)))
  ended=$(date -u -d "@$now" +%Y-%m-%dT%H:%M:%SZ)
  others=$(grep '^{' <<<"$old" | grep -v '^{"kind":"restore_test"' | sed 's/,$//') || true
  text="{\"kind\":\"restore_test\",\"endedAt\":\"$ended\",\"seconds\":$seconds}"
  text=$(printf '%s' "$text${others:+$'\n'$others}" | sed '$!s/$/,/')
  text=$(printf '[\n%s\n]' "$text")
  rclone rcat --s3-no-check-bucket "status:$target" <<<"$text" >/dev/null 2>&1 || fail status_failed
  [[ $(rclone cat "new:$target" 2>/dev/null) == "$text" ]] || fail status_failed
  echo "restore_test $ended seconds $seconds"
}

read_words "$@"
check_config
write_logins
# Not settings: no value of the environment makes the check of the certificates weaker.
export PGSSLMODE=verify-full RCLONE_NO_CHECK_CERTIFICATE=false
export PGCONNECT_TIMEOUT=10 RCLONE_CONTIMEOUT=10s TZ=UTC
# Both roles can only read. This is the second lock.
export PGOPTIONS='-c default_transaction_read_only=on'
read_record
require_ready
require_clock
show_rows
compare_files
look_at_files
look_at_sessions
read_logins
look_at_list
look_at_vaults
end_of_questions
if [[ -z $real ]]; then echo "check: only looked. Nothing was written" && exit 0; fi
write_entry
echo "check: done"

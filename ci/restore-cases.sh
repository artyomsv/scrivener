#!/usr/bin/env bash
# Cases for deploy/ops/restore.sh, in the order of the runbook R03. ci/test-restore.sh reads this file and has the
# functions "same", "sql", "storage", "up", "wait_for" and "noted".
# RestoreBeforeTest left two backups. The first one has the documents "kept", "early" and "late". "early" was deleted
# before the second backup, so its file is in removed/ and its entry in the copied list. "late" was deleted after it,
# so only the old live list knows this.
# shellcheck disable=SC2016,SC2154 # Texts for the shell in the container; "work" and "local" come from ci/test-restore.sh.
set -euo pipefail

work=${work:?set by ci/test-restore.sh}
# The search of ci/dump-stream-cases.sh looks for this name.
dump_name=docvault-test-restore
postgres_volume=postgres-data-2
offline=$local/TEST-backup/offline/key
live_entries=s3:control/deleted
copied_entries=s3:backup-control/deleted

# The offline key goes in only when "key" has a file. Prints the codes and the exit code; the answer is in "answer".
run_restore() { run_script restore "$@"; }

run_script() { # service, option of "docker compose run"... -- words of the script
  local code=0 options=() service=$1
  shift
  while [[ $1 != -- ]]; do
    options+=("$1")
    shift
  done
  shift
  docker compose run --rm --no-deps -T "${options[@]}" "$service" "$@" <"${key:-/dev/null}" \
    >"$work/answer" 2>"$work/messages" || code=$?
  echo "$(sed -nE 's/^restore(-check)?[.]sh: //p' "$work/messages") exit $code" | xargs
}

answer() { grep -E "$1" "$work/answer" | xargs; } # form of the lines

# The comment is readable in an opened dump. The planned deletion shows that after-restore.sql has run.
prepare_old_database() {
  same "the old database has a marker and a planned deletion" "" "$(sql docvault <<SQL
COMMENT ON TABLE vault.upload IS '$dump_marker';
INSERT INTO vault.deletion_task (id, sub, target_type, state, due_at)
VALUES (gen_random_uuid(), gen_random_uuid()::text, 'ACCOUNT', 'PLANNED', now() + interval '30 days');
SQL
  )"
}

# Name, size and hash of each file that the restore may only read
old_files() {
  local bucket
  for bucket in backup backup-control vault control; do
    storage lsf --recursive --files-only --format psh "s3:$bucket/" </dev/null | sed "s|^|$bucket/|"
  done | LC_ALL=C sort
}

# R03, sections 1 to 3
new_storages() {
  docker compose stop web vault-service keycloak >/dev/null 2>&1
  old_files >"$work/old-files"
  same "the old files are there" yes "$(if [[ $(wc -l <"$work/old-files") -gt 10 ]]; then echo yes; else cat "$work/old-files"; fi)"
  sed -i "s/^DOCVAULT_BUCKET_VAULT=.*/DOCVAULT_BUCKET_VAULT=vault-2/
    s/^DOCVAULT_BUCKET_CONTROL=.*/DOCVAULT_BUCKET_CONTROL=control-2/
    s/^DOCVAULT_POSTGRES_VOLUME=.*/DOCVAULT_POSTGRES_VOLUME=$postgres_volume/" "$local/.env"
  printf 'DOCVAULT_OLD_BUCKET_CONTROL=control\nDOCVAULT_OLD_POSTGRES_VOLUME=postgres-data\n' >>"$local/.env"
  export COMPOSE_FILE=$local/compose.yml:$local/compose.restore.yml
  same "new: empty storages start" yes "$(up postgres s3)"
  docker compose run --rm -T db-init >"$work/db-init" 2>&1 </dev/null || cat "$work/db-init" >&2
  same "new: db-init makes the two new buckets" "bucket control-2: made bucket vault-2: made" \
    "$(grep -E '^bucket ' "$work/db-init" | LC_ALL=C sort | xargs)"
}

test_look() {
  same "look: it shows both runs and the next part, without the key" \
    "exit 0 run $first complete run $second complete database keycloak empty database docvault empty bucket vault vault-2 files 0 bucket control control-2 files 0 next database" \
    "$(run_restore -- look) $(cat "$work/answer" | xargs)"
  same "look: a word that it does not know" "config_not_valid word exit 1" "$(run_restore -- look --force)"
  same "a part that comes too early" "database_not_done exit 1 database_not_done exit 1 database_not_done exit 1" \
    "$(run_restore -- objects --real) $(run_restore -- lists --real) $(run_restore -- finish --real)"
  same "the old live bucket is not the new one" "bucket_not_new control exit 1" \
    "$(run_restore -e DOCVAULT_S3_BUCKET_VAULT=control -- look)"
  same "the backup place is not the new bucket" "bucket_not_new backup exit 1" \
    "$(run_restore -e DOCVAULT_S3_BUCKET_VAULT=backup -- objects --real)"
}

database() { # words. Both tries have the right key
  key=$offline run_restore -- database --run "$first" --ai-cost 0.01 "$@"
}

test_dumps_are_refused() {
  local place=s3:backup/dumps file=keycloak.dump.age
  same "database: a wrong key" "key_does_not_open docvault exit 1" \
    "$(key=$local/TEST-backup/foreign/key run_restore -- database --run "$first")"
  same "database: no key" "key_not_valid exit 1" "$(run_restore -- database --run "$first")"
  # The good files of the second run stand in the first one, and the other way round.
  storage copy "$place/" s3:backup/TEST-dumps/ </dev/null
  storage copyto "$place/$second/$file" "$place/$first/$file" </dev/null
  storage copyto "$place/$second/$file.sha256" "$place/$first/$file.sha256" </dev/null
  same "database: a dump of a newer run is refused" "dumps_of_two_runs exit 1" "$(database --real)"
  storage copyto "s3:backup/TEST-dumps/$first/$file" "$place/$second/$file" </dev/null
  storage copyto "s3:backup/TEST-dumps/$first/$file.sha256" "$place/$second/$file.sha256" </dev/null
  storage copy "s3:backup/TEST-dumps/$first/" "$place/$first/" </dev/null
  storage deletefile "$place/$first/$file.sha256" </dev/null
  same "database: a dump of an older run is refused" "dumps_of_two_runs exit 1" \
    "$(key=$offline run_restore -- database --run "$second" --ai-cost 0.01 --real)"
  same "database: a run without a hash is not complete" "run_not_complete $first exit 1" "$(database --real)"
  printf '%064d  %s\n' 0 "$file" | storage rcat "$place/$first/$file.sha256"
  same "database: a wrong hash" "hash_wrong keycloak exit 1" "$(database --real)"
  storage copy --ignore-times s3:backup/TEST-dumps/ "$place/" </dev/null
  storage purge s3:backup/TEST-dumps </dev/null
}

test_full_database() {
  local name
  for name in keycloak docvault; do
    sql "$name" <<<'CREATE TABLE public.test_full ()'
    same "database: a full database $name is refused" "database_not_empty $name exit 1" "$(database --real)"
    same "database: $name is as before" "test_full |" \
      "$(sql "$name" <<<"SELECT string_agg(relname, ' ') FROM pg_class WHERE relnamespace = 'public'::regnamespace") |$(comment_of "$name")"
    sql "$name" <<<'DROP TABLE public.test_full'
  done
  same "database: without the bill of the AI nothing is written" "config_not_valid ai-cost exit 1 empty" \
    "$(key=$offline run_restore -- database --run "$first" --real) $(state_of docvault)"
  same "database: without --real it only looks" "exit 0 empty" "$(database) $(state_of docvault)"
}

comment_of() { sql postgres <<<"SELECT coalesce(shobj_description(oid, 'pg_database'), '') FROM pg_database WHERE datname = '$1'"; }

state_of() { # database
  if [[ $(sql "$1" <<<"SELECT count(*) FROM pg_namespace WHERE nspname IN ('vault', 'ops')") == 0 && -z $(comment_of "$1") ]]; then
    echo empty
  else
    echo full
  fi
}

launch_restore() { # option of "docker compose run"... -- words
  local options=()
  while [[ $1 != -- ]]; do
    options+=("$1")
    shift
  done
  shift
  touch "$work/dump-start"
  docker compose run --rm --no-deps -T --name "$dump_name" "${options[@]}" restore database --run "$first" --ai-cost 0.01 "$@" \
    <"$offline" >"$work/launch" 2>&1 &
  launched=$!
}

end_restore() {
  docker unpause "$dump_name" >/dev/null 2>&1 || true
  docker kill "$dump_name" >/dev/null 2>&1 || true
  wait "$launched" || true
  docker rm --force --volumes "$dump_name" >/dev/null 2>&1 || true
}

# Where the offline key is, besides the memory of the script: in a file, in an argument or in the environment
key_traces() {
  local dump_marker id
  dump_marker=$(grep -o 'AGE-SECRET-KEY-.*' "$offline")
  dump_traces
  if grep -qF -e "$dump_marker" < <(docker inspect "$dump_name"); then echo settings; fi
  for id in $(docker top "$dump_name" -eo pid | tail -n +2); do
    if grep -qaF -e "$dump_marker" < <(sudo cat "/proc/$id/cmdline" "/proc/$id/environ"); then echo process; fi
  done | sort -u
}

# The program age is replaced by one that leaves the opened dump and the key in each place.
test_search() {
  local tool
  mkdir -p "$work/tools"
  tool=$(planted_tool age 'key=$(cat "$3") && printf "%s\n" "$key" >/var/tmp/TEST-key
exec 9>/tmp/TEST-gone && rm /tmp/TEST-gone
/usr/bin/age --decrypt --identity /var/tmp/TEST-key | tee /tmp/TEST-copy /var/tmp/TEST-copy /proc/self/fd/9
sleep 60')
  launch_restore -v "$tool" -v /var/tmp --
  wait_for 60 docker exec "$dump_name" grep -qaF -e "$dump_marker" /tmp/TEST-copy || cat "$work/launch" >&2
  docker pause "$dump_name" >/dev/null || true
  same "database: the search finds a planted opened dump in each place" "memory open disk" "$(dump_traces | xargs)"
  same "database: the search finds a planted key" disk "$(key_traces | xargs)"
  end_restore
}

loads_docvault() {
  [[ $(docker top "$dump_name" -eo pid,comm | awk '{ print $2 }' | grep -xE 'age|pg_restore|psql|rclone' | sort -u | wc -l) == 4 &&
    $(sql postgres <<<"SELECT count(*) FROM pg_stat_activity WHERE datname = 'docvault' AND state IS NOT NULL") != 0 ]]
}

# Another session holds the comment of docvault, and this is the last statement before the commit. So the script
# stands still when the whole dump went through it.
hold_the_end() {
  sql postgres <<<'BEGIN; COMMENT ON DATABASE docvault IS NULL; SELECT pg_sleep(900);' >/dev/null 2>&1 &
  wait_for 30 has_session "query LIKE 'SELECT pg_sleep(900)%'"
}

release_the_end() {
  sql postgres <<<"SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE query LIKE 'SELECT pg_sleep(900)%'" >/dev/null
}

has_session() { # condition
  [[ $(sql postgres <<<"SELECT count(*) FROM pg_stat_activity WHERE pid <> pg_backend_pid() AND $1") -gt 0 ]]
}

# The script stops in the middle of the second database. So this is the first second start too.
test_no_opened_dump() {
  hold_the_end
  launch_restore -e RCLONE_BWLIMIT=30k -- --real
  same "database: the script has a read-only root, no volume and no folder of the host to write to" "true " \
    "$(wait_for 30 docker inspect "$dump_name" &&
      docker inspect -f '{{.HostConfig.ReadonlyRootfs}} {{range .Mounts}}{{if .RW}}{{.Destination}} {{end}}{{end}}' "$dump_name")"
  wait_for 180 loads_docvault || cat "$work/launch" >&2
  docker pause "$dump_name" >/dev/null || true
  same "database: the search looks while docvault is loaded" "age pg_restore psql rclone" \
    "$(docker top "$dump_name" -eo pid,comm | awk '{ print $2 }' | grep -xE 'age|pg_restore|psql|rclone' | LC_ALL=C sort -u | xargs)"
  same "database: no opened dump is in a file" "" "$(dump_traces | xargs)"
  same "database: the offline key is in no file, no argument and no setting" "" "$(key_traces | xargs)"
  docker unpause "$dump_name" >/dev/null || true
  same "database: the search also looks when the whole dump of docvault was opened" yes \
    "$(if wait_for 180 has_session "datname = 'docvault' AND wait_event_type = 'Lock'"; then echo yes; else cat "$work/launch"; fi)"
  docker pause "$dump_name" >/dev/null || true
  same "database: no opened dump is in a file then" "" "$(dump_traces | xargs)"
  sed 's/^/  found in: /' "$work/dump-found"
  end_restore
  release_the_end
  began=$(comment_of keycloak | sed -nE 's/.* began=([0-9]{10})$/\1/p')
  same "database: after the stop keycloak is there and docvault is empty" "restore run=$first step=rows began=$began empty" \
    "$(comment_of keycloak) $(wait_for 30 is_state docvault empty && echo empty || echo full)"
}

is_state() { [[ $(state_of "$1") == "$2" ]]; }

test_database() {
  local failing=$work/tools/failing.sql
  same "database: another run than that of the first start" "other_run $first exit 1" \
    "$(key=$offline run_restore -- database --run "$second" --ai-cost 0.01 --real)"
  echo 'SELECT 1/0;' >"$failing"
  same "database: after-restore.sql fails" "after_restore_failed exit 1" \
    "$(key=$offline run_restore -v "$failing:/ops/after-restore.sql:ro" -- database --run "$first" --ai-cost 0.01 --real)"
  same "objects: after-restore.sql is missing, so nothing goes on" "database_not_done exit 1" "$(run_restore -- objects --real)"
  same "database: the next start needs no key and ends" "exit 0 planned account deletions taken back: 1" \
    "$(run_restore -- database --ai-cost 0.01 --real) $(answer '^planned')"
  same "database: the restored database waits for the delete list, and no deletion is planned" "t t 0" \
    "$(sql docvault <<<"SELECT restored_at IS NOT NULL, confirmed_list IS NULL,
      (SELECT count(*) FROM vault.deletion_task WHERE state = 'PLANNED') FROM ops.installation" | tr '|' ' ')"
  same "database: the time of the restore counts from the first start" "restore run=$first began=$began planned=1 step=cleaned" \
    "$(comment_of docvault)"
  same "database: the restored database has the marker of the search" "$dump_marker" \
    "$(sql docvault <<<"SELECT obj_description('vault.upload'::regclass)")"
  same "database: one more start changes nothing" "exit 0 database: was done before" \
    "$(database --real) $(answer 'before')"
}

test_objects() {
  local kept early tool
  kept=$(object_of kept)
  early=$(object_of early)
  storage rcat s3:vault-2/TEST-full <<<TEST
  same "objects: a bucket with a file is refused" "bucket_not_empty vault exit 1" "$(run_restore -- objects --real)"
  storage deletefile s3:vault-2/TEST-full </dev/null
  storage moveto "s3:backup/current/vault/o/$kept" s3:backup/TEST-kept </dev/null
  same "objects: a missing file is named, and nothing is copied" "objects_missing_1 exit 1 missing o/$kept 0" \
    "$(run_restore -- objects --real) $(answer '^missing') $(storage lsf -R s3:vault-2/ </dev/null | wc -l)"
  echo TEST | storage rcat "s3:backup/current/vault/o/$kept"
  same "objects: a file of another size is named" "objects_missing_1 exit 1 wrong_size o/$kept" \
    "$(run_restore -- objects --real) $(answer '^wrong_size')"
  storage moveto s3:backup/TEST-kept "s3:backup/current/vault/o/$kept" </dev/null
  tool=$(planted_tool rclone 'case "$*" in *"backup/removed/"*new:*) exit 1 ;; esac
exec /usr/bin/rclone "$@"')
  same "objects: it stops before the deleted file" "copy_failed exit 1" "$(run_restore -v "$tool" -- objects --real)"
  same "objects: the next start takes only the file from removed/" "exit 0 files from removed/$(removed_day)/vault/ 1" \
    "$(run_restore -- objects --real) $(answer '^files from')"
  echo TEST | storage rcat "s3:vault-2/o/$kept"
  same "objects: a damaged file in the new bucket is no loss, because the backup has it" \
    "new_file_damaged exit 1 damaged_here o/$kept" "$(run_restore -- objects --real) $(answer '^(damaged|wrong|stop)')"
  same "objects: with the damaged file the next part does not start" "objects_not_done exit 1" "$(run_restore -- lists --real)"
  storage deletefile "s3:vault-2/o/$kept" </dev/null
  same "objects: without the damaged file it takes the good one" "exit 0 files from current/vault/ 1" \
    "$(run_restore -- objects --real) $(answer '^files from')"
  same "objects: all files of the rows are there, also the deleted one" "$(rows_of_files)" \
    "$(storage lsf -R --files-only s3:vault-2/ </dev/null | LC_ALL=C sort | xargs)"
  same "objects: the file of the deleted document is one of them" 1 "$(rows_of_files | grep -c "o/$early")"
}

object_of() { # kept, early or late. The restored rows name it
  sql docvault <<<"SELECT o.object_name FROM vault.stored_object o JOIN vault.document d ON d.upload_id = o.owner_id
    WHERE d.id = '$(noted "$1")'"
}

rows_of_files() { sql docvault <<<"SELECT 'o/' || object_name FROM vault.stored_object ORDER BY 1" | LC_ALL=C sort | xargs; }
removed_day() { storage lsf s3:backup/removed/ </dev/null | tail -n 1 | tr -d '/'; }

# A command of vault-service, as in the runbook
service() {
  docker compose run --rm --no-deps -T vault-service "$@" >"$work/service" 2>&1 </dev/null || { cat "$work/service" >&2 && return 1; }
}

entry_of() { # folder of a list, ID of the document. Prints the key below it
  local name
  while read -r name; do
    if grep -qF "$2" < <(storage cat "$1/$name" </dev/null); then echo "$name"; fi
  done < <(storage lsf -R --files-only "$1/" </dev/null)
}

test_lists_stop() {
  local early entry text
  same "lists: before mark-storage" "not_marked vault exit 1" "$(run_restore -- lists --real)"
  service mark-storage --real
  same "lists: an old database that never answered is no stop" "exit 0 old_database not_given" \
    "$(run_restore -e DOCVAULT_OLD_PGHOST= -- lists) $(answer '^old_database')"
  same "lists: without the copied list it stops" "no_copied_list exit 1" \
    "$(run_restore -e DOCVAULT_BACKUP_S3_BUCKET_CONTROL=test-none -- lists --real)"
  # As after a second run that ended with copy_failed: it has good dumps and never copied the list.
  storage move "$copied_entries/" s3:backup/TEST-deleted/ </dev/null
  same "lists: without the live list it says a time that is true, also when the newest run did not copy the list" \
    "no_live_list deletions_not_listed_4 exit 1 stop no_live_list: each record that was deleted after $(time_of_first ' ' ' UTC') can come back" \
    "$(run_restore -e DOCVAULT_OLD_S3_BUCKET_CONTROL=test-none -- lists --real) $(answer '^stop no_live')"
  storage move s3:backup/TEST-deleted/ "$copied_entries/" </dev/null
  same "lists: without the live list it stops" "no_live_list deletions_not_listed_2 exit 1" \
    "$(run_restore -e DOCVAULT_OLD_S3_BUCKET_CONTROL=test-none -- lists --real)"
  same "lists: the old database still names the document" "note DOCUMENT target $(noted late) vault $(noted vault)" \
    "$(answer '^note DOCUMENT')"
  early=$(noted early)
  entry=$(entry_of "$copied_entries" "$early")
  text=$(storage cat "$live_entries/$entry" </dev/null)
  printf '%s' "${text/$early/00000000-0000-4000-8000-000000000000}" | storage rcat "$live_entries/$entry"
  same "lists: a live entry with another target stops" "entries_changed_1 exit 1 changed deleted/$entry DOCUMENT" \
    "$(run_restore -- lists --real) $(answer '^changed')"
  same "R06: the comparison by hand names this entry" "* $entry" \
    "$(storage check "$copied_entries/" "$live_entries/" --combined - </dev/null | grep '^[*]')"
  # The same false entry in both lists: only the old database knows it.
  storage copyto "$copied_entries/$entry" s3:backup/TEST-entry </dev/null
  storage copyto --ignore-times "$live_entries/$entry" "$copied_entries/$entry" </dev/null
  same "lists: a false entry in both lists is found with the old database" \
    "entries_not_of_task_1 deletions_not_listed_1 exit 1 other_task deleted/$entry DOCUMENT note DOCUMENT target $early vault $(noted vault)" \
    "$(run_restore -- lists --real) $(answer '^(other_task|note) ')"
  storage moveto --ignore-times s3:backup/TEST-entry "$copied_entries/$entry" </dev/null
  # Another time is normal.
  sed -E 's/"at":"[^"]+"/"at":"1970-01-01T00:00:00Z"/' <<<"$text" | tr -d '\n' | storage rcat "$live_entries/$entry"
  same "lists: an entry with only another time is the same one" "exit 0" "$(run_restore -- lists | xargs)"
  printf '%s' "$text" | storage rcat "$live_entries/$entry"
  same "lists: nothing was written so far" "installation.json" "$(storage lsf -R s3:control-2/ </dev/null | xargs)"
}

# The start of the first run. With its seconds: the second run can begin in the same minute.
time_of_first() { # between the day and the time, what comes after it
  echo "${first:0:4}-${first:4:2}-${first:6:2}$1${first:9:2}:${first:11:2}:${first:13:2}$2"
}

last_copy_was() { # time
  storage cat s3:backup/TEST-status </dev/null | sed -E "s/(\"kind\":\"objects\",\"endedAt\":\")[^\"]+/\\1$1/" >"$work/status"
  storage rcat s3:control/ops/backup-status.json <"$work/status"
}

test_last_copy() {
  local status=s3:control/ops/backup-status.json
  storage copyto "$status" s3:backup/TEST-status </dev/null
  last_copy_was 1970-01-01T00:00:00Z
  same "lists: an old last copy stops" "last_copy_old newer_run exit 1" "$(run_restore -- lists --real)"
  # So it is when people used a restored app and its backup ran: the old bucket is not the last one any more.
  last_copy_was "$(time_of_first T Z)"
  same "lists: an old bucket that does not know the newest backup stops" \
    "newer_run exit 1 stop newer_run: $second began after the last copy. It failed, or people last used another bucket than this old one" \
    "$(run_restore -- lists --real) $(answer '^stop')"
  storage deletefile "$status" </dev/null
  same "lists: an unknown last copy stops" "last_copy_unknown exit 1" "$(run_restore -- lists --real)"
  storage moveto s3:backup/TEST-status "$status" </dev/null
  same "lists: a backup that is older than the entries stops" "last_copy_old run_old exit 1" \
    "$(run_restore -e DOCVAULT_DELETE_LIST_DAYS=1 -- lists --real)"
}

# An entry that nobody knows, and a gone old database
test_shown_entries() {
  local late name=00000000-0000-4000-8000-000000000001
  late=$(entry_of "$live_entries" "$(noted late)")
  same "lists: the entry of the document deleted after the last backup is only in the live list" \
    "only_live deleted/$late DOCUMENT" "$(run_restore -- lists >/dev/null && answer '^only_live.*DOCUMENT')"
  printf '{"targetType":"ACCOUNT","sub":"%s","at":"1970-01-01T00:00:00Z"}' "$name" |
    storage rcat "$live_entries/1970-01-01/$name.json"
  same "lists: an account entry is shown with what it does, and no task is no stop" \
    "exit 0 no_task deleted/1970-01-01/$name.json ACCOUNT account deleted/1970-01-01/$name.json deletes the whole vault and its login" \
    "$(run_restore -- lists) $(answer "^(account|no_task) .*$name")"
  storage deletefile "$live_entries/1970-01-01/$name.json" </dev/null
}

# What nobody may write into the new bucket, also after the yes of the owner. The first one is in both lists, so only
# the old database finds it: its task is the planned deletion. The last three make the service refuse the whole list.
plant_false_entries() { # ID of the kept document
  local early entry text list planned none=00000000-0000-4000-8000-000000000000 name=00000000-0000-4000-8000-00000000000
  planned=$(sql docvault <<<"SELECT id FROM vault.deletion_task WHERE target_type = 'ACCOUNT'")
  early=$(noted early)
  entry=$(entry_of "$copied_entries" "$early")
  text=$(storage cat "$copied_entries/$entry" </dev/null)
  for list in "$copied_entries" "$live_entries"; do
    printf '%s' "${text/$early/$1}" | storage rcat "$list/1970-01-02/$planned.json"
  done
  printf '%s' "${text/$early/$1}" | storage rcat "$live_entries/1970-01-02/${entry#*/}"
  printf '%s' "${text/$early/$1}" | storage rcat "$live_entries/1970-01-02/${name}2.json"
  printf '%s' "${text/$early/$none}" | storage rcat "$live_entries/1970-01-03/${name}2.json"
  printf '%s' "${text/DOCUMENT/PERIOD}" | storage rcat "$live_entries/1970-01-03/${name}3.json"
  sed -E 's/"vaultId":"[^"]+",//' <<<"$text" | tr -d '\n' | storage rcat "$live_entries/1970-01-03/${name}4.json"
  sed -E 's/"at":"[^"]+"/"at":"1970-13-01T00:00:00Z"/' <<<"$text" | tr -d '\n' |
    storage rcat "$live_entries/1970-01-03/${name}5.json"
}

test_lists() {
  local tool all id
  local false_entries=(--accept entries_changed_1 --accept entries_unclear_2 --accept entries_left_out_3 --accept entries_not_of_task_1)
  same "lists: the old database starts" yes "$(up postgres-old)"
  test_lists_stop
  test_last_copy
  test_shown_entries
  same "finish: before the lists" "lists_not_done exit 1" "$(run_restore -- finish --real)"
  tool=$(planted_tool rclone 'case "$*" in *"old:control/deleted/ new:"*) exit 1 ;; esac
exec /usr/bin/rclone "$@"')
  all=$({ storage lsf -R --files-only "$live_entries/" && storage lsf -R --files-only "$copied_entries/"; } </dev/null |
    LC_ALL=C sort -u | xargs)
  plant_false_entries "$(noted kept)"
  same "lists: the same ID on another day, two targets in one list, bad entries and a false one in both lists stop" \
    "entries_changed_1 entries_unclear_2 entries_left_out_3 entries_not_of_task_1 exit 1 changed 1 not_valid 3 other_task 1 unclear 2" \
    "$(run_restore -- lists --real) $(grep -oE '^(changed|unclear|not_valid|other_task) ' "$work/answer" | LC_ALL=C sort | uniq -c | awk '{ print $2, $1 }' | xargs)"
  id=$(grep -E '^changed ' "$work/answer" | grep -oE '[0-9a-f-]{36}[.]json' || true)
  same "R06: the search by hand finds this ID on both days" "$(tr ' ' '\n' <<<"$all" | grep -F "$id") 1970-01-02/$id" \
    "$(storage lsf -R --files-only "$live_entries/" --include "$id" </dev/null | LC_ALL=C sort -r | xargs)"
  # Nobody says yes to the false entry here, and nobody sees it any more.
  same "lists: the old database answered before and is gone now, so it asks" "old_database_gone exit 1 old_database not_given" \
    "$(run_restore -e DOCVAULT_OLD_PGHOST= -- lists --real --accept entries_changed_1 --accept entries_unclear_2 \
      --accept entries_left_out_3) $(answer '^old_database')"
  same "lists: without the old database the yes to its question is no yes to the false entry" \
    "yes_without_question entries_not_of_task_1 exit 1" \
    "$(run_restore -e DOCVAULT_OLD_PGHOST= -- lists --real "${false_entries[@]}" --accept old_database_gone)"
  same "lists: it stops before the live entries" "copy_failed exit 1" \
    "$(run_restore -v "$tool" -- lists --real "${false_entries[@]}")"
  same "lists: the next start ends, and its number is the one of the good entries" "exit 0 entries $(wc -w <<<"$all")" \
    "$(run_restore -- lists --real "${false_entries[@]}") $(grep -oE '^entries [0-9]+' "$work/answer")"
  storage purge "$copied_entries/1970-01-02" </dev/null
  storage purge "$live_entries/1970-01-02" </dev/null
  storage purge "$live_entries/1970-01-03" </dev/null
  same "lists: the new bucket has all good entries of both lists, and no false one after the yes" "$all" \
    "$(storage lsf -R --files-only s3:control-2/deleted/ </dev/null | LC_ALL=C sort | xargs)"
  docker compose stop postgres-old >/dev/null 2>&1
  same "lists: an old database that gives no answer any more is a question" "old_database_gone exit 1 old_database no_answer" \
    "$(run_restore -- lists) $(answer '^old_database')"
}

confirm_list() {
  local hash
  service confirm-delete-list
  hash=$(grep -oE '[0-9a-f]{64}' "$work/service" | tail -n 1)
  service confirm-delete-list --real "$hash"
}

test_restore() {
  first=$(noted first)
  second=$(noted second)
  test_runbook
  new_storages
  test_look
  test_dumps_are_refused
  test_full_database
  test_search
  test_no_opened_dump
  test_database
  test_objects
  test_lists
  same "finish: before the yes of a person" "list_not_confirmed exit 1" "$(run_restore -- finish --real)"
  same "check: before the restore has ended" "restore_not_finished exit 1" "$(run_check -- --real)"
  confirm_list
  same "finish: it ends" "exit 0 planned account deletions taken back: 1" "$(run_restore -- finish --real) $(answer '^planned')"
  old_files >"$work/old-files-after"
  same "the backup place and the old live buckets are as before" "" "$(diff "$work/old-files" "$work/old-files-after" || true)"
  same "check: before the service has read the list" "service_not_started exit 1" "$(run_check -- --real)"
  same "the service starts with the restored data and is ready" yes "$(up vault-service)"
  test_check
  same "after the first start no file can come back" "service_has_started exit 1" \
    "$(docker compose stop vault-service keycloak >/dev/null 2>&1 && run_restore -- objects --real)"
  same "the service starts again" yes "$(up web)"
}

test_runbook() {
  local text=$work/docs/runbooks/R03-restore.md
  same "R03 has a row of a table for each code of the script" "" "$(test_codes | xargs)"
  same "R03: group A has each code of the lists, and only these bring deleted records back" \
    "$(codes_of ask "$root/deploy/ops/restore-lists.sh" | xargs)" "$(codes_of_group A | xargs)"
  same "R03: group B has each other code that the owner can lift" \
    "$(codes_of ask "$root"/deploy/ops/restore{,-check,-database,-objects}.sh | xargs)" "$(codes_of_group B | xargs)"
  same "R03: only after a yes of group A the users hear that deleted documents can be back" "If you said yes to a code of group A in section 11:" \
    "$(grep -F '"Documents that you deleted' "$text" | grep -oE 'If you said yes [^:]*:')"
}

codes_of() { # names of the functions, file...
  local names=$1
  shift
  grep -ohE "\b($names) \"?[a-z]+_[a-z_]+" "$@" | sed -E 's/.*[ "]//' | LC_ALL=C sort -u
}

# The codes in the first column after the title of this group
codes_of_group() { # A or B
  awk -F '|' -v group="$1" '/^\*\*/ { inside = index($0, "**Group " group ":") == 1 } inside && /^\|/ { print $2 }' \
    "$work/docs/runbooks/R03-restore.md" | grep -oE '`[a-z]+_[a-z_]+' | tr -d '`' | LC_ALL=C sort -u
}

# The first column of each row that a reader sees in a table. A blank line ends the table, and the rows after it are
# only text.
rows_of_runbook() {
  awk -F '|' '!/^ *\|/ { head = inside = 0; next }
    inside { print $2 }
    head && /^ *\|[-| ]+$/ { inside = 1 }
    { head = 1 }' "$work/docs/runbooks/R03-restore.md"
}

# Each code of the script has its row in the runbook.
test_codes() {
  local code
  rows_of_runbook >"$work/rows"
  while read -r code; do
    grep -qF "\`$code" "$work/rows" || echo "$code"
  done < <(codes_of 'fail|ask|halt' "$root"/deploy/ops/restore*.sh)
}

# The block of commands in R03 that has this text
commands_of_runbook() { # text
  awk -v text="$1" '/^ *```/ { if (inside && index(block, text)) printf "%s", block; inside = !inside; block = ""; next }
    inside { block = block $0 "\n" }' "$work/docs/runbooks/R03-restore.md"
}

# R03, section 10: the old data goes at the end, and the places of a try that nobody finished. One name is wrong here:
# the bucket of now.
delete_old_places() {
  docker compose run --rm -T -e DOCVAULT_S3_BUCKET_VAULT=vault-1 -e DOCVAULT_S3_BUCKET_CONTROL=control-1 db-init \
    >/dev/null 2>&1 </dev/null
  storage rcat s3:vault-1/o/TEST-left <<<TEST
  docker volume create "${COMPOSE_PROJECT_NAME}_postgres-data-1" >/dev/null
  commands_of_runbook 'docker volume rm' | sed -E "s/docvault_/${COMPOSE_PROJECT_NAME}_/g
    s/OLD_BUCKETS=.*/OLD_BUCKETS='vault control vault-1 control-1 vault-2'/
    s/OLD_VOLUMES=.*/OLD_VOLUMES='postgres-data postgres-data-1'/" >"$work/delete-old"
  (
    # shellcheck disable=SC2329 # The runbook calls it.
    stack() { docker compose "$@"; }
    cd "$work"
    # shellcheck source=/dev/null
    . "$work/delete-old"
  ) >"$work/deleted" 2>&1 || cat "$work/deleted" >&2
}

test_next_backup() {
  local code=0
  docker compose run --rm -T backup >"$work/backup" 2>&1 </dev/null || code=$?
  same "the next backup of the restored stack ends well" 0 "$code"
  [[ $code -eq 0 ]] || cat "$work/backup"
  same "the backup keeps the entry of the restore" "$(head -n 2 "$work/checked-status")" "$(read_status_file | head -n 2)"
  delete_old_places
  same "the commands of R03 delete the places of before and of a try that nobody finished, and keep the bucket of now" \
    "backup-control/ backup/ control-2/ corpus/ vault-2/ ${COMPOSE_PROJECT_NAME}_$postgres_volume" \
    "$(storage lsf s3: </dev/null | LC_ALL=C sort | xargs) $(docker volume ls --quiet --filter "name=^${COMPOSE_PROJECT_NAME}_postgres-data" | xargs)"
}

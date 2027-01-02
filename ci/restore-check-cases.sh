#!/usr/bin/env bash
# Cases for deploy/ops/restore-check.sh, in the restored stack of ci/restore-cases.sh: the service runs and "web" does
# not. ci/test-restore.sh reads this file. One start of the script sees all planted faults, and each fault has a
# case of its own.
# shellcheck disable=SC2016,SC2154 # Texts for the shell in the container; "work" and "began" come from the other files.
set -euo pipefail

status_file=s3:control-2/ops/backup-status.json
planted_list=s3:control-2/deleted/1970-01-01
# As the backup job writes them. A restored stack has none yet.
job_entries='{"kind":"daily_run","endedAt":"1970-01-01T00:00:00Z"},
{"kind":"database","endedAt":"1970-01-01T00:00:00Z","bytes":1,"count":2},
{"kind":"objects","endedAt":"1970-01-01T00:00:00Z","bytes":1,"count":1}'

run_check() { run_script restore-check "$@"; }
read_status_file() { storage cat "$status_file" </dev/null; }
write_status_file() { storage rcat "$status_file"; }
test_id() { printf '00000000-0000-4000-8000-%012d' "$1"; }

# A line "stop <code>" and the lines that belong to it
finding() { # code without its number, form of the lines
  echo "$(grep -oE "^stop ${1}_[0-9]+:" "$work/answer") $(answer "$2")" | xargs
}

# Vault 1 has no method, 2 no key of its content, 3 a key change without the old key, and 4 no login. The sub 5 is an
# account whose login waits, and 6 one whose login nobody deletes.
plant_rows() {
  sql docvault <<<"BEGIN;
    CREATE FUNCTION pg_temp.test_id(n int) RETURNS uuid LANGUAGE sql
      AS \$\$ SELECT ('00000000-0000-4000-8000-' || lpad(n::text, 12, '0'))::uuid \$\$;
    INSERT INTO vault.app_user (sub, log_user_id) SELECT pg_temp.test_id(n), gen_random_uuid() FROM generate_series(1, 4) n;
    INSERT INTO vault.vault (id, owner_sub, state, method_list_check, locked_content)
      SELECT pg_temp.test_id(n), pg_temp.test_id(n), 'ACTIVE', decode(repeat('00', 32), 'hex'), '\\x00' FROM generate_series(1, 4) n;
    INSERT INTO vault.unlock_method (id, vault_id, kind, state, public_key, sealed_vault_key, epoch, tested_at)
      SELECT pg_temp.test_id(10 + n), pg_temp.test_id(n), 'VAULT_CODE', 'ACTIVE', decode(repeat('00', 32), 'hex'), '\\x00', 1, now()
        FROM generate_series(2, 4) n;
    INSERT INTO vault.data_key (id, vault_id, record_type, record_id, part, version, epoch, locked_key)
      SELECT gen_random_uuid(), pg_temp.test_id(n), 'vault', pg_temp.test_id(n), 'content', 1, 1, '\\x01' FROM generate_series(3, 4) n;
    INSERT INTO vault.key_change (vault_id, new_epoch, kind, total_rows) VALUES (pg_temp.test_id(3), 1, 'RELOCK', 0);
    INSERT INTO vault.stored_object (id, vault_id, object_name, owner_type, owner_id, kind, padded_bytes, state, stored_at)
      VALUES (gen_random_uuid(), pg_temp.test_id(1), pg_temp.test_id(21), 'upload', gen_random_uuid(), 'UPLOAD_FILE', 1, 'STORED', now());
    INSERT INTO session.vault_session
        (lookup_id, id, sub, sid, vault_id, epoch, device_type, locked_vault_key, idle_ends_at, total_ends_at)
      VALUES (decode(repeat('00', 32), 'hex'), gen_random_uuid(), pg_temp.test_id(1), 'TEST-sid', pg_temp.test_id(1), 1, 'OTHER', '\\x00',
        now() + interval '1 hour', now() + interval '1 hour');
    INSERT INTO session.unlock_check (id, sub, sid, vault_id, purpose, expires_at)
      VALUES (gen_random_uuid(), pg_temp.test_id(1), 'TEST-sid', pg_temp.test_id(1), 'UNLOCK', now() + interval '1 hour');
    INSERT INTO vault.deletion_task (id, sub, target_type, state, step, due_at)
      VALUES (gen_random_uuid(), pg_temp.test_id(5), 'ACCOUNT', 'RUNNING', 'ROWS', now() + interval '1 day');
    COMMIT;"
  sql keycloak <<<"INSERT INTO user_entity (id, username, realm_id)
    SELECT '00000000-0000-4000-8000-00000000000' || n, 'test-' || n, (SELECT id FROM realm WHERE name = 'docvault') FROM generate_series(5, 6) n"
}

take_rows_back() {
  sql docvault <<<"DELETE FROM vault.stored_object WHERE vault_id::text LIKE '00000000-0000-4000-8000-%';
    DELETE FROM vault.vault WHERE id::text LIKE '00000000-0000-4000-8000-%';
    DELETE FROM vault.app_user WHERE sub LIKE '00000000-0000-4000-8000-%';
    DELETE FROM vault.deletion_task WHERE sub LIKE '00000000-0000-4000-8000-%';"
  sql keycloak <<<"DELETE FROM user_entity WHERE id LIKE '00000000-0000-4000-8000-%'"
}

plant_entry() { # number of the name, vault or nothing, type, target
  local target="\"targetId\":\"$4\""
  if [[ $3 == ACCOUNT ]]; then target="\"sub\":\"$4\""; fi
  printf '{%s"targetType":"%s",%s,"at":"1970-01-01T00:00:00Z"}' "${2:+\"vaultId\":\"$2\",}" "$3" "$target" \
    >"$work/planted/$(test_id "$1").json"
}

plant_list() {
  local upload
  upload=$(sql docvault <<<"SELECT upload_id FROM vault.document WHERE id = '$(noted kept)'")
  mkdir "$work/planted"
  plant_entry 1 "$(noted vault)" DOCUMENT "$(noted kept)"
  plant_entry 2 "$(test_id 2)" UNLOCK_METHOD "$(test_id 12)"
  plant_entry 3 "" ACCOUNT "$(test_id 5)"
  plant_entry 4 "" ACCOUNT "$(test_id 6)"
  plant_entry 5 "$(test_id 1)" ACCOUNT "$(test_id 7)"
  plant_entry 6 "$(noted vault)" UPLOAD "$upload"
  echo TEST >"$work/planted/$(test_id 9).json"
  planted=$work/planted storage copy /planted "$planted_list/" </dev/null
}

# The kept file gets another size, and its copy is a file that no row names.
plant_files() { # key of the kept file
  storage copyto "s3:vault-2/$1" "s3:vault-2/o/$(test_id 31)" </dev/null
  storage rcat "s3:vault-2/$1" <<<TEST
}

take_files_back() { # key of the kept file
  storage moveto --ignore-times "s3:vault-2/o/$(test_id 31)" "s3:vault-2/$1" </dev/null
  storage purge "$planted_list" </dev/null
}

# The names of all reported faults are in the answer of this one start.
test_planted_faults() {
  local kept end
  kept=o/$(object_of kept)
  same "check: faults are planted in the database" "" "$(plant_rows)"
  plant_list
  plant_files "$kept"
  printf '[\n%s\n]\n' "$job_entries" | write_status_file
  end=$(run_check -- --real)
  same "check: the planted faults stop it" "exit 1" "${end: -6}"
  same "check: a row without its object is found" \
    "stop rows_without_object_1: no_object o/$(test_id 21)" "$(finding rows_without_object '^no_object')"
  same "check: a damaged object is found" "stop objects_wrong_size_1: wrong_size $kept" "$(finding objects_wrong_size '^wrong_size')"
  same "check: an object without a row is found" \
    "stop objects_without_row_1: no_row o/$(test_id 31)" "$(finding objects_without_row '^no_row')"
  same "check: a session is found" "stop sessions_there_1:" "$(finding sessions_there '^-')"
  same "check: an open unlock check is found" "stop unlock_checks_there_1:" "$(finding unlock_checks_there '^-')"
  same "check: an entry that nobody can read is found" "stop entries_not_valid_1:" "$(finding entries_not_valid '^-')"
  same "check: a deleted document that is back is found" "is_back deleted/1970-01-01/$(test_id 1).json DOCUMENT" \
    "$(answer '^is_back .* DOCUMENT')"
  same "check: an old method without its mark, a login that nobody deletes, a deleted vault and a file are found" \
    "$(printf 'is_back deleted/1970-01-01/%s.json %s ' "$(test_id 2)" UNLOCK_METHOD "$(test_id 4)" ACCOUNT "$(test_id 5)" ACCOUNT "$(test_id 6)" UPLOAD | xargs)" \
    "$(answer '^is_back .* (UNLOCK_METHOD|ACCOUNT|UPLOAD)')"
  same "check: all of them stop it" "stop deleted_there_5:" "$(finding deleted_there '^-')"
  same "check: a login that the service still deletes is only a question" \
    "stop logins_wait_1: login_waits deleted/1970-01-01/$(test_id 3).json ACCOUNT" "$(finding logins_wait '^login_waits')"
  same "check: each vault that nobody can open is found, with its reason" \
    "stop vaults_closed_4: closed_vault $(test_id 1) no_method closed_vault $(test_id 2) no_content_key closed_vault $(test_id 3) no_old_key closed_vault $(test_id 4) no_login" \
    "$(finding vaults_closed '^closed_vault')"
  same "check: after a red check the status file is as before" "$(printf '[\n%s\n]' "$job_entries")" "$(read_status_file)"
  take_files_back "$kept"
  same "check: the planted rows are gone" "" "$(take_rows_back)"
}

plant_task() { # target type, state, mark of the restore. The worker does not take it before tomorrow
  sql docvault <<<"INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, target_id, state, after_restore, due_at)
    VALUES (gen_random_uuid(), '$(test_id 8)', '$(test_id 8)', '$1', '$(test_id 8)', '$2', $3, now() + interval '1 day')"
}

# The second one is the file of a deleted document: its entry can be there before the file is gone.
test_open_deletions() {
  same "check: a deletion by the list is planned" "" "$(plant_task DOCUMENT PLANNED true)"
  same "check: it waits for a deletion by the list" "deletions_open exit 1" "$(run_check -- --real)"
  same "check: the file of a deleted document is not gone yet" "" "$(take_rows_back && plant_task UPLOAD RUNNING false)"
  same "check: it waits for a running deletion without the mark of the restore" "deletions_open exit 1" "$(run_check -- --real)"
  same "check: the planted tasks are gone" "" "$(take_rows_back)"
}

no_deletion_runs() { [[ $(sql docvault <<<"SELECT count(*) FROM vault.deletion_task WHERE state = 'RUNNING'") == 0 ]]; }

# A wrong clock would write a date of the future, and the alarm for an old restore test would be silent.
test_bad_status() {
  local tool
  tool=$(planted_tool date 'export PATH=/usr/bin:/bin
case "$*" in *"-d "*) exec date "$@" ;; esac
exec date -u -d "@$(($(date +%s) + 3000000))" "$@"')
  same "check: a wrong clock writes no date" "clock_wrong exit 1" "$(run_check -v "$tool" -- --real)"
  write_status_file <<<TEST
  same "check: a status file of another form stays as it is" "status_not_read exit 1 TEST" \
    "$(run_check -- --real) $(read_status_file)"
  storage deletefile "$status_file" </dev/null
}

# So it is in a real restore: no backup has run with the new bucket.
test_first_entry() {
  local tool kept
  tool=$(planted_tool rclone 'case "$*" in "rcat "*) exit 1 ;; esac
exec /usr/bin/rclone "$@"')
  same "check: a status file that cannot be written is no good end" "status_failed exit 1" "$(run_check -v "$tool" -- --real)"
  same "check: without a status file it ends well" "exit 0 check: done" "$(run_check -- --real) $(answer '^check')"
  same "check: then the new file has one entry" "[ restore_test ] 1" \
    "$(read_status_file | sed -E 's/^\{"kind":"([a-z_]+)",.*\}$/\1/' | xargs) $(read_status_file | jq length)"
  printf '[\n%s\n]\n' "$job_entries" | write_status_file
  kept=o/$(object_of kept)
  storage moveto "s3:vault-2/$kept" s3:backup/TEST-kept </dev/null
  same "check: the yes of the owner to a lost file lets it end, and the entry is written" \
    "exit 0 accepted rows_without_object_1 check: done restore_test" \
    "$(run_check -- --real --accept rows_without_object_1) $(answer '^(accepted|check)') $(read_status_file | jq -r '.[0].kind')"
  storage moveto s3:backup/TEST-kept "s3:vault-2/$kept" </dev/null
  printf '[\n%s\n]\n' "$job_entries" | write_status_file
}

make_methods_old() { # condition
  sql docvault <<<"INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, target_id, after_restore)
    SELECT gen_random_uuid(), v.owner_sub, v.id, 'UNLOCK_METHOD', m.id, true
      FROM vault.vault v JOIN vault.unlock_method m ON m.vault_id = v.id WHERE m.state = 'ACTIVE' AND m.kind $1"
}

test_good_check() {
  local vault ended seconds
  vault=$(noted vault)
  same "check: the vault code is an old one" "" "$(make_methods_old "= 'VAULT_CODE'")"
  same "check: without --real it only looks, and a refused old method is only a word" \
    "exit 0 old_method vault $vault refused check: only looked. Nothing was written" \
    "$(run_check --) $(answer '^(old_method|check)')"
  same "check: the recovery key is an old one too" "" "$(make_methods_old "<> 'VAULT_CODE'")"
  same "check: a vault with only old methods is only a word, and the good check ends" \
    "exit 0 old_method vault $vault works check: done" "$(run_check -- --real) $(answer '^(old_method|check)')"
  sql docvault <<<"DELETE FROM vault.deletion_task WHERE target_type = 'UNLOCK_METHOD'"
  read_status_file >"$work/checked-status"
  same "check: the entries of the backup job stay" "$job_entries" "$(sed '1,2d;$d' "$work/checked-status")"
  ended=$(jq -r '.[0] | select(.kind == "restore_test") | .endedAt' "$work/checked-status")
  seconds=$(jq -r '.[0].seconds // 0' "$work/checked-status")
  same "check: the entry has the date, and the time since the first start of the restore" "$began yes" \
    "$(($(date -u -d "${ended:-1970-01-01}" +%s) - ${seconds:-0})) $([[ ${ended:0:10} > 1970-01-01 ]] && echo yes)"
  same "check: a second good check is no new restore" "exit 0 restore_test was written before" \
    "$(run_check -- --real) $(answer '^restore_test')"
  same "check: so the status file is as after the first one" "" "$(read_status_file | diff "$work/checked-status" - || true)"
}

test_check() {
  same "look: after the start of the service the check comes next" "exit 0 next restore-check.sh" \
    "$(run_restore -- look) $(answer '^next')"
  same "check: another bucket than the one of this restore" "other_bucket vault exit 1" \
    "$(run_check -e DOCVAULT_S3_BUCKET_VAULT=vault -- --real)"
  same "check: the service ends all its deletions" yes "$(wait_for 120 no_deletion_runs && echo yes)"
  test_open_deletions
  test_planted_faults
  test_bad_status
  test_first_entry
  test_good_check
}

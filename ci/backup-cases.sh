#!/usr/bin/env bash
# Cases for deploy/ops/backup.sh: step 1 of the backup job with both databases. Steps 2 to 4 are in
# ci/backup-object-cases.sh, steps 5 to 7 and the extra dump in ci/backup-keep-cases.sh. ci/test-local-stack.sh reads this file after
# ci/dump-stream-cases.sh and uses the search, the planted programs and the test key of that file.
# The job is the service "backup" of compose.yml.
# shellcheck disable=SC2016 # Texts for the shell in the container and for the templates of Docker.
set -euo pipefail

work=${work:?set by ci/test-local-stack.sh}
local=${local:?set by ci/test-local-stack.sh}
dump_name=${dump_name:?set by ci/dump-stream-cases.sh}
dump_marker=${dump_marker:?set by ci/dump-stream-cases.sh}

# About 23 MB per dump after compression: more than /tmp of the job can hold (16 MB). The comment
# stands in the dump as it is, so the search finds it. The rows are compressed.
backup_table() {
  cat <<SQL
CREATE TABLE test_backup AS SELECT gen_random_uuid()::text AS name FROM generate_series(1, 1200000);
INSERT INTO test_backup VALUES ('CANARY-row');
COMMENT ON TABLE test_backup IS '$dump_marker';
SQL
}

prepare_backup() {
  # Without a line end, because secret_lines adds one, and an empty line fits everything.
  printf '%s' "$(cat "$work/recipient")" >"$local/secrets/backup_recipient"
  {
    backup_table
    echo "CREATE UNLOGGED TABLE session.test_session AS SELECT 'CANARY-session' AS name;"
  } | sql dbname=docvault >/dev/null
  {
    backup_table
    echo "ALTER TABLE test_backup OWNER TO keycloak;"
  } | sql dbname=keycloak >/dev/null
}

# A mark, so a run that writes the status file cannot hide
plant_status() { # start of the title
  same "$1: there is an old status file" 200 "$(status admin -X PUT --data-binary TEST-status control/ops/backup-status.json)"
}
status_stays() { # start of the title
  same "$1: the old status file is still there" "TEST-status 200" "$(s3 admin control/ops/backup-status.json)"
}

# The command, when it is not the one of compose.yml
job_words=()
launch_backup() { # option of "docker compose run"...
  docker compose run --detach --no-deps -T --name "$dump_name" ${planted_scripts[@]+"${planted_scripts[@]}"} "$@" backup "${job_words[@]}" >"$work/launch" 2>&1 </dev/null ||
    cat "$work/launch" >&2
}

# Prints the codes and the exit code. Keeps the output of the job for the search in the log.
end_backup() {
  local end
  end=$(end_dump)
  cat "$work/dump-out" "$work/dump-messages" >>"$work/backup-log"
  echo "$end"
}

run_backup() { # as for launch_backup
  launch_backup "$@"
  end_backup
}

# Starts a slow upload and waits until a part of the first dump is sent.
start_backup() { # as for launch_backup
  touch "$work/dump-start"
  launch_backup -e RCLONE_BWLIMIT=1M:off -e RCLONE_S3_UPLOAD_CONCURRENCY=1 "$@"
  wait_for 60 dump_sends || true
}

# The databases that a pg_dump reads now
dumped_now() { sql <<<"SELECT datname FROM pg_stat_activity WHERE application_name = 'pg_dump'" | xargs; }
dumps_keycloak() { [[ $(dumped_now) == keycloak ]]; }

# The planted age leaves a readable copy in each place. It sends only locked parts: a readable one would
# stay in the volume of S3, and the next search would find it there.
test_backup_search() {
  local tool
  tool=$(planted_tool age 'exec 9>/tmp/TEST-gone && rm /tmp/TEST-gone
tee /tmp/TEST-copy /var/tmp/TEST-copy /proc/self/fd/9 | /usr/bin/age "$@"')
  start_backup -v "$tool" -v /var/tmp
  docker pause "$dump_name" >/dev/null || true
  same "backup: the search finds a planted copy in each place" "memory open disk" "$(dump_traces | xargs)"
  docker unpause "$dump_name" >/dev/null || true
  docker kill "$dump_name" >/dev/null || true
  end_dump >/dev/null
}

search_backup() { # database
  docker pause "$dump_name" >/dev/null || true
  same "backup: the search looks while all three programs run for $1" "$1 age pg_dump rclone" \
    "$(dumped_now) $(docker top "$dump_name" -eo pid,comm | awk '{ print $2 }' | grep -xE 'age|pg_dump|rclone' | LC_ALL=C sort -u | xargs)"
  same "backup: no readable part of $1 is in a file" "" "$(dump_traces | xargs)"
  sed 's/^/  found in: /' "$work/dump-found"
  docker unpause "$dump_name" >/dev/null || true
}

test_backup_run() {
  start_backup
  same "backup: the job has a read-only root, no volume and no folder of the host to write to" "true " \
    "$(docker inspect -f '{{.HostConfig.ReadonlyRootfs}} {{range .Mounts}}{{if .RW}}{{.Destination}} {{end}}{{end}}' "$dump_name")"
  same "backup: no capability, no new rights, and it is only in the network data" \
    "$(id -u):$(id -g) [ALL] [no-new-privileges:true] ${COMPOSE_PROJECT_NAME}_data" \
    "$(docker inspect -f '{{.Config.User}} {{.HostConfig.CapDrop}} {{.HostConfig.SecurityOpt}} {{range $name, $net := .NetworkSettings.Networks}}{{$name}} {{end}}' "$dump_name" | xargs)"
  same "backup: the job gets only its secrets" "backup_recipient db_backup db_keycloak_backup s3_backup s3_backup_read s3_backup_status tls_ca" \
    "$(docker inspect -f '{{range .Mounts}}{{println .Destination}}{{end}}' "$dump_name" | sed -n 's|^/run/secrets/||p' | LC_ALL=C sort | xargs)"
  search_backup docvault
  same "backup: an object comes while the job sends the first dump" 200 \
    "$(status app -X PUT --data-binary TEST-late vault/o/TEST-late)"
  wait_for 90 dumps_keycloak || true
  # Then a part of the second dump is on its way too.
  sleep 3
  search_backup keycloak
  same "backup: the job ends well" "exit 0" "$(end_backup)"
  same "backup: both dumps and their hashes have the ID of this run" \
    "docvault.dump.age docvault.dump.age.sha256 keycloak.dump.age keycloak.dump.age.sha256" "$(backup_objects)"
  same "backup: the job copies after the dumps, so this object is in the copy" "TEST-late 200" \
    "$(s3 admin backup/current/vault/o/TEST-late)"
}

backup_folder() { echo "dumps/$(sed -n 's/^run //p' "$work/dump-out")"; }

# The objects of the last run
backup_objects() {
  s3 admin 'backup?list-type=2' | grep -oE "<Key>$(backup_folder)/[^<]+" | sed 's|.*/||' | LC_ALL=C sort | xargs
}

# Opens a dump of the last run and writes it as SQL
restore_backup() { # database
  fetch "backup/$(backup_folder)/$1.dump.age"
  opened | ops_tools ops-tools:local pg_restore -f - >"$work/$1.sql" || true
}

test_backup_opens() { # database
  local stored
  restore_backup "$1"
  stored=$(hash_only <"$work/object")
  same "backup: the test key opens $1, and the hash is the one from the start" \
    "$(sed -n "s/^$1 dump //p" "$work/dump-out")" "$(opened | hash_only)"
  same "backup: the hash of $1 was made while writing" "$stored" "$(sed -n "s/^$1 object //p" "$work/dump-out")"
  same "backup: this hash is stored beside $1" "$stored $1.dump.age 200" \
    "$(s3 admin "backup/$(backup_folder)/$1.dump.age.sha256" | xargs)"
  same "backup: the opened $1 holds the marker, the object does not" "yes no" \
    "$(opened | has_marker) $(has_marker <"$work/object")"
}

# Which rows the SQL holds: of a normal table, and of the schema session
dump_rows() { # database
  local name
  for name in row session; do
    if grep -qF "CANARY-$name" "$work/$1.sql"; then echo "$name"; fi
  done
  if grep -q '^COPY session\.' "$work/$1.sql"; then echo session-data; fi
}

test_backup_rows() {
  same "backup: the dump of docvault has all tables of the schema session" \
    "$(sql dbname=docvault <<<"SELECT relname FROM pg_class WHERE relnamespace = 'session'::regnamespace AND relkind = 'r'" | LC_ALL=C sort | xargs)" \
    "$(grep -oE '^CREATE (UNLOGGED )?TABLE session\.[a-z0-9_]+' "$work/docvault.sql" | sed 's/.*\.//' | LC_ALL=C sort | xargs)"
  same "backup: the dump of docvault has a normal row and no session row" row "$(dump_rows docvault | xargs)"
  same "backup: the dump of keycloak has its row" row "$(dump_rows keycloak | xargs)"
}

log_leaks() { # file
  if grep -qF -f <(secret_lines) "$1"; then echo secret; fi
  if grep -qE 'localhost|:[0-9]{4}|([0-9]{1,3}\.){3}[0-9]{1,3}' "$1"; then echo address; fi
  if grep -qE "$dump_marker|CANARY|TEST-|test_" "$1"; then echo content; fi
}

# A pg_dump that also takes the session rows, a date that also writes into the log of the job, and a
# backup.sh that copies the objects before the dumps
test_backup_planted() {
  local dump date order=$work/tools/backup.sh
  dump=$(planted_tool pg_dump 'for word; do
  shift
  [ "$word" = --no-unlogged-table-data ] || set -- "$@" "$word"
done
export PATH=/usr/bin:/bin
exec pg_dump "$@"')
  date=$(planted_tool date "cat /tmp/pgpass >&2
echo \"\$PGHOST $dump_marker\" >&2
export PATH=/usr/bin:/bin
exec date \"\$@\"")
  sed '/^daily_run() {$/,/^}$/{ /^  send_dumps$/d; s/^  copy_objects$/&\n  send_dumps/; }' \
    "$work/deploy/ops/backup.sh" >"$order"
  chmod 755 "$order"
  same "backup: the planted order is the copy, then the dumps" "copy_objects send_dumps" \
    "$(sed -n '/^daily_run() {$/,/^}$/p' "$order" | grep -oE '^  (copy_objects|send_dumps)$' | xargs)"
  launch_backup -v "$dump" -v "$date" -v "$order:/ops/backup.sh:ro"
  same "backup: the first dump of the planted run is on its way" yes "$(wait_for 60 dump_sends && echo yes || echo no)"
  same "backup: an object comes while the planted run sends its dumps" 200 \
    "$(status app -X PUT --data-binary TEST-order vault/o/TEST-order)"
  same "backup: a planted run with session rows ends well" "exit 0" "$(end_dump)"
  same "backup: with the wrong order this object is not in the copy" 404 "$(status admin backup/current/vault/o/TEST-order)"
  same "backup: this object goes" 204 "$(status app -X DELETE vault/o/TEST-order)"
  restore_backup docvault
  same "backup: the search finds the planted session row" "row session session-data" "$(dump_rows docvault | xargs)"
  same "backup: the search finds a planted secret, address and table content in the log" "secret address content" \
    "$(log_leaks "$work/dump-messages" | xargs)"
}

test_backup_failures() {
  plant_status backup
  sql <<<'REVOKE CONNECT ON DATABASE docvault FROM docvault_backup' >/dev/null
  same "backup: without the dump of docvault the job ends with a code" "dump_failed docvault_failed exit 1" "$(run_backup)"
  same "backup: then nothing of keycloak is sent, and the cut dump has no hash" docvault.dump.age "$(backup_objects)"
  sql <<<'GRANT CONNECT ON DATABASE docvault TO docvault_backup' >/dev/null
  sql <<<'REVOKE CONNECT ON DATABASE keycloak FROM keycloak_backup' >/dev/null
  same "backup: without the dump of keycloak the job ends with a code" "dump_failed keycloak_failed exit 1" "$(run_backup)"
  same "backup: then the hash of keycloak is missing" \
    "docvault.dump.age docvault.dump.age.sha256 keycloak.dump.age" "$(backup_objects)"
  sql <<<'GRANT CONNECT ON DATABASE keycloak TO keycloak_backup' >/dev/null
  same "backup: a missing address stops the job" "config_not_valid PGHOST exit 1" "$(run_backup -e PGHOST=)"
  same "backup: a backup place without TLS stops the job" "config_not_valid DOCVAULT_BACKUP_S3_ENDPOINT exit 1" \
    "$(run_backup -e DOCVAULT_BACKUP_S3_ENDPOINT=http://s3.localhost:8333)"
}

# "postgres" and "s3" are also names of the containers, but the certificates do not have them. A
# client that checks only the CA gets in.
test_backup_tls() {
  same "backup: a client that does not check the name reaches PostgreSQL by another name" "keycloak_backup exit 0" \
    "$(run_again db-init bash -c 'PGPASSWORD=$(cat /run/secrets/db_keycloak_backup) exec psql -X -q -w -At \
      "host=postgres sslmode=verify-ca user=keycloak_backup dbname=keycloak" -c "SELECT current_user"' |
      grep -xE 'keycloak_backup|exit 0' | xargs)"
  same "backup: the job refuses this name, also with a weaker setting" "dump_failed docvault_failed exit 1" \
    "$(run_backup -e PGHOST=postgres -e PGSSLMODE=verify-ca)"
  same "backup: the job refuses a wrong name of the backup place, also with a weaker setting" "upload_failed docvault_failed exit 1" \
    "$(run_backup -e DOCVAULT_BACKUP_S3_ENDPOINT=https://s3:8333 -e RCLONE_NO_CHECK_CERTIFICATE=true -e RCLONE_RETRIES=1 -e RCLONE_LOW_LEVEL_RETRIES=1)"
}

test_backup() {
  prepare_backup
  test_backup_search
  test_backup_run
  test_backup_opens docvault
  test_backup_opens keycloak
  test_backup_rows
  test_backup_planted
  test_backup_failures
  test_backup_tls
  status_stays "backup, after these faults"
  sql dbname=docvault <<<'DROP TABLE test_backup, session.test_session' >/dev/null
  sql dbname=keycloak <<<'DROP TABLE test_backup' >/dev/null
  test_backup_copy
  # Trial: no cases of ci/backup-keep-cases.sh
  same "backup: the log of the runs is there" yes "$([[ $(grep -c '^run ' "$work/backup-log") -ge 5 ]] && echo yes || echo no)"
  same "backup: no secret, address or table content is in the log" "" "$(log_leaks "$work/backup-log" | xargs)"
}

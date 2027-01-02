#!/usr/bin/env bash
# Cases for deploy/ops/dump-stream.sh. ci/test-local-stack.sh reads this file and has the functions
# "same", "wait_for", "sql", "s3" and "status". The job runs with the settings of db-init, against
# the running PostgreSQL and S3. Needs sudo: it searches the folders of Docker and the processes.
# shellcheck disable=SC2016 # Texts for the shell in the container and for the templates of Docker.
set -euo pipefail

work=${work:?set by ci/test-local-stack.sh}
dump_name=docvault-test-dump
# The comment of a table stands in the dump as it is. The rows are compressed.
dump_marker=CANARY-dump
dump_job='
  umask 077
  export PGUSER=docvault_backup PGDATABASE=${PGDATABASE:-docvault} PGPASSWORD=$(cat /run/secrets/db_backup)
  export RCLONE_CONFIG_S3_TYPE=s3 RCLONE_CONFIG_S3_PROVIDER=SeaweedFS RCLONE_CONFIG_S3_ENDPOINT=$DOCVAULT_S3_ENDPOINT
  export RCLONE_CONFIG_S3_ACCESS_KEY_ID=admin RCLONE_CONFIG_S3_SECRET_ACCESS_KEY=$(cat /run/secrets/s3_admin)
  /ops/dump-stream.sh "${TEST_RECIPIENT:-/recipient}" "s3:$1"'

ops_tools() { # option of "docker run"..., image, command...
  docker run --rm -i --log-driver none --network none --read-only --user "$(id -u):$(id -g)" "$@"
}

# About 23 MB after compression: more than /tmp of the job can hold (16 MB).
prepare_dump() {
  mkdir "$work/tools"
  (umask 077 && ops_tools ops-tools:local age-keygen >"$work/backup-key" 2>/dev/null </dev/null)
  grep -o 'age1.*' "$work/backup-key" >"$work/recipient"
  sql dbname=docvault >/dev/null <<SQL
CREATE TABLE test_dump AS SELECT gen_random_uuid() AS id FROM generate_series(1, 1200000);
COMMENT ON TABLE test_dump IS '$dump_marker';
SQL
  same "dump: the bucket for the test is there" 200 "$(status admin -X PUT test-dump)"
}

# In the background: the client of Compose gives up when its container is paused.
launch_dump() { # bucket and object, option of "docker compose run"...
  docker compose run --detach --no-deps -T --name "$dump_name" -v "$work/recipient:/recipient:ro" "${@:2}" \
    db-init bash -euc "$dump_job" job "$1" >"$work/launch" 2>&1 </dev/null || cat "$work/launch" >&2
}

# Prints the codes of the scripts, if there are any, and the exit code. The output is then in dump-out.
end_dump() {
  local code
  code=$(timeout 120 docker wait "$dump_name") || code=none
  docker logs "$dump_name" >"$work/dump-out" 2>"$work/dump-messages" || true
  docker rm --force --volumes "$dump_name" >/dev/null || true
  echo "$(sed -nE 's/^(dump-stream|backup)\.sh: //p' "$work/dump-messages") exit $code" | xargs
}

run_dump() { # as for launch_dump
  launch_dump "$@"
  end_dump
}

# Puts a planted program before the real one. Prints the option for launch_dump.
planted_tool() { # name, script
  printf '#!/bin/sh\n%s\n' "$2" >"$work/tools/$1"
  chmod 755 "$work/tools/$1"
  echo "$work/tools/$1:/usr/local/bin/$1:ro"
}

dump_sends() {
  local sent
  sent=$(docker exec "$dump_name" awk '$1 == "eth0:" { print $10 }' /proc/net/dev 2>/dev/null) || return 1
  [[ ${sent:-0} -gt 1000000 ]]
}

# Starts a slow upload and waits until a part of it is sent.
start_dump() { # as for launch_dump
  touch "$work/dump-start"
  launch_dump "$1" -e RCLONE_BWLIMIT=1M -e RCLONE_S3_UPLOAD_CONCURRENCY=1 "${@:2}"
  wait_for 60 dump_sends || true
}

# Where the marker is while the job stands still: "memory" is a folder in memory, "open" a file that
# has no name any more, "disk" a file of Docker that changed since the start: volumes, layers and
# logs. The names of these files are then in dump-found. Only the volume of PostgreSQL may hold the marker:
# "postgres_volume", because it is another one after a restore.
dump_traces() {
  local first ids id docker_folder postgres_folder folder
  first=$(docker inspect -f '{{.State.Pid}}' "$dump_name")
  if sudo grep -rqsaF -e "$dump_marker" "/proc/$first/root/tmp" "/proc/$first/root/dev/shm"; then echo memory; fi
  ids=$(docker top "$dump_name" -eo pid,comm | awk 'NR > 1 { print $1 }')
  for id in $ids; do
    sudo find "/proc/$id/fd" -lname '* (deleted)' -exec grep -qsaF -e "$dump_marker" {} \; -printf 'open\n'
  done | sort -u
  docker_folder=$(docker info -f '{{.DockerRootDir}}')
  postgres_folder=$(docker volume inspect -f '{{.Mountpoint}}' "${COMPOSE_PROJECT_NAME}_${postgres_volume:-postgres-data}")
  for folder in "$docker_folder" /var/lib/containerd; do
    if sudo test -d "$folder"; then
      sudo find "$folder/" -xdev -path "$postgres_folder" -prune -o -type f -newer "$work/dump-start" -print0
    fi
  done | sudo xargs -0 -r grep -lsaF -e "$dump_marker" | tee "$work/dump-found" | sed 's/.*/disk/' | sort -u || true
}

# The program age is replaced by one that leaves a readable copy in each place. It sends only locked parts:
# a readable one would stay in the volume of S3, and the next search would find it there.
test_dump_search() {
  local tool
  tool=$(planted_tool age 'exec 9>/tmp/TEST-gone && rm /tmp/TEST-gone
tee /tmp/TEST-copy /var/tmp/TEST-copy /proc/self/fd/9 | /usr/bin/age "$@"')
  start_dump test-dump/TEST-planted -v "$tool" -v /var/tmp
  docker pause "$dump_name" >/dev/null || true
  same "dump: the search finds a planted copy in each place" "memory open disk" "$(dump_traces | xargs)"
  docker unpause "$dump_name" >/dev/null || true
  docker kill "$dump_name" >/dev/null || true
  end_dump >/dev/null
}

test_dump_run() {
  start_dump test-dump/TEST-1
  same "dump: the job has a read-only root, no volume and no folder of the host to write to" "true " \
    "$(docker inspect -f '{{.HostConfig.ReadonlyRootfs}} {{range .Mounts}}{{if .RW}}{{.Destination}} {{end}}{{end}}' "$dump_name")"
  docker pause "$dump_name" >/dev/null || true
  same "dump: the search looks while all three programs run" "age pg_dump rclone" \
    "$(docker top "$dump_name" -eo pid,comm | awk '{ print $2 }' | grep -xE 'age|pg_dump|rclone' | LC_ALL=C sort -u | xargs)"
  same "dump: no readable part is in a file" "" "$(dump_traces | xargs)"
  sed 's/^/  found in: /' "$work/dump-found"
  docker unpause "$dump_name" >/dev/null || true
  same "dump: the job ends well" "exit 0" "$(end_dump)"
}

# Keeps the object without the status that "s3" adds
fetch() { # bucket and object
  s3 admin "$1" >/dev/null
  head -c -4 "$work/answer" >"$work/object"
}

opened() { ops_tools -v "$work/backup-key:/key:ro" ops-tools:local age --decrypt --identity /key <"$work/object"; }
hash_only() { sha256sum | cut -d ' ' -f 1; }
has_marker() { grep -caF -e "$dump_marker" | sed 's/^[1-9][0-9]*$/yes/; s/^0$/no/'; }

test_dump_opens() {
  local stored
  fetch test-dump/TEST-1
  stored=$(hash_only <"$work/object")
  same "dump: it is larger than the memory for files" yes \
    "$([[ $(stat -c %s "$work/object") -gt 16777216 ]] && echo yes || echo no)"
  same "dump: the test key opens the object, and the hash is the one from the start" \
    "$(sed -n 's/^dump //p' "$work/dump-out")" "$(opened | hash_only)"
  same "dump: the opened dump holds the marker, the object does not" "yes no" \
    "$(opened | has_marker) $(has_marker <"$work/object")"
  same "dump: PostgreSQL can read the opened dump" "TABLE DATA public test_dump" \
    "$( (opened | ops_tools ops-tools:local pg_restore --list || true) | grep -oE 'TABLE DATA public test_dump')"
  same "dump: the hash of the object was made while writing" "$stored" "$(sed -n 's/^object //p' "$work/dump-out")"
  same "dump: this hash is stored beside the object" "$stored TEST-1 200" "$(s3 admin test-dump/TEST-1.sha256 | xargs)"
}

# Without the lock everything else looks right, so only the marker shows it.
test_dump_readable() {
  same "dump: a planted run without the lock ends well" "exit 0" \
    "$(run_dump test-dump/TEST-readable -v "$(planted_tool age 'exec cat')")"
  fetch test-dump/TEST-readable
  same "dump: the search finds a readable object" yes "$(has_marker <"$work/object")"
}

test_dump_errors() {
  same "dump: a database that is not there" "dump_failed exit 1" "$(run_dump test-dump/TEST-2 -e PGDATABASE=TEST-none)"
  same "dump: a wrong public key" "encrypt_failed exit 1" "$(run_dump test-dump/TEST-2 -e TEST_RECIPIENT=/etc/hostname)"
  same "dump: a bucket that is not there" "upload_failed exit 1" "$(run_dump test-none/TEST-2)"
  same "dump: no hash" "hash_failed exit 1" \
    "$(run_dump test-dump/TEST-2 -v "$(planted_tool sha256sum 'exec cat >/dev/null')")"
  start_dump test-dump/TEST-cut
  docker exec "$dump_name" pkill pg_dump || true
  same "dump: pg_dump dies in the middle" "dump_failed exit 1" "$(end_dump)"
  same "dump: the cut dump is stored, but without its hash" "200 404" \
    "$(status admin -I test-dump/TEST-cut) $(status admin test-dump/TEST-cut.sha256)"
}

test_dump() {
  prepare_dump
  test_dump_search
  test_dump_run
  test_dump_opens
  test_dump_readable
  test_dump_errors
  sql dbname=docvault <<<'DROP TABLE test_dump' >/dev/null
}

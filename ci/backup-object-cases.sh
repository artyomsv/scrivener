#!/usr/bin/env bash
# Cases for steps 2 to 4 of deploy/ops/backup.sh: the copy of the objects, the move of those that are gone,
# the limit, and the delete list. ci/test-local-stack.sh reads this file after ci/backup-cases.sh and
# uses its functions. The tables are small here, so a run of the job needs only seconds.
# shellcheck disable=SC2016 # Texts for the shell in the container.
set -euo pipefail

work=${work:?set by ci/test-local-stack.sh}
# How many objects the first copy holds, so that one object is one percent.
live_objects=100

# Prints the exit code. "s3:" is the storage with the key admin.
change_live() { # commands for bash
  run_again db-init bash -euc '
    export RCLONE_CONFIG_S3_TYPE=s3 RCLONE_CONFIG_S3_PROVIDER=SeaweedFS RCLONE_CONFIG_S3_ENDPOINT=$DOCVAULT_S3_ENDPOINT
    export RCLONE_CONFIG_S3_ACCESS_KEY_ID=admin RCLONE_CONFIG_S3_SECRET_ACCESS_KEY=$(cat /run/secrets/s3_admin)
    export RCLONE_S3_NO_CHECK_BUCKET=true
    mkdir -p /tmp/live/vault/o /tmp/live/corpus/file
    eval "$1"' job "$1" | tail -n 1
}

keys() { # bucket
  s3 admin "$1?list-type=2" | grep -oE '<Key>[^<]+' | cut -d '>' -f 2 | LC_ALL=C sort
}

# The objects of the live buckets, with the names that they have in the copy
live_keys() {
  {
    keys vault | sed 's|^|vault/|'
    keys corpus | sed 's|^|corpus/|'
  } | LC_ALL=C sort
}

copied_keys() { keys backup | sed -n 's|^current/||p'; }
moved_keys() { keys backup | sed -nE 's|^removed/||p'; }
job_objects() { grep -E '^objects ' "$work/dump-out" || true; }

# Files of the bucket "control"
control_traces() { # bucket
  keys "$1" | grep -E '(^|/)(control|deleted|ops)/|TEST-entry' | xargs
}

# Fills the copy to 100 objects. The table has a row for each new object, as the app will have.
test_copy_all() {
  local earlier corpus
  earlier=$(copied_keys | wc -l)
  corpus=$((live_objects - 60 - earlier))
  same "copy: the live buckets are filled" "exit 0" "$(change_live "
    for number in \$(seq -w 101 160); do echo \"TEST-content \$number\" >/tmp/live/vault/o/TEST-\$number; done
    for number in \$(seq -w 101 $((100 + corpus))); do echo TEST-content >/tmp/live/corpus/file/TEST-\$number; done
    rclone copy /tmp/live/vault/ s3:vault/
    rclone copy /tmp/live/corpus/ s3:corpus/")"
  same "copy: there is an entry of the delete list" 200 \
    "$(status app -X PUT --data-binary '{}' control/deleted/1970-01-01/TEST-entry-1.json)"
  sql dbname=docvault >/dev/null <<SQL
CREATE TABLE test_object AS
SELECT 'vault/o/TEST-' || number AS name FROM generate_series(101, 160) AS number
UNION ALL SELECT 'corpus/file/TEST-' || number FROM generate_series(101, 100 + $corpus) AS number;
SQL
  same "copy: the job ends well" "exit 0" "$(run_backup)"
  same "copy: the copy has all live objects and no other" "$(live_keys)" "$(copied_keys)"
  same "copy: these are 100" "$live_objects" "$(copied_keys | wc -l | tr -d ' ')"
  same "copy: the content is the same" "TEST-content 107 200" "$(s3 admin backup/current/vault/o/TEST-107 | xargs)"
  restore_backup docvault
  grep -oE '^(vault/o|corpus/file)/TEST-[0-9]+$' "$work/docvault.sql" | LC_ALL=C sort >"$work/rows" || true
  same "copy: each object that a restored row names is in the copy" "$((60 + corpus)) rows, missing:" \
    "$(wc -l <"$work/rows" | tr -d ' ') rows, missing:$(LC_ALL=C comm -23 "$work/rows" <(copied_keys) | sed 's/^/ /' | tr -d '\n')"
}

test_copy_control() {
  same "copy: the search finds the files of the bucket control" \
    "deleted/1970-01-01/TEST-entry-1.json ops/backup-status.json" "$(control_traces control)"
  same "copy: the normal backup holds no file of the bucket control" "" "$(control_traces backup)"
  same "copy: only the delete list is in its own place" "deleted/1970-01-01/TEST-entry-1.json" "$(keys backup-control | xargs)"
  same "copy: the delete list cannot go to the normal backup" \
    "config_not_valid DOCVAULT_BACKUP_S3_BUCKET_CONTROL exit 1" "$(run_backup -e DOCVAULT_BACKUP_S3_BUCKET_CONTROL=backup)"
  same "copy: a live storage without TLS stops the job" "config_not_valid DOCVAULT_S3_ENDPOINT exit 1" \
    "$(run_backup -e DOCVAULT_S3_ENDPOINT=http://s3.localhost:8333)"
}

# 21 of 100 objects are gone, 5 are new and one has another content.
test_copy_limit() {
  local copied
  copied=$(copied_keys)
  same "limit: the live buckets change" "exit 0" "$(change_live '
    for number in $(seq 101 116); do echo "o/TEST-$number"; done >/tmp/gone-vault
    for number in $(seq 101 105); do echo "file/TEST-$number"; done >/tmp/gone-corpus
    rclone delete --files-from-raw /tmp/gone-vault s3:vault/
    rclone delete --files-from-raw /tmp/gone-corpus s3:corpus/
    rclone deletefile s3:control/deleted/1970-01-01/TEST-entry-1.json
    for number in $(seq 201 205); do echo TEST-new >/tmp/live/vault/o/TEST-$number; done
    echo TEST-changed >/tmp/live/vault/o/TEST-160
    rclone copy /tmp/live/vault/ s3:vault/
    echo "{}" | rclone rcat s3:control/deleted/1970-01-02/TEST-entry-2.json')"
  plant_status limit
  same "limit: with 21% gone the job ends with an error" "too_many_gone exit 1" "$(run_backup)"
  status_stays limit
  same "limit: it counted before" "objects 100 gone 21" "$(job_objects)"
  same "limit: nothing moved" "" "$(moved_keys | xargs)"
  same "limit: the copy has all old objects and the 5 new ones" \
    "$( (echo "$copied" && printf 'vault/o/TEST-%s\n' 201 202 203 204 205) | LC_ALL=C sort)" "$(copied_keys)"
  same "limit: a changed live object does not replace the good copy" "TEST-changed 200 TEST-content 160 200" \
    "$(s3 admin vault/o/TEST-160 | xargs) $(s3 admin backup/current/vault/o/TEST-160 | xargs)"
  same "limit: the copy of the delete list has the new entry and still the old one" \
    "deleted/1970-01-01/TEST-entry-1.json deleted/1970-01-02/TEST-entry-2.json" "$(keys backup-control | xargs)"
}

# The same 21 objects of now 105 are exactly 20%.
test_copy_move() {
  local day gone
  # One after the other: "s3" keeps each answer in the same file.
  copied_keys >"$work/copied"
  live_keys >"$work/live"
  gone=$(LC_ALL=C comm -23 "$work/copied" "$work/live")
  same "move: with 20% gone the job ends well" "exit 0" "$(run_backup)"
  same "move: it counted" "objects 105 gone 21" "$(job_objects)"
  day=$(sed -nE 's/^run ([0-9]{4})([0-9]{2})([0-9]{2})T.*/\1-\2-\3/p' "$work/dump-out")
  # shellcheck disable=SC2001 # A start for each line.
  same "move: the objects that are gone are in the folder of the day" "$(sed "s|^|$day/|" <<<"$gone")" "$(moved_keys)"
  same "move: they have their content" "TEST-content 101 200" "$(s3 admin "backup/removed/$day/vault/o/TEST-101" | xargs)"
  same "move: the copy has the live objects and no other" "$(live_keys)" "$(copied_keys)"
}

# One object is gone, so a run that does not stop would move it.
test_copy_failures() {
  local before folder tool
  same "copy: one object goes" 204 "$(status app -X DELETE vault/o/TEST-201)"
  before=$(keys backup | grep -v '^dumps/')
  plant_status copy
  same "copy: a live bucket that is not there" "copy_failed corpus exit 1" \
    "$(run_backup -e DOCVAULT_S3_BUCKET_CORPUS=test-none -e RCLONE_RETRIES=1)"
  # Not only the last list: the error of an earlier one must not get lost.
  for folder in live:vault/ live:corpus/ backup:backup/current/; do
    tool=$(planted_tool rclone "case \"\$1 \$*\" in
  \"lsf \"*$folder*) exit 3 ;;
esac
export PATH=/usr/bin:/bin
exec rclone \"\$@\"")
    same "copy: a list of $folder that breaks is no empty list" "list_failed exit 1" "$(run_backup -v "$tool")"
  done
  tool=$(planted_tool rclone '[ "$1" != move ] || exit 1
export PATH=/usr/bin:/bin
exec rclone "$@"')
  same "copy: a move that fails" "move_failed exit 1" "$(run_backup -v "$tool")"
  same "copy: after these runs the copy is the same" "$before" "$(keys backup | grep -v '^dumps/')"
  status_stays copy
}

test_backup_copy() {
  test_copy_all
  test_copy_control
  test_copy_limit
  test_copy_move
  test_copy_failures
  sql dbname=docvault <<<'DROP TABLE test_object' >/dev/null
}

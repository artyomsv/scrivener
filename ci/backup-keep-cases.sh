#!/usr/bin/env bash
# Cases for steps 5 to 7 of deploy/ops/backup.sh and for the extra dump: reading back, deletion by age, the
# status file and the request. ci/test-local-stack.sh reads this file after ci/backup-object-cases.sh and
# uses its functions. A planted "date" and "rclone" move the time, so nobody waits. The time here only
# goes forward, because the job refuses names from the future.
# shellcheck disable=SC2016 # Texts for the shell in the container.
set -euo pipefail

work=${work:?set by ci/test-local-stack.sh}
hour=3600
day=$((24 * hour))
# Since when the storage exists, as names of files with the same content
old_run=19700101T000000Z
old_day=1970-01-01

real_tools='export PATH=/usr/bin:/bin
for last; do :; done'

# Both clocks: the one of the job, and the time that the storage tells for the dump of this run.
moved_date() { # seconds
  planted_tool date "$real_tools
case \"\$*\" in *'-d '*) exec date \"\$@\" ;; esac
exec date -u -d \"@\$((\$(date +%s) + $1))\" \"\$@\""
}
moved_storage() { # seconds, more lines for the planted rclone
  planted_tool rclone "$real_tools
case \"\$*\" in *'--format t '*) exec date -u -d \"@\$((\$(date +%s) + $1))\" '+%Y-%m-%d %H:%M:%S' ;; esac
${2:-}
exec rclone \"\$@\""
}
run_moved() { # seconds, more lines for the planted rclone, more options...
  run_backup -v "$(moved_date "$1")" -v "$(moved_storage "$1" "${2:-}")" "${@:3}"
}
run_request() { # as for run_moved
  # shellcheck disable=SC2034 # launch_backup reads it.
  local job_words=(/ops/backup.sh request)
  run_moved "$@"
}

# Damages the first dump when the job has sent the last file of the second one.
damage() { # object, commands that print the new content
  echo "case \"\$*\" in rcat*/keycloak.dump.age.sha256)
  rclone \"\$@\" || exit
  { $2; } | rclone rcat --s3-no-check-bucket \"\${last%/*}/$1\"
  exit ;;
esac"
}

# All that the backup place holds, without the files of the last run
kept() {
  {
    keys backup | grep -v "^$(backup_folder)/" | sed 's|^|backup/|'
    keys backup-control | sed 's|^|backup-control/|'
  } | LC_ALL=C sort
}
dump_folders() { keys backup | sed -n 's|^dumps/\([^/]*\)/.*|\1|p' | uniq | xargs; }
job_deleted() { grep -E '^(deleted|replaced) ' "$work/dump-out" || true; }
folder_only() { basename "$(backup_folder)"; }

put_status() { # content
  same "keep: a status file is planted" 200 "$(status admin -X PUT --data-binary "$1" control/ops/backup-status.json)"
}
put_request() { # content
  same "extra: there is a request" 200 "$(status app -X PUT --data-binary "$1" control/ops/backup-request.json)"
}

nothing_deleted() { # title, expected result, state before, actual result
  same "keep: $1" "$2" "$4"
  same "keep: $1, and nothing is deleted" "" "$(LC_ALL=C comm -23 <(echo "$3") <(kept) | xargs)"
  status_stays "keep: $1"
}

# Files with an old name that the storage got today: this is how a wrong clock leaves them. And files
# with old names in other folders, where the job never may delete.
prepare_keep() {
  local name
  for name in "backup/dumps/$old_run/docvault.dump.age" "backup/removed/$old_day/vault/o/TEST-clock" \
    "backup-control/deleted/$old_day/TEST-clock.json" "backup/TEST-other/$old_run/docvault.dump.age" \
    "backup-control/TEST-other/$old_day/TEST-1.json" "backup/current/vault/dumps/$old_run/docvault.dump.age" \
    "vault/dumps/$old_run/docvault.dump.age"; do
    same "keep: there is $name" 200 "$(status admin -X PUT --data-binary TEST-old "$name")"
  done
}

status_file() {
  s3 admin control/ops/backup-status.json >/dev/null
  head -c -4 "$work/answer"
}

# The real status file, with each number and time replaced by a word
status_form() {
  status_file | sed -E 's/"[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z"/TIME/; s/:[0-9]+/:N/g'
}

test_keep_status() {
  local before bytes=0 name size
  before=$(kept)
  put_status '[
{"kind":"restore_test","endedAt":"1970-01-01T00:00:00Z","seconds":1},
{"kind":"TEST-other","name":"TEST-name"}
]'
  same "keep: a good run" "exit 0" "$(run_backup)"
  same "keep: files with an old name that the storage got today stay" "" \
    "$(LC_ALL=C comm -23 <(echo "$before") <(kept) | grep -v '^backup/current/' | xargs)"
  same "keep: the run says that it deleted nothing" "deleted dumps 0 removed 0 entries 0" "$(job_deleted)"
  same "keep: the status file holds only kind, time, size and count, and the last restore test" '[
{"kind":"restore_test","endedAt":TIME,"seconds":N},
{"kind":"daily_run","endedAt":TIME},
{"kind":"database","endedAt":TIME,"bytes":N,"count":N},
{"kind":"objects","endedAt":TIME,"bytes":N,"count":N}
]' "$(status_form)"
  for name in docvault keycloak; do
    fetch "backup/$(backup_folder)/$name.dump.age"
    size=$(stat -c %s "$work/object")
    bytes=$((bytes + size))
  done
  same "keep: the size and the count of the dumps are right" "\"bytes\":$bytes,\"count\":2" \
    "$(status_file | sed -n '/"database"/s/.*\("bytes".*\)}.*/\1/p')"
  same "keep: the count of the objects is right" "\"count\":$(copied_keys | wc -l | tr -d ' ')" \
    "$(status_file | sed -n '/"objects"/s/.*\("count".*\)}.*/\1/p')"
  same "keep: the end is not before the start" yes "$(status_file |
    sed -n '/"database"/s/.*"endedAt":"\([^"]*\)".*/\1/p' | tr -d ':-' |
    awk -v run="$(folder_only)" '{ print $0 >= run ? "yes" : "no" }')"
}

# A real change of the live side waits in each run, so a run that goes on would move it.
test_keep_clock() {
  local before tool
  plant_status keep
  same "keep: one object goes" 204 "$(status app -X DELETE vault/o/TEST-202)"
  before=$(kept)
  nothing_deleted "the clock of the job is 35 days ahead" "clock_wrong exit 1" "$before" \
    "$(run_backup -v "$(moved_date $((35 * day)))")"
  nothing_deleted "the clock of the storage is 35 days ahead" "clock_wrong exit 1" "$before" \
    "$(run_backup -v "$(moved_storage $((35 * day)))")"
  nothing_deleted "the clock of the job is 35 days behind" "clock_wrong exit 1" "$before" \
    "$(run_backup -v "$(moved_date $((-35 * day)))")"
  # Only the first question for the time gets an old answer, so only the ID of the run is wrong.
  tool=$(planted_tool date "$real_tools
[ -e /tmp/TEST-asked ] || { touch /tmp/TEST-asked && echo 19700102T000000Z && exit; }
exec date \"\$@\"")
  nothing_deleted "the clock jumps while the job runs" "clock_wrong exit 1" "$before" "$(run_backup -v "$tool")"
  same "keep: the dump of this run is still there" \
    "docvault.dump.age docvault.dump.age.sha256 keycloak.dump.age keycloak.dump.age.sha256" "$(backup_objects)"
  same "keep: the object comes back" 200 "$(status app -X PUT --data-binary TEST-back vault/o/TEST-202)"
  # The dump of the first run has a name from the future now.
  nothing_deleted "a name from the future" "name_not_known exit 1" "$before" "$(run_backup)"
  same "keep: this dump goes" "exit 0" "$(change_live 'rclone lsf s3:backup/dumps/ | sort | tail -n 1 >/tmp/last
    rclone purge "s3:backup/dumps/$(cat /tmp/last)"')"
}

test_keep_names() {
  local before name
  before=$(kept)
  for name in backup/dumps/TEST-1 "backup/removed/$old_day/TEST-1" "backup-control/deleted/$old_day/TEST-1"; do
    same "keep: a file that the job does not know: $name" 200 "$(status admin -X PUT --data-binary TEST "$name")"
    nothing_deleted "an unknown name in ${name%/*}" "name_not_known exit 1" "$before" "$(run_moved $((33 * day - hour)))"
    status admin -X DELETE "$name" >/dev/null
  done
}

# One hour before the first limit, the job deletes nothing. The dumps have two days left then.
test_keep_young() {
  local before
  before=$(kept)
  same "keep: 33 days less one hour later the job ends well" "exit 0" "$(run_moved $((33 * day - hour)))"
  same "keep: then no file is deleted" "" \
    "$(LC_ALL=C comm -23 <(echo "$before") <(kept) | xargs)"
  same "keep: the run says so" "deleted dumps 0 removed 0 entries 0" "$(job_deleted)"
}

# All these runs are 35 days later, so without the fault they would delete a lot.
test_keep_faults() {
  local before later=$((35 * day)) folder
  plant_status keep
  before=$(kept)
  nothing_deleted "a damaged dump" "read_back_failed docvault exit 1" "$before" \
    "$(run_moved "$later" "$(damage docvault.dump.age 'echo age-encryption.org/v1; echo TEST')")"
  nothing_deleted "a hash of another dump" "read_back_failed docvault exit 1" "$before" \
    "$(run_moved "$later" "$(damage docvault.dump.age.sha256 'echo TEST')")"
  nothing_deleted "a dump without the lock" "read_back_failed docvault exit 1" "$before" \
    "$(run_moved "$later" "" -v "$(planted_tool age 'exec cat')")"
  nothing_deleted "a dump that is gone" "read_back_failed keycloak exit 1" "$before" \
    "$(run_moved "$later" 'case "$*" in "cat "*keycloak.dump.age) exit 3 ;; esac')"
  for folder in backup:backup/dumps/ backup:backup/removed/ backup:backup-control/deleted/ live:control/deleted/; do
    nothing_deleted "a list of $folder that breaks" "list_failed exit 1" "$before" \
      "$(run_moved "$later" "case \"\$1 \$last\" in 'lsf $folder') exit 3 ;; esac")"
  done
  nothing_deleted "a deletion that fails" "delete_failed exit 1" "$before" \
    "$(run_moved "$later" '[ "$1" != delete ] || exit 1')"
}

# The folders of the runs that are 34 days old or older when it is so much later
old_folders() { # seconds
  local limit
  limit=$(date -u -d "@$(($(date +%s) + $1 - 34 * day))" +%Y%m%dT%H%M%SZ)
  dump_folders | tr ' ' '\n' | awk -v limit="$limit" '$0 <= limit' | xargs
}

test_keep_old() {
  local later=$((35 * day)) young old
  old=$(old_folders "$later")
  young=$(dump_folders | tr ' ' '\n' | grep -vxF -f <(tr ' ' '\n' <<<"$old") | xargs)
  same "keep: there are old and young dumps and moved objects" "yes yes yes" \
    "$([[ $(wc -w <<<"$old") -gt 5 ]] && echo yes) $([[ $(wc -w <<<"$young") -gt 5 ]] && echo yes) $([[ $(moved_keys | wc -l) -gt 20 ]] && echo yes)"
  same "keep: 35 days later the job ends well" "exit 0" "$(run_moved "$later")"
  same "keep: then no old dump is left, and each young one" "$young $(folder_only)" "$(dump_folders)"
  same "keep: this dump is complete" \
    "docvault.dump.age docvault.dump.age.sha256 keycloak.dump.age keycloak.dump.age.sha256" "$(backup_objects)"
  same "keep: no object that moved then is left" "" "$(moved_keys | grep -E "^($old_day|$(date -u +%Y-%m-%d))/" | xargs)"
  same "keep: the delete list stays longer" "$old_day/TEST-clock.json $old_day/TEST-entry-1.json 1970-01-02/TEST-entry-2.json" \
    "$(keys backup-control | sed -n 's|^deleted/||p' | xargs)"
  same "keep: files in other folders stay" "TEST-old 200 TEST-old 200 TEST-old 200 TEST-old 200" \
    "$(for name in "backup/TEST-other/$old_run/docvault.dump.age" "backup-control/TEST-other/$old_day/TEST-1.json" \
      "backup/current/vault/dumps/$old_run/docvault.dump.age" "vault/dumps/$old_run/docvault.dump.age"; do
      s3 admin "$name"
      echo
    done | xargs)"
  same "keep: the copy has the live objects and no other" "$(live_keys)" "$(copied_keys)"
  same "keep: 42 days later the job ends well" "exit 0" "$(run_moved $((42 * day)))"
  same "keep: then only the entry is left that is still on the live side" "1970-01-02/TEST-entry-2.json" \
    "$(keys backup-control | sed -n 's|^deleted/||p' | xargs)"
}

# From here on the time is a fixed one of the 44th day. The day is read only once, at the start of these
# cases: the real day can end while they run, and then the next run would be on the 45th day.
extra_day=0
clock_44() { # hours
  echo $((extra_day * day + $1 * hour - $(date +%s)))
}
time_44() { # minutes and hours, as "12:30"
  date -u -d "@$((extra_day * day))" "+%Y-%m-%dT$1:00Z"
}
extra_folders() { dump_folders | tr ' ' '\n' | grep -e -extra | xargs; }

test_extra() {
  local before first
  extra_day=$(($(date +%s) / day + 44))
  before=$(kept)
  same "extra: without a request there is no dump" "exit 0" "$(run_request "$(clock_44 11)")"
  same "extra: the run says so" "no request" "$(cat "$work/dump-out")"
  same "extra: the daily run of this day ends well" "exit 0" "$(run_moved "$(clock_44 12)")"
  put_request "{\"requestedAt\":\"$(time_44 11:30)\"}"
  before=$(keys backup)
  same "extra: a request that is older than the last good dump" "exit 0 no request" \
    "$(run_request "$(clock_44 13)") $(cat "$work/dump-out")"
  same "extra: these runs change nothing" "$before" "$(keys backup)"
  put_request "{\"requestedAt\":\"$(time_44 12:30)\"}"
  # Old by its name and by the storage. Only the daily run deletes by age.
  same "extra: there is an old dump" 200 "$(status admin -X PUT --data-binary TEST-old "backup/dumps/$old_run/docvault.dump.age")"
  before=$(kept)
  same "extra: a request makes a dump" "exit 0" "$(run_request "$(clock_44 13)")"
  first=$(folder_only)
  same "extra: it is complete" \
    "docvault.dump.age docvault.dump.age.sha256 keycloak.dump.age keycloak.dump.age.sha256" "$(backup_objects)"
  same "extra: its name says what it is" "$first" "$(extra_folders)"
  same "extra: it deletes no other dump" "" "$(LC_ALL=C comm -23 <(echo "$before") <(kept) | xargs)"
  same "extra: the status file has the new time" "$(time_44 13:00 | cut -c 1-14)" \
    "$(status_file | sed -n '/"database"/s/.*"endedAt":"\([^"]\{14\}\).*/\1/p')"
  same "extra: the status file keeps the time of the last daily run" "$(time_44 12:00 | cut -c 1-14)" \
    "$(status_file | sed -n '/"daily_run"/s/.*"endedAt":"\([^"]\{14\}\).*/\1/p')"
  same "extra: the same request makes no second dump" "exit 0 no request" \
    "$(run_request "$(clock_44 14)") $(cat "$work/dump-out")"
  test_extra_again "$first"
}

# A dump that was not read back well is not the last good one, and it replaces no good one.
test_extra_again() { # folder of the first extra dump
  local second before status
  put_request "{\"requestedAt\":\"$(time_44 14:30)\"}"
  before=$(dump_folders)
  same "extra: the next request" "exit 0" "$(run_request "$(clock_44 15)")"
  second=$(folder_only)
  same "extra: its dump replaces the first one, and no other goes" "${before/$1/$second}" "$(dump_folders)"
  put_request "{\"requestedAt\":\"$(time_44 15:30)\"}"
  status=$(status_file)
  same "extra: a damaged dump" "read_back_failed docvault exit 1" \
    "$(run_request "$(clock_44 16)" "$(damage docvault.dump.age 'echo age-encryption.org/v1; echo TEST')")"
  same "extra: then the older one stays, and the status file too" "$second $(folder_only) $status" "$(extra_folders) $(status_file)"
  same "extra: the request still counts" "exit 0" "$(run_request "$(clock_44 17)")"
  same "extra: the good dump replaces both" "$(folder_only)" "$(extra_folders)"
  put_request TEST
  same "extra: a request that nobody can read" "request_not_valid exit 1" "$(run_request "$(clock_44 18)")"
}

test_backup_keep() {
  local start=$SECONDS
  prepare_keep
  test_keep_status
  test_keep_clock
  test_keep_names
  test_keep_young
  test_keep_faults
  test_keep_old
  test_extra
  echo "the cases of ci/backup-keep-cases.sh needed $((SECONDS - start)) seconds"
}

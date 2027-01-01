#!/usr/bin/env bash
# Cases for the stop of deploy/ops/backup.sh: it stays until a person has looked and signed (part 09, section
# 20.2; R02). ci/test-local-stack.sh reads this file after ci/backup-keep-cases.sh and uses its functions, and
# the small copies of ci/backup-object-cases.sh. test_copy_few calls "test_stop". Each run of the job is a
# new container with an empty memory, so what stays is only at the backup place.
# shellcheck disable=SC2016 # Texts for the shell in the container.
# shellcheck disable=SC2154 # "few" and "few_place" come from test_copy_few.
set -euo pipefail

work=${work:?set by ci/test-local-stack.sh}

# What a person types. The answer names objects, so it is not in the log of the runs.
person() { # word...
  # shellcheck disable=SC2034 # launch_backup reads it.
  local job_words=(/ops/backup.sh "$@")
  launch_backup "${few[@]}"
  end_dump
}
shown_state() { sed -n 's/^state //p' "$work/dump-out"; }

person_signs() { # start of the title
  same "$1: a person looks" "exit 0" "$(person look)"
  same "$1: the person confirms this state" "exit 0" "$(person confirm "$(shown_state)")"
}

stop_line() { grep -E '^stop ' "$work/dump-out" || true; }
stop_mark() { # "none", or its first line
  if [[ $(few_keys | grep -cx stop/mark) == 1 ]]; then
    s3 admin "backup/$few_place/stop/mark" | head -n 1
  else
    echo none
  fi
}
# The end of the last run, what it counted, and what moved
few_run() { # as for run_backup
  local end
  end=$(run_backup "${few[@]}" "$@")
  echo "$end $(job_objects) $(few_counts)"
}
few_dumps() { few_keys | sed -n 's|^dumps/\([^/]*\)/.*|\1|p' | uniq | wc -l | tr -d ' '; }
# The folder of the day of the last run
run_day() { sed -nE 's/^run ([0-9]{4})([0-9]{2})([0-9]{2})T.*/\1-\2-\3/p' "$work/dump-out"; }

still_stopped() { # title, what the run counted and what moved, as for run_backup...
  plant_status stop
  same "stop: $1: the run stops and moves nothing" "too_many_gone exit 1 $2" "$(few_run "${@:3}")"
  status_stays "stop: $1"
}

# The job stands still before one command of rclone, the live side changes, and the job goes on. After that one
# more command can break.
run_while() { # the command as a pattern, objects, how many are gone, a line of "case" for the later commands
  local changed
  launch_backup "${few[@]}" -v "$(planted_tool rclone "$real_tools
if [ -e /tmp/TEST-go ]; then
  case \"\$*\" in ${4:-TEST-none) ;;} esac
else
  case \"\$*\" in $1) touch /tmp/TEST-waits && until [ -e /tmp/TEST-go ]; do sleep 0.2; done ;; esac
fi
exec rclone \"\$@\"")"
  wait_for 60 docker exec "$dump_name" test -e /tmp/TEST-waits >/dev/null 2>&1 || true
  changed=$(few_live "$2" "$3")
  docker exec "$dump_name" touch /tmp/TEST-go >/dev/null 2>&1 || true
  echo "live $changed, job $(end_backup) $(job_objects | xargs) $(few_counts)"
}
request_while() { # as for run_while
  # shellcheck disable=SC2034 # launch_backup reads it.
  local job_words=(/ops/backup.sh request)
  run_while "$@"
}

# The files of the last run, and how many files the runs before it have
last_dumps() {
  echo "$(few_keys | sed -n "s|^$(backup_folder)/||p" | xargs), before $(few_keys | grep '^dumps/' | grep -vc "^$(backup_folder)/")"
}

# The example of the ticket: 11 of 50 are 22%, and with 5 new objects 11 of 55 are only 20%.
test_stop_share() {
  local mark
  few_start 50 11 -share
  same "stop: 5 new objects come" "exit 0" "$(few_live 55 11)"
  still_stopped "11 of 50 gone, and the 5 new ones are in the copy" "objects 50 gone 11 moved 0 copy 55"
  mark=$(stop_mark)
  same "stop: the mark says since when, and how many were gone" '{"since":"TIME","objects":50,"gone":11}' \
    "$(sed -E 's/[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z/TIME/' <<<"$mark")"
  still_stopped "the share falls to 11 of 55" "objects 55 gone 11 moved 0 copy 55"
  same "stop: the log of the run says since when" "$(sed -E 's/^\{"since":"([^"]*)".*/stop since \1/' <<<"$mark")" "$(stop_line)"
  same "stop: the storage starts again" yes "$(docker compose restart s3 >/dev/null 2>&1 && echo yes)"
  wait_for 90 is_status 200 admin "backup/$few_place/stop/mark" || true
  wait_for 90 is_status 200 admin "backup/$few_place/current/vault/o/TEST-33" || true
  still_stopped "after a restart" "objects 55 gone 11 moved 0 copy 55"
  same "stop: the mark is the first one" "$mark" "$(stop_mark)"
  test_stop_sign
}

# A sign is only for the state that the person has seen.
test_stop_sign() {
  local old day
  same "sign: a person looks" "exit 0" "$(person look)"
  old=$(shown_state)
  same "sign: the person sees each object that is gone" "6 of vault/o/TEST- 5 of corpus/file/TEST-" \
    "$(grep -c '^gone vault/o/TEST-' "$work/dump-out") of vault/o/TEST- $(grep -c '^gone corpus/file/TEST-' "$work/dump-out") of corpus/file/TEST-"
  same "sign: the person sees numbers, share and time" \
    "bucket vault objects 33 gone 6 bucket corpus objects 22 gone 5 $(stop_mark | sed -E 's/^\{"since":"([^"]*)".*/stop since \1/'), then 11 of 50 objects were gone now 11 of 55 objects are gone, 20.0%" \
    "$(grep -vE '^(objects|gone|state) ' "$work/dump-out" | xargs)"
  same "sign: one more object goes" "exit 0" "$(few_live 55 12)"
  same "sign: a sign for an older state is refused" "state_changed exit 1" "$(person confirm "$old")"
  still_stopped "the older state was not signed" "objects 55 gone 12 moved 0 copy 55"
  person_signs "sign, for 12 objects"
  same "sign: looking and signing move nothing" "moved 0 copy 55" "$(few_counts)"
  same "sign: another object goes after the sign" "exit 0" "$(few_live 55 13)"
  still_stopped "the sign does not cover an object that went later" "objects 55 gone 13 moved 0 copy 55"
  same "sign: the run says how many are not signed" "signed 12 not signed 1" "$(grep '^signed ' "$work/dump-out")"
  person_signs "sign, for the right state"
  same "sign: the next run goes on" "exit 0 objects 55 gone 13 moved 13 copy 42" "$(few_run)"
  day=$(run_day)
  same "sign: the objects are in the folder of this day, and none is deleted" "13 removed/$day deleted dumps 0 removed 0 entries 0" \
    "$(few_keys | grep -c "^removed/$day/") removed/$day $(job_deleted)"
  same "sign: the mark is gone" none "$(stop_mark)"
  same "sign: the run after it is a normal one" "exit 0 objects 42 gone 0 moved 13 copy 42" "$(few_run)"
}

test_stop_back() {
  few_start 50 11 -back
  few_stopped 50 11
  same "stop: one of the 11 objects comes back" "exit 0" "$(few_live 50 10)"
  still_stopped "10 of 50 are still gone" "objects 50 gone 10 moved 0 copy 50"
  same "stop: all objects come back" "exit 0" "$(few_live 50 0)"
  still_stopped "nothing is gone any more" "objects 50 gone 0 moved 0 copy 50"
  person_signs "stop, after this repair"
  same "stop: after the sign the job ends well" "exit 0 objects 50 gone 0 moved 0 copy 50" "$(few_run)"
  same "stop: a sign without a stop is refused" "no_stop exit 1" "$(person confirm "$(printf 0 | hash_only)")"
  same "stop: a sign without a state is refused" "config_not_valid state exit 1" "$(person confirm)"
  same "stop: without a stop a person sees this too" "exit 0 no stop" "$(person look) $(tail -n 1 "$work/dump-out")"
}

# Ten objects moved on the first day, and 11 more are gone. Without the stop a run 40 days later would delete
# the ten and the old dumps.
test_stop_later() {
  local later=$((40 * 24 * 3600)) first day move
  few_start 60 10 -later
  # An own place for the delete list too: after 40 days a run also deletes old entries there.
  few+=(-e "DOCVAULT_BACKUP_S3_BUCKET_CONTROL=backup-control/$few_place")
  few_moved 60 10 "$(run_backup "${few[@]}")"
  first=$(run_day)
  same "later: 11 more objects go" "exit 0" "$(few_live 60 21)"
  still_stopped "the first day" "objects 50 gone 11 moved 10 copy 50"
  move=(-v "$(moved_date "$later")" -v "$(moved_storage "$later")")
  still_stopped "40 days later" "objects 50 gone 11 moved 10 copy 50" "${move[@]}"
  same "later: no old dump is gone, and the old objects in removed/ stay" "4 dumps, 10 in removed/$first" \
    "$(few_dumps) dumps, $(few_keys | grep -c "^removed/$first/") in removed/$first"
  test_stop_extra "$later"
  person_signs "later"
  same "later: after the sign the run goes on" "exit 0" "$(run_moved "$later" "" "${few[@]}")"
  day=$(run_day)
  same "later: the 11 objects start their time in removed/ now, and the ten have ended theirs" \
    "11 in removed/$day, moved 11 copy 39" "$(few_keys | grep -c "^removed/$day/") in removed/$day, $(few_counts)"
  # The daily run and the two extra dumps of the 40th day, and this run.
  same "later: now the old dumps are gone" 4 "$(few_dumps)"
  same "later: the own place of the delete list goes" "exit 0" "$(change_live 'rclone purge s3:backup-control/TEST-few')"
}

# An extra dump must not wait for a person. But it deletes nothing, and it does not hide the stop.
test_stop_extra() { # seconds
  local number
  put_request '{"requestedAt":"1970-01-01T00:00:00Z"}'
  for number in 1 2; do
    put_status '[
{"kind":"daily_run","endedAt":"1970-01-01T00:00:00Z"}
]'
    same "later: extra dump $number ends well during the stop" "exit 0" "$(run_request "$1" "" "${few[@]}")"
    same "later: extra dump $number says that the copy is stopped" yes "$([[ $(stop_line) == 'stop since '[0-9]* ]] && echo yes)"
    same "later: extra dump $number leaves the old time of the daily run, so the alarm stays" 1970-01-01T00:00:00Z \
      "$(status_file | sed -n '/"daily_run"/s/.*"endedAt":"\([^"]*\)".*/\1/p')"
  done
  same "later: both extra dumps are there, and nothing moved" "6 dumps, moved 10 copy 50" "$(few_dumps) dumps, $(few_counts)"
  same "later: the request goes" 204 "$(status admin -X DELETE control/ops/backup-request.json)"
}

# One object is gone, so a run that takes an unreadable mark for no mark would end well and move it.
test_stop_unreadable() {
  local fault
  few_start 50 1 -unreadable
  for fault in '"lsf "*/stop/*) exit 3 ;;' '"cat "*/stop/mark*) exit 3 ;;'; do
    if [[ $fault == '"cat'* ]]; then
      same "mark: there is a good one" 200 "$(status admin -X PUT --data-binary '{"since":"1970-01-01T00:00:00Z","objects":50,"gone":11}' "backup/$few_place/stop/mark")"
    fi
    plant_status mark
    same "mark: it cannot be read (${fault%%)*}): nothing moves" "stop_not_read exit 1 objects 50 gone 1 moved 0 copy 50" \
      "$(few_run -v "$(planted_tool rclone "$real_tools
case \"\$*\" in $fault esac
exec rclone \"\$@\"")")"
    status_stays mark
    same "mark: nobody can sign a mark that nobody can read" "stop_not_read exit 1" \
      "$(few+=(-v "$work/tools/rclone:/usr/local/bin/rclone:ro") && person look)"
  done
  same "mark: another file is beside it" 200 "$(status admin -X PUT --data-binary TEST "backup/$few_place/stop/TEST-1")"
  same "mark: then nothing moves either" "stop_not_read exit 1 objects 50 gone 1 moved 0 copy 50" "$(few_run)"
  same "mark: this file goes" 204 "$(status admin -X DELETE "backup/$few_place/stop/TEST-1")"
  same "mark: its content is damaged" 200 "$(status admin -X PUT --data-binary TEST "backup/$few_place/stop/mark")"
  same "mark: with this content nothing moves" "stop_not_read exit 1 objects 50 gone 1 moved 0 copy 50" "$(few_run)"
  person_signs "mark, a damaged one"
  same "mark: after the sign the run goes on" "exit 0 objects 50 gone 1 moved 1 copy 49" "$(few_run)"
}

# 11 of 50 are gone on the day when nobody can say if there is a stop. No mark remembers the loss, so the 5 new
# objects must not come into the copy. Else the next run would count 11 of 55 and move the 11.
test_stop_unread_loss() {
  local broken='case "$*" in "lsf "*/stop/*) exit 3 ;; esac'
  few_start 50 11 -unread
  same "unread: 5 new objects come" "exit 0" "$(few_live 55 11)"
  plant_status unread
  same "unread: 11 of 50 gone and no list of stop/: nothing moves, and the new ones are not copied" \
    "stop_not_read exit 1 objects 50 gone 11 moved 0 copy 50" \
    "$(few_run -v "$(planted_tool rclone "$real_tools
$broken
exec rclone \"\$@\"")")"
  same "unread: another file is below stop/" 200 "$(status admin -X PUT --data-binary TEST "backup/$few_place/stop/TEST-1")"
  same "unread: 11 of 50 gone and this file: nothing moves, and the new ones are not copied" \
    "stop_not_read exit 1 objects 50 gone 11 moved 0 copy 50" "$(few_run)"
  same "unread: this file goes" 204 "$(status admin -X DELETE "backup/$few_place/stop/TEST-1")"
  put_request '{"requestedAt":"1970-01-01T00:00:00Z"}'
  same "unread: an extra run does not copy them either, and it leaves no dump" \
    "stop_not_read exit 1 3 dumps, moved 0 copy 50" "$(run_request 0 "$broken" "${few[@]}") $(few_dumps) dumps, $(few_counts)"
  same "unread: the request goes" 204 "$(status admin -X DELETE control/ops/backup-request.json)"
  status_stays unread
  same "unread: there is no mark" none "$(stop_mark)"
  still_stopped "the healthy run after the unread list" "objects 50 gone 11 moved 0 copy 55"
  still_stopped "the second healthy run after the unread list" "objects 55 gone 11 moved 0 copy 55"
  # A damaged mark is there for the next run too, so the new objects can come.
  same "unread: the mark is damaged" 200 "$(status admin -X PUT --data-binary TEST "backup/$few_place/stop/mark")"
  same "unread: 5 more new objects come, and 2 more go" "exit 0" "$(few_live 60 13)"
  same "unread: with a damaged mark they are copied, also above the limits" "stop_not_read exit 1 objects 55 gone 13 moved 0 copy 60" "$(few_run)"
  same "unread: the damaged mark still stops the next run" "stop_not_read exit 1 objects 60 gone 13 moved 0 copy 60" "$(few_run)"
}

# The app asks for an extra dump after the loss and before the daily run. It copies the 5 new objects, so it
# must write the mark first.
test_stop_extra_first() {
  few_start 50 11 -extra
  same "extra first: 5 new objects come" "exit 0" "$(few_live 55 11)"
  put_request '{"requestedAt":"1970-01-01T00:00:00Z"}'
  plant_status "extra first"
  same "extra first: the mark cannot be written: no new object, and no dump" \
    "too_many_gone stop_not_written exit 1 1 dumps, moved 0 copy 50" \
    "$(run_request 0 'case "$*" in rcat*/stop/mark) cat >/dev/null; exit 1 ;; esac' "${few[@]}") $(few_dumps) dumps, $(few_counts)"
  status_stays "extra first"
  same "extra first: it ends well and copies the new objects" "exit 0 objects 50 gone 11 objects 50 gone 11 moved 0 copy 55" \
    "$(run_request 0 "" "${few[@]}") $(job_objects | xargs) $(few_counts)"
  same "extra first: it has written the mark" '"objects":50,"gone":11}' "$(stop_mark | cut -d , -f 2-)"
  same "extra first: the request goes" 204 "$(status admin -X DELETE control/ops/backup-request.json)"
  still_stopped "the daily run after an extra dump" "objects 55 gone 11 moved 0 copy 55"
}

# 11 of 55 are exactly 20%, and 10 of 40 are not more than 10. So neither stops.
second_limit() { # objects, how many go during the dumps
  few_start "$1" 0 -limit
  plant_status "second count"
  same "second count: $2 of $1 go during the dumps: this is no stop" \
    "live exit 0, job exit 0 objects $1 gone 0 objects $1 gone $2 moved 0 copy $1, mark none" \
    "$(request_while 'rcat*/docvault.dump.age' "$1" "$2"), mark $(stop_mark)"
}

# The first count of an extra run finds nothing. Then 11 of 50 objects go and 5 new ones come while it sends its
# dumps. Without a second count the copy holds 55, and the next daily run counts only 11 of 55.
test_stop_second_count() {
  local during='rcat*/docvault.dump.age'
  few_start 50 0 -second
  put_request '{"requestedAt":"1970-01-01T00:00:00Z"}'
  plant_status "second count"
  same "second count: 11 of 50 go during the dumps, and the mark cannot be written: no new object is copied" \
    "live exit 0, job too_many_gone stop_not_written exit 1 objects 50 gone 0 objects 50 gone 11 moved 0 copy 50" \
    "$(request_while "$during" 55 11 'rcat*/stop/mark) cat >/dev/null; exit 1 ;;')"
  same "second count: these dumps have no hash, so they are no good backup, and the one before is complete" \
    "docvault.dump.age keycloak.dump.age, before 4" "$(last_dumps)"
  same "second count: the objects come back" "exit 0" "$(few_live 50 0)"
  same "second count: 11 of 50 go during the dumps, and nobody can read stop/: no new object is copied" \
    "live exit 0, job stop_not_read exit 1 objects 50 gone 0 objects 50 gone 11 moved 0 copy 50" \
    "$(request_while "$during" 55 11 '"lsf "*/stop/*) exit 3 ;;')"
  same "second count: these dumps have no hash either" "docvault.dump.age keycloak.dump.age, before 6" "$(last_dumps)"
  status_stays "second count"
  same "second count: then there is no mark" none "$(stop_mark)"
  same "second count: the objects come back again" "exit 0" "$(few_live 50 0)"
  same "second count: 11 of 50 go during the dumps: the run stops as after the first count" \
    "live exit 0, job exit 0 objects 50 gone 0 objects 50 gone 11 moved 0 copy 55" "$(request_while "$during" 55 11)"
  same "second count: the mark says 11 of 50" '"objects":50,"gone":11}' "$(stop_mark | cut -d , -f 2-)"
  same "second count: each object of these dumps is in the copy, so they are complete" \
    "docvault.dump.age docvault.dump.age.sha256 keycloak.dump.age keycloak.dump.age.sha256, before 8" "$(last_dumps)"
  still_stopped "the daily run after a loss during the dumps of an extra run" "objects 55 gone 11 moved 0 copy 55"
  second_limit 55 11
  second_limit 40 10
  same "second count: the request goes" 204 "$(status admin -X DELETE control/ops/backup-request.json)"
}

# An extra run with one broken command of rclone
request_broken() { # a line of "case"
  # shellcheck disable=SC2034 # launch_backup reads it.
  local job_words=(/ops/backup.sh request)
  few_run -v "$(planted_tool rclone "$real_tools
case \"\$*\" in $1 esac
exec rclone \"\$@\"")" | xargs
}

# Without a complete copy, the rows of a dump can name objects that are not in the copy. So an extra run that ends
# before this leaves no good dump. 3 of the 5 new objects are in vault, which is copied first.
test_stop_no_copy() {
  local no_list='"lsf "*"--format t "*) exit 3 ;;' no_corpus='copy*/current/corpus/*) exit 1 ;;'
  few_start 50 0 -no-copy
  same "no copy: 5 new objects come" "exit 0" "$(few_live 55 0)"
  put_request '{"requestedAt":"1970-01-01T00:00:00Z"}'
  plant_status "no copy"
  same "no copy: the list just after the dumps breaks" "list_failed exit 1 objects 50 gone 0 moved 0 copy 50" "$(request_broken "$no_list")"
  same "no copy: after this list the dumps have no hash" "docvault.dump.age keycloak.dump.age, before 4" "$(last_dumps)"
  same "no copy: the list breaks, and one hash cannot be deleted" \
    "list_failed delete_failed keycloak exit 1 objects 50 gone 0 moved 0 copy 50" \
    "$(request_broken "$no_list deletefile*/keycloak.dump.age.sha256) exit 1 ;;")"
  same "no copy: the other hash is gone all the same" \
    "docvault.dump.age keycloak.dump.age keycloak.dump.age.sha256, before 6" "$(last_dumps)"
  same "no copy: the second dump cannot be sent" "upload_failed keycloak_failed exit 1 objects 50 gone 0 moved 0 copy 50" \
    "$(request_broken 'rcat*/keycloak.dump.age) cat >/dev/null; exit 1 ;;')"
  same "no copy: then the first one has no hash either" "docvault.dump.age, before 9" "$(last_dumps)"
  same "no copy: the copy breaks after 3 of 5 new objects" \
    "copy_failed corpus exit 1 objects 50 gone 0 objects 50 gone 0 moved 0 copy 53" "$(request_broken "$no_corpus")"
  same "no copy: after half a copy the dumps have no hash" "docvault.dump.age keycloak.dump.age, before 10" "$(last_dumps)"
  same "no copy: the request goes" 204 "$(status admin -X DELETE control/ops/backup-request.json)"
  same "no copy: the copy of a daily run breaks" "copy_failed corpus exit 1 objects 53 gone 0 moved 0 copy 53" \
    "$(few_run -v "$(planted_tool rclone "$real_tools
case \"\$*\" in $no_corpus esac
exec rclone \"\$@\"")")"
  same "no copy: the dumps of a daily run keep their hashes" \
    "docvault.dump.age docvault.dump.age.sha256 keycloak.dump.age keycloak.dump.age.sha256, before 12" "$(last_dumps)"
  status_stays "no copy"
}

# The daily run counts after its dumps. What comes between this count and the copy is in no count yet, so it waits
# for the next run. Else 11 that go and 5 that come in this time are only 11 of 57 in the next run.
test_stop_late() {
  few_start 50 0 -late
  same "late: 5 new objects come" "exit 0" "$(few_live 55 0)"
  same "late: 4 of them go after the count, all of vault and one of corpus: no error, and the fifth is copied" \
    "live exit 0, job exit 0 objects 50 gone 0 moved 0 copy 51" "$(run_while '"lsf "*/stop/*' 51 0)"
  same "late: one new object comes before the run" "exit 0" "$(few_live 52 0)"
  same "late: 11 go and 5 come after the count: only the one new object of the count is copied" \
    "live exit 0, job exit 0 objects 51 gone 0 moved 0 copy 52" "$(run_while '"lsf "*/stop/*' 57 11)"
  still_stopped "the run after a loss between count and copy" "objects 52 gone 11 moved 0 copy 57"
}

# The new objects are not in the copy then. Else the next run would count 11 of 55 and go on.
test_stop_not_written() {
  local tool
  few_start 50 11 -write
  same "mark: 5 new objects come" "exit 0" "$(few_live 55 11)"
  tool=$(planted_tool rclone "$real_tools
case \"\$*\" in rcat*/stop/mark) cat >/dev/null; exit 1 ;; esac
exec rclone \"\$@\"")
  plant_status mark
  same "mark: it cannot be written: the run stops all the same" \
    "too_many_gone stop_not_written exit 1 objects 50 gone 11 moved 0 copy 50" "$(few_run -v "$tool")"
  status_stays mark
  same "mark: then there is none" none "$(stop_mark)"
  still_stopped "the run after it" "objects 50 gone 11 moved 0 copy 55"
  same "mark: a person looks" "exit 0" "$(person look)"
  same "mark: the sign cannot be written" "stop_not_written exit 1" \
    "$(few+=(-v "$tool") && person confirm "$(shown_state)")"
  still_stopped "a sign that was not written" "objects 55 gone 11 moved 0 copy 55"
}

# A signed move that breaks, and a stop by another run while this one copies
test_stop_broken() {
  few_start 50 11 -broken
  few_stopped 50 11
  person_signs "broken"
  same "broken: the signed move breaks after 4 objects" "move_failed exit 1 objects 50 gone 11 moved 4 copy 46" \
    "$(few_run -v "$(planted_tool rclone "$real_tools
[ \"\$1\" = move ] || exec rclone \"\$@\"
head -n 4 /tmp/gone >/tmp/TEST-part
cp /tmp/TEST-part /tmp/gone
rclone \"\$@\"
exit 1")")"
  same "broken: the sign covers the rest, and then the mark cannot be deleted" \
    "delete_failed exit 1 objects 46 gone 7 moved 11 copy 39" \
    "$(few_run -v "$(planted_tool rclone "$real_tools
case \"\$*\" in deletefile*/stop/mark) exit 1 ;; esac
exec rclone \"\$@\"")")"
  same "broken: the sign is used up, and the mark is still there" '"objects":50,"gone":11}' "$(stop_mark | cut -d , -f 2-)"
  same "broken: the same objects come back" "exit 0" "$(few_live 50 0)"
  still_stopped "the same objects are back after the sign" "objects 39 gone 0 moved 11 copy 50"
  same "broken: the same objects go again" "exit 0" "$(few_live 50 11)"
  still_stopped "the same objects go again after the sign" "objects 50 gone 11 moved 11 copy 50"
  person_signs "broken, a second time"
  same "broken: the mark can be neither deleted nor written" \
    "delete_failed stop_not_written exit 1 objects 50 gone 11 moved 11 copy 39" \
    "$(few_run -v "$(planted_tool rclone "$real_tools
case \"\$*\" in
  deletefile*/stop/mark) exit 1 ;;
  rcat*/stop/mark) cat >/dev/null; exit 1 ;;
esac
exec rclone \"\$@\"")")"
  same "broken: then the sign is still there" 1 "$(stop_mark | grep -c '"signed":11,')"
  status_stays broken
  same "broken: the next good run ends the stop" "exit 0 objects 39 gone 0 moved 11 copy 39, mark none" "$(few_run), mark $(stop_mark)"
  few_start 50 1 -two
  plant_status two
  same "two runs: another run stops the copy while this one copies" "too_many_gone exit 1 objects 50 gone 1 moved 0 copy 50" \
    "$(few_run -v "$(planted_tool rclone "$real_tools
case \"\$*\" in copy*/deleted/*)
  echo '{\"since\":\"1970-01-01T00:00:00Z\",\"objects\":50,\"gone\":11}' |
    rclone rcat --s3-no-check-bucket backup:backup/$few_place/stop/mark ;;
esac
exec rclone \"\$@\"")")"
  status_stays two
}

test_stop() {
  local start=$SECONDS
  test_stop_share
  test_stop_back
  test_stop_later
  test_stop_unreadable
  test_stop_unread_loss
  test_stop_extra_first
  test_stop_second_count
  test_stop_no_copy
  test_stop_late
  test_stop_not_written
  test_stop_broken
  echo "the cases of ci/backup-stop-cases.sh needed $((SECONDS - start)) seconds"
}

# Trial: one planted fault after the other, each with the cases that must find it
fault() { # name, script of deploy/ops, commands for sed, cases...
  local case file=$work/tools/TEST-$2
  fault_name=
  sed "$3" "$work/deploy/ops/$2" >"$file"
  chmod 755 "$file"
  fault_name="[$1] "
  echo "== fault $1"
  diff "$work/deploy/ops/$2" "$file" | sed 's/^/  planted: /' || true
  same "the fault is in the script" yes "$(cmp -s "$work/deploy/ops/$2" "$file" && echo no || echo yes)"
  planted_scripts=(-v "$file:/ops/$2:ro")
  for case in "${@:4}"; do "$case"; done
  planted_scripts=()
  fault_name=
}

trial_faults() {
  local extra='/^extra_run() {$/,/^}$/' second
  second="$extra { /^  send_dumps$/,/^  copy_objects$/"
  fault "A no second count" backup.sh "$second s/^  count_and_decide$/  :/; }" test_stop_second_count
  fault "B the second count permits more" backup.sh "$second s/^  count_and_decide$/  max_gone=30\n&/; }" test_stop_second_count
  fault "C the second count permits less" backup.sh "$second s/^  count_and_decide$/  max_gone=10 max_gone_objects=5\n&/; }" test_stop_second_count
  fault "D the run copies although the second count stopped it" backup.sh "$second s/^  count_and_decide$/  (count_and_decide) || true/; }" test_stop_second_count
  fault "E the dumps without a copy keep their hash" backup.sh '/void_dumps; fi$/d' test_stop_second_count test_stop_no_copy
  fault "F the copy also takes what nobody has counted" backup.sh 's/^    copy_new "$bucket" ||/    copy "$(live_bucket "$bucket")" "$place\/current\/$bucket\/" ||/' test_stop_late
  fault "G a sign counts again when the mark cannot be deleted" backup-stop.sh '/^    write_mark "{/,/stop_not_written$/d' test_stop_broken
  fault "H the flag comes only after the dumps" backup.sh "$extra { /^  no_copy_yet=yes$/d; s/^  send_dumps$/&\n  no_copy_yet=yes/; }" test_stop_no_copy
  fault "I the flag goes before the copy" backup.sh "$extra { /^  no_copy_yet=$/d; s/^  copy_objects$/  no_copy_yet=\n&/; }" test_stop_no_copy
  fault "J a hash that stays is not said" backup.sh 's/^      echo "backup.sh: delete_failed $database" >&2$/      true/' test_stop_no_copy
  fault "K a daily run takes its hashes away too" backup.sh 's/^no_copy_yet=$/no_copy_yet=yes/' test_stop_no_copy
  fault "L a counted object that goes is an error" backup.sh 's/--files-from-raw - --no-traverse/& --error-on-no-transfer/' test_stop_late
  fault "M nobody hears that the sign is still there" backup-stop.sh 's/^      fail delete_failed stop_not_written$/      true/' test_stop_broken
}

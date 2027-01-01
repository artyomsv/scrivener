#!/usr/bin/env bash
# Steps 5 to 7 of the backup job (docs/spec/09-build-deploy-operate.md, section 20.2): it reads the new dumps
# back, deletes what is too old, and writes the status file. backup.sh reads this file; it is no
# program of its own. The only thing here that deletes is "delete_names", and it works only below
# three folders of the backup place.
# shellcheck disable=SC2154 # "run", "mode" and "place" come from backup.sh.

day=86400
# So far the clocks of the job and of the storage may be apart, in seconds.
clock_slack=3600
time_form='[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}'
date_form='[0-9]{4}-[0-9]{2}-[0-9]{2}'
dump_form='[0-9]{8}T[0-9]{6}Z(-extra)?/(docvault|keycloak)[.]dump[.]age([.]sha256)?'

at() { # seconds, format
  date -u -d "@$1" "+$2"
}

# Lines "<time>;<name>". It is the time of the storage and not the one that the job sent with the object.
list_times() { # folder
  rclone lsf --recursive --files-only --fast-list --use-server-modtime --format tp "$1" 2>/dev/null
}

# What both clocks say just after the dumps. The storage made its time when it stored the last file.
read_clocks() {
  local stored
  job_time=$(date -u +%s)
  stored=$(rclone lsf --files-only --use-server-modtime --format t "$place/dumps/$run/" 2>/dev/null |
    LC_ALL=C sort | tail -n 1) || fail list_failed
  [[ $stored =~ ^$time_form$ ]] || fail list_failed
  storage_time=$(date -u -d "$stored" +%s) || fail list_failed
}

# Sets "now", the earlier one of both clocks, so a small difference deletes too late and not too
# early. The ID of the run must fit too: then no rule by age can take the dumps of this run.
check_clocks() {
  local apart=$((job_time - storage_time)) started
  ((${apart#-} <= clock_slack)) || fail clock_wrong
  now=$((apart < 0 ? job_time : storage_time))
  started=$(date -u -d "${run:0:4}-${run:4:2}-${run:6:2} ${run:9:2}:${run:11:2}:${run:13:2}" +%s) || fail clock_wrong
  ((started <= now + clock_slack && started >= now - day)) || fail clock_wrong
}

# The job has no key that opens the dump. So it looks at the first line of age, the size and the hash.
read_back() { # database, hash that was made while writing
  local object=$place/dumps/$run/$1.dump.age first read size
  first=$(rclone cat --count 22 "$object" 2>/dev/null | tr -d '\0') || fail read_back_failed "$1"
  [[ $first == age-encryption.org/v1 ]] || fail read_back_failed "$1"
  # Output 3 leads around the pipe, and "read" waits until both numbers are there.
  read=$({
    rclone cat "$object" 2>/dev/null | tee >(wc -c | sed 's/^ */size /' >&3) | sha256sum | sed 's/ .*//; s/^/hash /' >&3
  } 3>&1) || fail read_back_failed "$1"
  size=$(sed -n 's/^size //p' <<<"$read")
  [[ $(sed -n 's/^hash //p' <<<"$read") == "$2" ]] || fail read_back_failed "$1"
  rclone lsf --files-only --format sp "$place/dumps/$run/" 2>/dev/null | grep -xF "$size;$1.dump.age" >/dev/null ||
    fail read_back_failed "$1"
  [[ $(rclone cat "$object.sha256" 2>/dev/null) == "$2  $1.dump.age" ]] || fail read_back_failed "$1"
  dump_bytes=$((${dump_bytes:-0} + size))
}

# Prints the old names of a list. The name and the storage must both say that it is old: after a run
# with a wrong clock, a new file has an old name. A name that the job does not know, or one from the
# future, stops everything, because then nobody knows its age.
old_names() { # list, form of a name, last old name, last old time at the storage, last possible name
  if grep -qvE "^$time_form;$2\$" "$1"; then fail name_not_known; fi
  awk -v last="$3" -v stored="$4" -v newest="$5" '
    { name = substr($0, 21, length(last)) }
    name > newest { exit 3 }
    name <= last && substr($0, 1, 19) <= stored { print substr($0, 21) }' "$1" || fail name_not_known
}

# With "max-delete" rclone stops when it would ever take more than the names of the list.
delete_names() { # folder, file with the names
  local count
  count=$(wc -l <"$2")
  [[ $count -gt 0 ]] || return 0
  rclone delete --files-from-raw "$2" --max-delete "$count" "$1" >/dev/null 2>&1 || fail delete_failed
}

# Makes all lists before the first deletion. A folder of a day holds files until its last minute, so
# its age counts from the next day.
delete_old() {
  local time='%Y-%m-%d %H:%M:%S' id=%Y%m%dT%H%M%SZ entries=backup:$DOCVAULT_BACKUP_S3_BUCKET_CONTROL/deleted/
  rm -f /tmp/copied /tmp/live /tmp/gone /tmp/new
  list_times "$place/dumps/" >/tmp/dumps || fail list_failed
  list_times "$place/removed/" >/tmp/removed || fail list_failed
  list_times "$entries" >/tmp/entries || fail list_failed
  list "$(live_bucket control)deleted/" | LC_ALL=C sort >/tmp/live-entries || fail list_failed
  # The age of a dump is that of its run. Not each run needs the same time until its files are stored.
  old_names /tmp/dumps "$dump_form" "$(at $((now - 34 * day)) "$id")" \
    "$(at $((now - 34 * day + clock_slack)) "$time")" "$(at $((now + clock_slack)) "$id")" >/tmp/old-dumps
  old_names /tmp/removed "$date_form/(vault|corpus)/.+" "$(at $((now - 34 * day)) %Y-%m-%d)" \
    "$(at $((now - 33 * day)) "$time")" "$(at $((now + day)) %Y-%m-%d)" >/tmp/old-removed
  old_names /tmp/entries "$date_form/[^/]+[.]json" "$(at $((now - 41 * day)) %Y-%m-%d)" \
    "$(at $((now - 40 * day)) "$time")" "$(at $((now + day)) %Y-%m-%d)" >/tmp/old-copies
  # The next run would copy an entry again that is still on the live side.
  LC_ALL=C sort /tmp/old-copies | LC_ALL=C comm -23 - /tmp/live-entries >/tmp/old-entries || fail list_failed
  delete_names "$place/dumps/" /tmp/old-dumps
  delete_names "$place/removed/" /tmp/old-removed
  delete_names "$entries" /tmp/old-entries
  echo "deleted dumps $(wc -l </tmp/old-dumps) removed $(wc -l </tmp/old-removed) entries $(wc -l </tmp/old-entries)"
}

# Only one extra dump of a day stays. The dump of the daily run has another name and always stays.
replace_extra() {
  list_times "$place/dumps/" >/tmp/dumps || fail list_failed
  awk -v day="${run:0:8}T" -v run="${run:0:16}" '
    { name = substr($0, 21) }
    name ~ /^[0-9]+T[0-9]+Z-extra\/(docvault|keycloak)[.]dump[.]age([.]sha256)?$/ &&
      substr(name, 1, 9) == day && substr(name, 1, 16) < run { print name }' /tmp/dumps >/tmp/old-dumps ||
    fail list_failed
  delete_names "$place/dumps/" /tmp/old-dumps
  echo "replaced dumps $(wc -l </tmp/old-dumps)"
}

# Prints a file of the folder "ops" in the bucket control, or nothing when it is not there
control_file() { # name
  local names
  names=$(list "$(live_bucket control)ops/") || return 1
  if grep -qxF "$1" <<<"$names"; then rclone cat "$(live_bucket control)ops/$1" 2>/dev/null; fi
}

# Prints one entry of the old status file, or nothing when it is not there
old_entry() { # status file, kind, form of the other fields
  grep -xE "\{\"kind\":\"$2\",\"endedAt\":\"[0-9TZ:-]+\"$3\},?" <<<"$1" | head -n 1 | sed 's/,*$/,/' || true
}

# The entry of the last restore test is from another program, so it stays. An extra dump also leaves the
# entry "daily_run": else a good extra dump would hide that the daily run fails.
write_status() {
  local ended objects old tested daily
  objects=$(rclone size --json --fast-list "$place/current/" 2>/dev/null) || fail list_failed
  [[ $objects =~ \"count\":([0-9]+),\"bytes\":([0-9]+) ]] || fail list_failed
  objects="\"bytes\":${BASH_REMATCH[2]},\"count\":${BASH_REMATCH[1]}"
  old=$(control_file backup-status.json) || fail status_failed
  tested=$(old_entry "$old" restore_test ',"seconds":[0-9]+')
  ended=$(date -u +%Y-%m-%dT%H:%M:%SZ)
  daily="{\"kind\":\"daily_run\",\"endedAt\":\"$ended\"},"
  if [[ $mode == request ]]; then daily=$(old_entry "$old" daily_run ''); fi
  {
    echo '['
    [[ -z $tested ]] || echo "$tested"
    [[ -z $daily ]] || echo "$daily"
    echo "{\"kind\":\"database\",\"endedAt\":\"$ended\",\"bytes\":$dump_bytes,\"count\":2},"
    echo "{\"kind\":\"objects\",\"endedAt\":\"$ended\",$objects}"
    echo ']'
  } | rclone rcat --s3-no-check-bucket "status:$DOCVAULT_S3_BUCKET_CONTROL/ops/backup-status.json" >/dev/null 2>&1 ||
    fail status_failed
}

# Prints the ID of the last good run, or nothing. The status file says when it ended. A run that was
# not read back well can have all four files too, but it is later than that.
last_good() {
  local status ended
  status=$(control_file backup-status.json) || return 1
  ended=$(sed -nE 's/^\{"kind":"database","endedAt":"([0-9]{4})-([0-9]{2})-([0-9]{2}T[0-9]{2}):([0-9]{2}):([0-9]{2}Z)".*/\1\2\3\4\5/p' <<<"$status")
  [[ -n $ended ]] || return 0
  list "$place/dumps/" >/tmp/names || return 1
  sed -nE "\\#^$dump_form\$#s#/.*##p" /tmp/names | LC_ALL=C sort | uniq -c |
    awk -v ended="$ended" '$1 == 4 && substr($2, 1, 16) <= ended { last = $2 } END { print last }' || return 1
}

# True if somebody asked after the start of the last good run. In the same second counts as after.
is_requested() {
  local text good asked
  local form='^\{"requestedAt":"([0-9]{4})-([0-9]{2})-([0-9]{2}T[0-9]{2}):([0-9]{2}):([0-9]{2})([.][0-9]+)?Z"\}$'
  text=$(control_file backup-request.json) || fail list_failed
  [[ -n $text ]] || return 1
  [[ $text =~ $form ]] || fail request_not_valid
  asked=${BASH_REMATCH[1]}${BASH_REMATCH[2]}${BASH_REMATCH[3]}${BASH_REMATCH[4]}${BASH_REMATCH[5]}Z
  good=$(last_good) || fail list_failed
  [[ -z $good || ! $asked < ${good:0:16} ]]
}

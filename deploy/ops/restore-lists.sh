#!/usr/bin/env bash
# The part "lists" of restore.sh (docs/spec/09-build-deploy-operate.md, section 21, step 7): it joins the copied
# delete list and the one of the old live bucket "control", compares them with each other and with the old
# database, and brings all entries into the new bucket. restore.sh reads this file; it is no program of its own.
#
# The yes to the list is not here: a person gives it with "confirm-delete-list" after this part.
# A list is a file with the lines "<key> <type> <vault or -> <target> <time>", where the key is <day>/<ID>.json.
# shellcheck disable=SC2016,SC2154 # Programs of awk; "place", "day", "real", "record" and the words come from restore.sh.

key_form="[0-9]{4}-[0-9]{2}-[0-9]{2}/${id_form}[.]json"
# Exactly what the service writes (part 02, section 14.3). For one other file it refuses the whole list.
at_form='"at":"([0-9]{4}-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])T([01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9]([.][0-9]{1,9})?Z)"'
record_entry='\{"vaultId":"('$id_form')","targetType":"(DOCUMENT|UPLOAD|UNLOCK_METHOD)","targetId":"('$id_form')",'$at_form'\}'
account_entry='\{("vaultId":"('$id_form')",)?"targetType":"ACCOUNT","sub":"('$id_form')",'$at_form'\}'

# Writes the list /tmp/<name>-list, and the keys of what is no good entry into /tmp/<name>-bad. Returns 1 when the
# storage gives no good answer: this is never an empty list.
read_list() { # bucket with its remote, name
  local files=/tmp/$2-files
  rm -rf "$files"
  mkdir "$files"
  : >"/tmp/$2-lines"
  list "$1/deleted/" >"/tmp/$2-names" || return 1
  # The name and the size first, so a strange file never comes into the memory.
  awk -F ';' '$1 > 0 && $1 <= 4096' "/tmp/$2-names" | sed 's/^[0-9]*;//' | grep -xE "$key_form" >"/tmp/$2-keys" || true
  if [[ -s /tmp/$2-keys ]]; then
    rclone copy --files-from-raw "/tmp/$2-keys" --no-traverse "$1/deleted/" "$files/" >/dev/null 2>&1 || return 1
    [[ $(find "$files" -type f | wc -l) == "$(wc -l <"/tmp/$2-keys")" ]] || return 1
    (cd "$files" && xargs awk '
      FNR == 1 { if (name) print name " " text; name = FILENAME; text = $0 }
      FNR == 2 { text = text " more lines" }
      END { if (name) print name " " text }' <"/tmp/$2-keys") >"/tmp/$2-lines"
  fi
  sed -nE -e "s#^($key_form) $record_entry\$#\\1 \\3 \\2 \\4 \\5#p" \
    -e "s#^($key_form) $account_entry\$#\\1 ACCOUNT \\3 \\4 \\5#p" "/tmp/$2-lines" |
    sed 's/ ACCOUNT  / ACCOUNT - /' | LC_ALL=C sort >"/tmp/$2-list"
  cut -d ' ' -f 1 "/tmp/$2-list" | LC_ALL=C sort | LC_ALL=C comm -13 - \
    <(sed 's/^[0-9]*;//' "/tmp/$2-names" | LC_ALL=C sort) >"/tmp/$2-bad"
  rm -rf "$files" "/tmp/$2-lines"
}

# The copied list is only as new as the last good backup.
read_copied() {
  if read_list "backup:$DOCVAULT_BACKUP_S3_BUCKET_CONTROL" copied; then
    echo "copied entries $(wc -l </tmp/copied-list)"
  else
    : >/tmp/copied-list
    : >/tmp/copied-bad
    echo "copied not_reached"
    ask no_copied_list "the copied delete list is missing, so each deleted record of the last 40 days can come back"
  fi
}

# Is it really the bucket of before? The new one answers too, and it is empty. Prints why not, or nothing.
why_not_old() {
  local text own form='^\{"installationId":"('$id_form')","bucket":"([a-z]+)"\}$'
  list "old:$DOCVAULT_OLD_S3_BUCKET_CONTROL/ops/" >/dev/null || { echo not_reached && return 0; }
  text=$(rclone cat "old:$DOCVAULT_OLD_S3_BUCKET_CONTROL/$marker" 2>/dev/null) || true
  own=$(sql docvault <<<'SELECT id FROM ops.installation') || fail database_failed
  if [[ ! $text =~ $form ]]; then
    echo no_marker
  elif [[ ${BASH_REMATCH[2]} != control ]]; then
    echo other_bucket
  elif [[ ${BASH_REMATCH[1]} == "$own" ]]; then
    echo new_marker
  fi
}

# Each record that was deleted after the last copy is only in this list. Nobody can say when this copy was: a run with
# good dumps can have failed before it copied the list, and only the lost bucket knows the last good run. But a record
# that was deleted before the restored run is not in its rows. So this time is never too late.
read_live() {
  local reason
  live=yes
  reason=$(why_not_old)
  if [[ -z $reason ]]; then read_list "old:$DOCVAULT_OLD_S3_BUCKET_CONTROL" live || reason=not_reached; fi
  if [[ -z $reason ]]; then
    echo "live entries $(wc -l </tmp/live-list)"
    return 0
  fi
  live=
  : >/tmp/live-list
  : >/tmp/live-bad
  echo "live $reason"
  ask no_live_list "each record that was deleted after $(run_time "$(field run)") can come back"
}

# An ID is the one of a task, so it names one record. The same entry with another time is normal: each new try of a
# deletion writes it again. Another target says that somebody changed a list, and a false entry deletes a good
# record for ever. So a live entry with another target than the copied one is left out, on each day ("changed").
# When one list alone names two targets, nobody knows the true one, and none of them is taken ("unclear").
join_lists() {
  local name
  for name in all changed unclear only-live copied-taken live-taken; do : >"/tmp/$name"; done
  awk '
    { id = $1; sub(".*/", "", id); what = $2 " " $3 " " $4 }
    { from = FILENAME == "/tmp/copied-list" ? "copied" : "live" }
    from == "copied" { there[$1] = what }
    from == "live" && there[$1] == what { next }
    !(id in first) { first[id] = what; list[id] = from }
    first[id] != what && list[id] == from { unclear[id] }
    { key[NR] = $1; type[NR] = $2; ids[NR] = id; named[NR] = what; lists[NR] = from; line[NR] = $0 }
    END {
      for (i = 1; i <= NR; i++) {
        if (!(i in key)) continue
        shown = "deleted/" key[i] " " type[i]
        if (ids[i] in unclear) print "unclear " shown >"/tmp/unclear"
        else if (named[i] != first[ids[i]]) print "changed " shown >"/tmp/changed"
        else {
          print line[i] >"/tmp/all"
          print key[i] >("/tmp/" lists[i] "-taken")
          if (lists[i] == "live") print "only_live " shown >"/tmp/only-live"
        }
      }
    }' /tmp/copied-list /tmp/live-list || fail list_failed
  LC_ALL=C sort -o /tmp/all /tmp/all
}

compare_lists() {
  local bad changed unclear
  join_lists
  cat /tmp/changed /tmp/unclear
  cat /tmp/copied-bad /tmp/live-bad | LC_ALL=C sort -u | LC_ALL=C sed 's/[^ -~]/?/g; s/^/not_valid deleted\//' | tee /tmp/bad
  changed=$(wc -l </tmp/changed)
  [[ $changed == 0 ]] ||
    ask "entries_changed_$changed" "the live list names another target. The copied entry counts, and these are left out"
  unclear=$(wc -l </tmp/unclear)
  [[ $unclear == 0 ]] ||
    ask "entries_unclear_$unclear" "one list names two targets under one ID. None of them is taken, and a deleted one comes back"
  bad=$(wc -l </tmp/bad)
  [[ $bad == 0 ]] || ask "entries_left_out_$bad" "these files are no good entries, and their records come back"
}

# An entry leaves the live list after L73. When the last copy is older, it can be in neither place. A run that is newer
# than the last copy failed, or it is the one of another bucket: people used that one last, and it has their deletions.
check_last_copy() {
  local ended age newest limit=${DOCVAULT_DELETE_LIST_DAYS:-40}
  [[ -n $live ]] || return 0
  ended=$(rclone cat "old:$DOCVAULT_OLD_S3_BUCKET_CONTROL/ops/backup-status.json" 2>/dev/null |
    sed -nE 's/^\{"kind":"objects","endedAt":"([0-9-]{10})T([0-9:]{8})Z".*/\1 \2/p') || true
  if [[ -z $ended ]]; then
    ask last_copy_unknown "nobody knows when the list was last copied, so an entry can be in neither place"
    return 0
  fi
  age=$((($(date -u +%s) - $(seconds_of "$ended")) / day))
  echo "last copy $ended, $age days ago"
  if ((age >= limit - 1)); then ask last_copy_old "an entry can be older than $limit days and in neither place"; fi
  read_runs
  newest=$(newest_run)
  if [[ -n $newest ]] && (($(run_seconds "$newest") > $(seconds_of "$ended"))); then
    ask newer_run "$newest began after the last copy. It failed, or people last used another bucket than this old one"
  fi
}

# A dump that somebody kept longer than the entries live has records whose entries are gone by age, in both places.
check_run_age() {
  local run age limit=${DOCVAULT_DELETE_LIST_DAYS:-40}
  run=$(field run)
  age=$((($(date -u +%s) - $(run_seconds "$run")) / day))
  if ((age >= limit - 1)); then
    ask run_old "the backup is $age days old, and entries of more than $limit days are gone in both places"
  fi
}

old_sql() {
  local address=${DOCVAULT_OLD_PGADDRESS:-}
  # Only the address is another one: the certificate has the name of the host.
  if [[ -n $address ]]; then address=$(getent hosts "$address" | awk '{ print $1; exit }') || return 1; fi
  PGOPTIONS='-c default_transaction_read_only=on' psql -X -q -w -At -F ' ' -v ON_ERROR_STOP=1 \
    "host=$DOCVAULT_OLD_PGHOST ${address:+hostaddr=$address} user=docvault_backup dbname=docvault" 2>/dev/null
}

# Returns 1 without an answer. This can be right: the old database can be lost.
read_tasks() {
  [[ -n ${DOCVAULT_OLD_PGHOST:-} ]] || { echo "old_database not_given" && return 1; }
  if ! old_sql >/tmp/tasks <<<"SELECT id, target_type, coalesce(vault_id::text, '-'), coalesce(target_id::text, sub),
      state, state = 'RUNNING' OR finished_at > now() - interval '${DOCVAULT_DELETE_LIST_DAYS:-40} days'
    FROM vault.deletion_task ORDER BY id"; then
    echo "old_database no_answer"
    return 1
  fi
}

# Compares all entries with the tasks of the old database: the name of an entry is the ID of its task. This finds a
# false entry that is in both lists. Such an entry is left out, as the ones of join_lists, and then the record of its
# task has no entry, so it is in the notes. "no_task" alone says nothing: the deletion of an account removes the other
# tasks of the user, and after 30 days each finished one goes. Without an old database that answered before, the false
# entry would be taken in silence.
compare_tasks() {
  local other
  if ! read_tasks; then
    [[ $(field old) != answered ]] ||
      ask old_database_gone "it answered before. Nobody sees any more which entries are false and which are missing"
    return 0
  fi
  if [[ -n $real && -z $(field old) ]]; then set_field old answered; fi
  awk '
    FILENAME == "/tmp/tasks" { what[$1] = $2 " " $4; vault[$1] = $3; state[$1] = $5; next }
    { id = $1; sub(".*/", "", id); sub("[.]json$", "", id) }
    !(id in what) { print "no_task deleted/" $1 " " $2; next }
    what[id] != $2 " " $4 || ($2 != "ACCOUNT" && vault[id] != $3) || state[id] !~ /^(RUNNING|DONE)$/ {
      print "other_task deleted/" $1 " " $2 }' /tmp/tasks /tmp/all >/tmp/checked
  cat /tmp/checked
  leave_out_other_tasks
  awk '
    FILENAME == "/tmp/all" { id = $1; sub(".*/", "", id); sub("[.]json$", "", id); entry[id]; next }
    $6 == "t" && $5 ~ /^(RUNNING|DONE)$/ && !($1 in entry) { print "note " $2 " target " $4 " vault " $3 }' \
    /tmp/all /tmp/tasks >/tmp/notes
  keep_returning
  cat /tmp/notes
  echo "old_database tasks $(wc -l </tmp/tasks) no_task $(grep -c '^no_task' /tmp/checked || true) notes $(wc -l </tmp/notes)"
  other=$(grep -c '^other_task' /tmp/checked || true)
  [[ $other == 0 ]] || ask "entries_not_of_task_$other" "the old database names another record or no deletion. These entries are left out"
  [[ ! -s /tmp/notes ]] ||
    ask "deletions_not_listed_$(wc -l </tmp/notes)" "these records were deleted, but no entry says so. They come back"
}

# What write_list takes, without the lines "other_task"
leave_out_other_tasks() {
  local name
  sed -nE 's/^other_task ([^ ]+) .*/\1/p' /tmp/checked >/tmp/other
  for name in all copied-taken live-taken only-live; do
    awk 'FILENAME == "/tmp/other" { other[$1]; next }
      !($2 in other) && !(("deleted/" $1) in other)' /tmp/other "/tmp/$name" >/tmp/taken
    mv /tmp/taken "/tmp/$name"
  done
}

# Comes after all comparisons, so it shows only what the new bucket gets.
show_entries() {
  cat /tmp/only-live
  sed -nE 's/^([^ ]+) ACCOUNT .*/account deleted\/\1 deletes the whole vault and its login/p' /tmp/all
  echo "entries $(wc -l </tmp/all) only_live $(wc -l </tmp/only-live)"
}

# A record that is not in the backup cannot come back. An account can: its login is in another database.
keep_returning() {
  local notes
  notes=$(grep -xE "note [A-Z_]+ target $id_form vault ($id_form|-)" /tmp/notes) || return 0
  sql docvault >/tmp/notes <<<"SELECT line FROM regexp_split_to_table('$notes', E'\\n') AS line
    WHERE CASE split_part(line, ' ', 2)
      WHEN 'DOCUMENT' THEN EXISTS (SELECT FROM vault.document WHERE id = split_part(line, ' ', 4)::uuid)
      WHEN 'UPLOAD' THEN EXISTS (SELECT FROM vault.upload WHERE id = split_part(line, ' ', 4)::uuid)
      ELSE true END" || fail database_failed
}

# A new bucket has no entry. Later it may hold only what this part brings.
check_new_list() {
  read_list "new:$DOCVAULT_S3_BUCKET_CONTROL" new || fail bucket_not_reached control
  [[ -s /tmp/new-names ]] || return 0
  [[ $(field control) == "$DOCVAULT_S3_BUCKET_CONTROL" && ! -s /tmp/new-bad ]] || fail bucket_not_empty control
  [[ -z $(LC_ALL=C comm -23 /tmp/new-list /tmp/all) ]] || fail bucket_not_empty control
}

write_list() {
  if [[ -z $(field control) ]]; then set_field control "$DOCVAULT_S3_BUCKET_CONTROL"; fi
  if [[ -s /tmp/copied-taken ]]; then
    copy_named "backup:$DOCVAULT_BACKUP_S3_BUCKET_CONTROL/deleted/" control deleted/ </tmp/copied-taken || fail copy_failed
  fi
  if [[ -s /tmp/live-taken ]]; then
    copy_named "old:$DOCVAULT_OLD_S3_BUCKET_CONTROL/deleted/" control deleted/ </tmp/live-taken || fail copy_failed
  fi
  read_list "new:$DOCVAULT_S3_BUCKET_CONTROL" new || fail bucket_not_reached control
  cmp -s /tmp/new-list /tmp/all || fail copy_failed
  set_field entries "$(wc -l </tmp/all)"
}

restore_lists() {
  require_nobody
  require_database
  require_objects
  require_markers
  read_copied
  read_live
  compare_lists
  check_last_copy
  check_run_age
  compare_tasks
  show_entries
  check_new_list
  end_of_questions
  [[ -n $real ]] || return 0
  write_list
}

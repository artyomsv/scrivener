#!/usr/bin/env bash
# The part "objects" of restore.sh (docs/spec/09-build-deploy-operate.md, section 21, step 5): it copies the files
# that the restored rows name into the new bucket "vault". restore.sh reads this file; it is no program of its own.
#
# A file comes from current/. One that was deleted after this backup lies in removed/<date>/. A file without a
# row stays where it is: nobody has its key, and it can be one that a person deleted.
# shellcheck disable=SC2154 # "place", "real", "record" and "marker" come from restore.sh.

# Writes the lines "<key> <size in S3>" of the complete files. The row has the size before the lock: the envelope
# adds 42 bytes, and 16 for each part of 1 MiB (part 01, section 5). A file of a write that never ended has no row
# in STORED, and the service deletes the one in DELETE_PENDING anyway.
list_wanted() {
  [[ $(sql docvault <<<"SELECT count(*) FROM vault.stored_object WHERE state = 'STORED' AND format_version <> 1") == 0 ]] ||
    fail format_not_known
  sql docvault >/tmp/wanted <<<"SELECT 'o/' || object_name || ' ' ||
      padded_bytes + 42 + 16 * ((padded_bytes + 40 + 1048559) / 1048560)
    FROM vault.stored_object WHERE state = 'STORED' ORDER BY object_name" || fail database_failed
}

# Sets what the new bucket has: /tmp/there. A new bucket is empty. Later it may hold only our files and our marker.
list_there() {
  local bucket=$DOCVAULT_S3_BUCKET_VAULT
  list "new:$bucket/" >/tmp/names || fail bucket_not_reached vault
  sed -E 's/^([0-9]+);(.*)$/\2 \1/' /tmp/names | grep -v "^$marker " >/tmp/there || true
  [[ -s /tmp/names ]] || return 0
  [[ $(field vault) == "$bucket" ]] || fail bucket_not_empty vault
  # A marker comes from "mark-storage". The one of another installation says that this is no new bucket.
  if grep -qF ";$marker" /tmp/names; then is_ours vault || fail bucket_not_empty vault; fi
  awk 'FILENAME == "/tmp/wanted" { wanted[$1]; next } !($1 in wanted) { found = 1 } END { exit found }' \
    /tmp/wanted /tmp/there || fail bucket_not_empty vault
}

# Splits the wanted files: /tmp/open has "<folder of the backup place> <key>" of those to copy, /tmp/missing the ones
# that are nowhere, and /tmp/wrong the ones that have another size. /tmp/damaged has those with another size in the new
# bucket and a good copy in the backup: nothing is lost there. The newest removed/<date>/ comes first.
plan_objects() {
  list "$place/current/vault/" >/tmp/current || fail backup_not_reached
  list "$place/removed/" >/tmp/removed || fail backup_not_reached
  : >/tmp/open
  : >/tmp/missing
  : >/tmp/wrong
  : >/tmp/damaged
  {
    sed -nE 's#^([0-9]+);(o/[^/ ]+)$#\2 \1 current/vault/#p' /tmp/current
    sed -nE 's#^([0-9]+);([0-9-]{10}/vault/)(o/[^/ ]+)$#\3 \1 removed/\2#p' /tmp/removed | LC_ALL=C sort -r -k 3
  } >/tmp/copies
  awk '
    FILENAME == "/tmp/wanted" { size[$1] = $2; next }
    FILENAME == "/tmp/there" { if ($1 in size) { if (size[$1] == $2) good[$1]; else bad[$1] } next }
    $1 in size { if (size[$1] != $2) other[$1]; else if (!($1 in from)) from[$1] = $3 }
    END {
      for (key in size) {
        if (key in good) continue
        else if (key in bad && key in from) print key >"/tmp/damaged"
        else if (key in bad) print key >"/tmp/wrong"
        else if (key in from) print from[key], key >"/tmp/open"
        else if (key in other) print key >"/tmp/wrong"
        else print key >"/tmp/missing"
      }
    }' /tmp/wanted /tmp/there /tmp/copies || fail list_failed
}

show_objects() {
  local folder count
  echo "files of the rows $(wc -l </tmp/wanted)"
  echo "files there $(wc -l </tmp/there)"
  while read -r count folder; do
    echo "files from $folder $count"
  done < <(cut -d ' ' -f 1 /tmp/open | LC_ALL=C sort | uniq -c)
  LC_ALL=C sort /tmp/missing | sed 's/^/missing /'
  LC_ALL=C sort /tmp/wrong | sed 's/^/wrong_size /'
  LC_ALL=C sort /tmp/damaged | sed 's/^/damaged_here /'
}

look_at_objects() {
  list_wanted
  list_there
  plan_objects
}

# The number of files that are not there or are damaged. The owner knows it, or it is 0.
count_lost() {
  cat /tmp/missing /tmp/wrong | wc -l
}

# For the parts after this one
require_objects() {
  [[ -n $(field files) ]] || fail objects_not_done
  look_at_objects
  [[ ! -s /tmp/open && ! -s /tmp/damaged && $(count_lost) == "$(field missing)" ]] || fail objects_not_done
}

restore_objects() {
  local folder lost
  require_nobody
  require_database
  look_at_objects
  show_objects
  # No question for the owner: the backup has them, and a file that is there is never replaced.
  [[ ! -s /tmp/damaged ]] || fail new_file_damaged
  lost=$(count_lost)
  if [[ $lost -gt 0 ]]; then ask "objects_missing_$lost" "these files are in no place of the backup, so nobody can open them"; fi
  end_of_questions
  [[ -n $real ]] || return 0
  # From now on a file in this bucket is ours.
  if [[ -z $(field vault) ]]; then set_field vault "$DOCVAULT_S3_BUCKET_VAULT"; fi
  while read -r folder; do
    sed -n "s#^$folder ##p" /tmp/open | copy_named "$place/$folder" vault "" || fail copy_failed
  done < <(cut -d ' ' -f 1 /tmp/open | LC_ALL=C sort -u)
  look_at_objects
  [[ ! -s /tmp/open && ! -s /tmp/damaged && $(count_lost) == "$lost" ]] || fail copy_failed
  set_field missing "$lost"
  set_field files "$(wc -l </tmp/there)"
  echo "files $(field files) bytes $(awk '{ sum += $2 } END { printf "%d", sum }' /tmp/there) missing $lost"
}

# The marker that "mark-storage" wrote: this bucket, in its role, belongs to the restored database.
is_ours() { # name of the bucket in the specification
  local own bucket=DOCVAULT_S3_BUCKET_${1^^}
  own=$(sql docvault <<<'SELECT id FROM ops.installation') || fail database_failed
  [[ $(rclone cat "new:${!bucket}/$marker" 2>/dev/null) == "{\"installationId\":\"$own\",\"bucket\":\"$1\"}" ]]
}

require_markers() {
  local bucket
  for bucket in vault control; do
    is_ours "$bucket" || fail not_marked "$bucket"
  done
}

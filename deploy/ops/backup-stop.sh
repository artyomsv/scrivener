#!/usr/bin/env bash
# The stop of the backup job (docs/spec/09-build-deploy-operate.md, section 20.2): too many objects are gone at
# once, so nothing moves and nothing is deleted until a person has looked. backup.sh reads this file; it is
# no program of its own.
#
# The mark of the stop is the object "stop/mark" beside the copy. Its first line says since when, and how
# many objects were gone. After the sign of a person it also holds the names that this person has seen.
# Only these objects may move then, and only once. The mark goes after the move, and nothing else ends a stop.
# shellcheck disable=SC2034,SC2154 # "place", "before" and "gone" come from backup.sh, and it reads "hold".

# The job stops when more of the copied objects are gone than both limits: L84 in percent, and L85 as a
# number. In a small copy each normal deletion is a large part.
max_gone=20
max_gone_objects=10
mark_time='[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z'
mark_form='^\{"since":"('$mark_time'|unknown)","objects":([0-9]+),"gone":([0-9]+)(,"signedAt":"'$mark_time'","signed":([0-9]+),"names":"([0-9a-f]{64})")?\}$'

# Sets "stop": "no", "yes", "damaged" when the mark has no known content, or "unknown" when nobody can say
# if there is one. Only an empty list without an error means "no".
read_stop() {
  local names text
  stop=unknown since=unknown first_objects=0 first_gone=0 signed='' signed_hash='' mark_line=''
  names=$(list "$place/stop/") || return 0
  if [[ -z $names ]]; then
    stop=no
    return 0
  fi
  [[ $names == mark ]] || return 0
  # The names after the first line can be many, and here they are not needed.
  text=$(rclone cat --count 400 "$place/stop/mark" 2>/dev/null | tr -d '\0') || return 0
  mark_line=${text%%$'\n'*}
  stop=damaged
  [[ $mark_line =~ $mark_form ]] || return 0
  stop=yes since=${BASH_REMATCH[1]} first_objects=${BASH_REMATCH[2]} first_gone=${BASH_REMATCH[3]}
  signed=${BASH_REMATCH[5]} signed_hash=${BASH_REMATCH[6]}
}

# Writes the mark and reads it back: else it is not true. Only a sign, and its end, replace an existing mark.
write_mark() { # first line, file with the names
  { echo "$1" && cat "$2"; } | rclone rcat --s3-no-check-bucket "$place/stop/mark" >/dev/null 2>&1 || return 1
  read_stop
  [[ $stop == yes && $mark_line == "$1" ]]
}

mark_now() { date -u +%Y-%m-%dT%H:%M:%SZ; }
names_hash() { sha256sum <"$1" | cut -d ' ' -f 1; }

# True if a person has seen each object that is gone now. Else "hold" says why not.
is_covered() {
  [[ -n $signed ]] || return 1
  hold=stop_not_read
  # The memory for files is small, and these two are not needed any more.
  rm -f /tmp/copied /tmp/live
  rclone cat "$place/stop/mark" 2>/dev/null | tail -n +2 >/tmp/signed || return 1
  [[ $(names_hash /tmp/signed) == "$signed_hash" ]] || return 1
  hold=too_many_gone
  LC_ALL=C comm -23 /tmp/gone /tmp/signed >/tmp/not-signed || return 1
  echo "signed $signed not signed $(wc -l </tmp/not-signed)"
  [[ ! -s /tmp/not-signed ]] || return 1
  hold=
}

is_too_many() { ((gone > max_gone_objects && gone * 100 > before * max_gone)); }

# Sets "hold": the code of a run that may move and delete nothing, or nothing. It comes before each copy of
# new objects. With too many gone, the copy gets larger only when a mark is there for sure. Else the run ends
# here, and the next one counts the same and stops too.
decide_stop() {
  hold=
  read_stop
  case $stop in
    no)
      is_too_many || return 0
      hold=too_many_gone
      write_mark "{\"since\":\"$(mark_now)\",\"objects\":$before,\"gone\":$gone}" /dev/null ||
        fail too_many_gone stop_not_written
      ;;
    yes) is_covered || hold=${hold:-too_many_gone} ;;
    damaged) hold=stop_not_read ;;
    *)
      if is_too_many; then fail stop_not_read; fi
      hold=stop_not_read
      ;;
  esac
  echo "stop since $since"
}

# Just before a move or a deletion. Another run can have stopped the copy since the start of this one, or a
# person has signed another state.
check_stop() {
  local line=$mark_line
  read_stop
  [[ $stop == no || $stop == yes ]] || fail stop_not_read
  [[ $mark_line == "$line" ]] || fail too_many_gone
}

# After the move. A sign counts once. When the mark cannot be deleted, it stays without the sign: else the same
# objects could come back, go again and move, and nobody has looked.
end_stop() {
  [[ $stop == yes ]] || return 0
  if ! rclone deletefile "$place/stop/mark" >/dev/null 2>&1; then
    write_mark "{\"since\":\"$since\",\"objects\":$first_objects,\"gone\":$first_gone}" /dev/null ||
      fail delete_failed stop_not_written
    fail delete_failed
  fi
  stop=no mark_line=''
}

# The state that a person confirms: this stop and exactly these objects.
state_of_stop() {
  { echo "$since" && cat /tmp/gone; } | sha256sum | cut -d ' ' -f 1
}

read_state() {
  list_copied
  count_gone
  read_stop
  [[ $stop != unknown ]] || fail stop_not_read
}

# For a person. The names of the objects are only random IDs.
show_stop() {
  local bucket
  read_state
  if [[ $stop == no ]]; then
    echo "no stop"
    return 0
  fi
  LC_ALL=C sed 's/[^ -~]/?/g; s/^/gone /' /tmp/gone
  for bucket in "${buckets[@]}"; do
    echo "bucket $bucket objects $(grep -c "^$bucket/" /tmp/copied || true) gone $(grep -c "^$bucket/" /tmp/gone || true)"
  done
  if [[ $stop == yes ]]; then
    echo "stop since $since, then $first_gone of $first_objects objects were gone"
  else
    echo "stop since unknown, because the mark is damaged"
  fi
  awk -v gone="$gone" -v all="$before" \
    'BEGIN { printf "now %d of %d objects are gone, %.1f%%\n", gone, all, all ? gone * 100 / all : 0 }'
  echo "state $(state_of_stop)"
}

# The sign of a person. It never moves or deletes an object: the next daily run does this.
sign_stop() { # state
  local line
  [[ $1 =~ ^[0-9a-f]{64}$ ]] || fail config_not_valid state
  read_state
  [[ $stop != no ]] || fail no_stop
  [[ $(state_of_stop) == "$1" ]] || fail state_changed
  line="{\"since\":\"$since\",\"objects\":$first_objects,\"gone\":$first_gone"
  line+=",\"signedAt\":\"$(mark_now)\",\"signed\":$gone,\"names\":\"$(names_hash /tmp/gone)\"}"
  write_mark "$line" /tmp/gone || fail stop_not_written
  is_covered || fail stop_not_written
  echo "signed: the next daily run moves these $gone objects to removed/"
}

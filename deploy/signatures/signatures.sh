#!/usr/bin/env bash
# Loads the virus signatures of ClamAV into the volume clam-signatures (docs/spec/09-build-deploy-operate.md,
# section 14.4). It is the only job that brings files from the internet to the sandboxes.
#
#   signatures.sh daily   loads once a day, and never ends
#   signatures.sh once    loads now
#   signatures.sh check   red when there is no set, or when it is 6 days old or older
#
# The volume:
#   download/     the folder of freshclam. No sandbox can read it. It stays, so nothing is loaded twice.
#                 The lock is there too: who can open a file can also hold its lock, even on a read-only mount
#   set.*/        complete sets of three checked files. Two stay: the one in use and the one before
#   current       link to the set in use. It moves in one step, so a scan never sees half a set
#   previous      link to the set before
#   signatures-at the date of daily.cvd in "current", for the runner
#   next          when "daily" loads again, in seconds
#
# Each fault keeps the old set. The output has fixed codes, numbers and dates, and no message of a tool.
set -euo pipefail
umask 022
export LC_ALL=C

root=/var/tmp # A new volume gets the mode of this folder in the image: each user can write
config=/docvault/signatures/freshclam.conf
files=(main.cvd daily.cvd bytecode.cvd)
day=86400
longest=30m # For one load. freshclam itself ends only a connection that sends nothing
retry=14400 # After a fault. The servers permit one question in an hour
warn_days=3
error_days=6 # From 7 days on (L40) nobody scans with this set
new=""

say() { echo "signatures.sh: $*"; }

fail() {
  say "ERROR $*" >&2
  exit 1
}

# The ninth field of the first 512 bytes: when the makers made the file, in seconds
made_at() { # file
  local text
  text=$(head -c 512 "$1" 2>/dev/null | tr -d '\0' | cut -d : -f 9 | tr -d ' ') || return 1
  [[ $text =~ ^[1-9][0-9]{0,11}$ ]] || return 1
  echo "$text"
}

age() { # Prints the age of the set in use, in whole days
  local made
  made=$(made_at "$root/current/daily.cvd") || return 1
  echo $((($(date +%s) - made) / day))
}

# The last words of each run, also of a red one
ending() {
  local days
  # A stop directly after the move of the link: then this set is in use.
  if [[ -n $new && $(basename "$new") != "$(readlink "$root/current")" ]]; then rm -rf "$new"; fi
  if ! days=$(age); then
    say "ERROR no_signatures" >&2
  elif ((days >= error_days)); then
    say "ERROR signatures_old days=$days" >&2
  elif ((days >= warn_days)); then
    say "WARNING signatures_old days=$days" >&2
  fi
}

# Deletes what a stopped run left, and each set that no link names
clean() {
  local folder name
  for folder in "$root"/set.*; do
    name=$(basename "$folder")
    if [[ -d $folder && $name != "$(readlink "$root/current")" && $name != "$(readlink "$root/previous")" ]]; then
      rm -rf "$folder"
    fi
  done
  rm -rf "$root"/download/tmp.* "$root"/*.new
}

link() { # name of the link, set
  ln -s "$2" "$root/$1.new"
  mv -T "$root/$1.new" "$root/$1"
}

# Copies first and checks the copy, so nobody can change a file after its check.
copy_and_check() {
  local file made old text now
  now=$(date +%s)
  for file in "${files[@]}"; do
    [[ -f $root/download/$file && ! -L $root/download/$file ]] || fail "file_missing $file"
    cp "$root/download/$file" "$new/$file"
    # It compares the hash of the content and the signature of the makers.
    text=$(sigtool --info "$new/$file" 2>/dev/null) || fail "file_damaged $file"
    grep -qx 'Verification OK\.' <<<"$text" || fail "file_damaged $file"
    made=$(made_at "$new/$file") || fail "file_damaged $file"
    # A date after tomorrow would switch off each check of the age.
    ((made <= now + day)) || fail "date_wrong $file"
    if old=$(made_at "$root/current/$file"); then
      ((made >= old)) || fail "older_than_before $file"
    fi
  done
}

same_as_current() {
  local file
  for file in "${files[@]}"; do
    cmp -s "$new/$file" "$root/current/$file" || return 1
  done
}

write_date() {
  local made
  made=$(made_at "$root/current/daily.cvd")
  date -u -d "@$made" +%Y-%m-%dT%H:%M:%SZ >"$root/signatures-at.new"
  mv -T "$root/signatures-at.new" "$root/signatures-at"
}

once() {
  local code=0 before
  [[ -d $root/download ]] || mkdir -m 700 "$root/download" 2>/dev/null || fail volume_not_writable
  exec 9>"$root/download/lock"
  flock --nonblock 9 || fail already_running
  trap ending EXIT
  clean
  timeout --kill-after=10 "$longest" freshclam --config-file="$config" --datadir="$root/download" >/dev/null 2>&1 9>&- || code=$?
  [[ $code -ne 124 && $code -ne 137 ]] || fail load_too_long
  # "Too many requests" also gives 0. Then the files are the old ones, and the age tells it.
  [[ $code -eq 0 ]] || fail "load_failed code=$code"

  new=$(mktemp -d "$root/set.XXXXXXXXXX")
  copy_and_check
  if same_as_current; then
    write_date # A stopped run can have left the old date.
    say "unchanged date=$(<"$root/signatures-at")"
    return
  fi
  chmod 755 "$new"
  sync "$new"/* "$new"
  # The date goes last. When the job stops before it, the runner sees an older date and never a younger one.
  if before=$(readlink "$root/current"); then link previous "$before"; fi
  link current "$(basename "$new")"
  new=""
  write_date
  clean
  say "new_set date=$(<"$root/signatures-at")"
}

daily() {
  local now next pause
  trap 'exit 0' TERM INT
  while true; do
    now=$(date +%s)
    next=$(cat "$root/next" 2>/dev/null) || next=0
    [[ $next =~ ^[1-9][0-9]{0,11}$ ]] || next=0
    pause=$((next - now))
    # More than a day is no time of this script. Somebody changed the clock.
    if ((pause > 0 && pause <= day)); then
      sleep "$pause" &
      wait $!
      continue
    fi
    # Written before the try, so a container that starts again and again does not ask again and again.
    echo $((now + retry)) >"$root/next" || fail volume_not_writable
    bash "$0" once &
    if wait $!; then echo $((now + day)) >"$root/next"; fi
  done
}

check() {
  local days
  days=$(age) || fail no_signatures
  ((days < error_days)) || fail "signatures_old days=$days"
}

[[ $# -eq 1 && $1 =~ ^(daily|once|check)$ ]] || fail "usage: signatures.sh daily|once|check"
"$1"

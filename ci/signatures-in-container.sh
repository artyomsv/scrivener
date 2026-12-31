#!/usr/bin/env bash
# The cases of deploy/signatures/signatures.sh without the internet. ci/test-signatures.sh starts this file in
# the real image of ClamAV, without a network. Small programs stand for freshclam and sigtool, because
# only the makers can sign a file. The files of the test are plainly made up.
#
#   signatures-in-container.sh <script>
# shellcheck disable=SC2016 # The text of the small programs is for their own shell.
set -euo pipefail

job=$1
root=/var/tmp
tools=/tmp/tools
mirror=/tmp/mirror # What the stand-in for freshclam "loads"
now=$(date +%s)
cases=0
red=0

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

make_tools() {
  mkdir "$tools" "$mirror"
  cat >"$tools/freshclam" <<'TOOL'
#!/usr/bin/env bash
echo "$*" >>/tmp/asked
for word; do
  if [[ $word == --datadir=* ]]; then folder=${word#*=}; fi
done
echo CANARY-freshclam | tee /dev/stderr
if [[ -e /tmp/server-never-ends ]]; then exec /usr/bin/sleep 600; fi
cp --no-dereference --remove-destination /tmp/mirror/* "$folder/"
exit "$(cat /tmp/code)"
TOOL
  cat >"$tools/sigtool" <<'TOOL'
#!/usr/bin/env bash
echo "File: CANARY-sigtool" | tee /dev/stderr
case $(tail -c +513 "$2" | head -n 1) in
  TEST-good*) echo "Verification OK." ;;
  TEST-silent*) ;;
  *) echo "ERROR: Verification: CANARY-sigtool" && exit 1 ;;
esac
TOOL
  # What a scan sees in the moment before the link moves
  cat >"$tools/mv" <<'TOOL'
#!/usr/bin/env bash
if [[ ${!#} == */current ]]; then
  ls "/var/tmp/$(readlink "$2")" >/tmp/new-set
  tail -c +513 /var/tmp/current/daily.cvd >/tmp/old-set 2>/dev/null
fi
/usr/bin/mv "$@"
# Stops the job directly after the move of the link
if [[ ${!#} == */current && -e /tmp/stop-after-move ]]; then kill -TERM "$PPID"; fi
TOOL
  # The 30 minutes of the job are one second here. A load without this limit would not end.
  printf '#!/usr/bin/env bash\nexec /usr/bin/timeout "${@/#30m/1}"\n' >"$tools/timeout"
  # Ends the endless job after its first pause
  printf '#!/usr/bin/env bash\necho "$1" >>/tmp/slept\nexit 1\n' >"$tools/sleep"
  chmod +x "$tools"/*
  # With the real sleep the test would never end.
  [[ $(PATH="$tools:$PATH" command -v sleep) == "$tools/sleep" ]] || {
    echo "FAIL the small programs cannot start"
    exit 2
  }
}

make_file() { # name, seconds of its date, first line of its content
  printf '%-512s%s\n' "ClamAV-VDB:TEST:1:1:1:TEST:TEST:TEST:$2" "$3" >"$mirror/$1"
}

# A good set. All three files have the same date.
offer() { # age in days, word
  local file
  rm -rf "${mirror:?}"/*
  for file in main daily bytecode; do make_file "$file.cvd" "$(made "$1")" "TEST-good $2"; done
}

made() { echo $((now - $1 * 86400 - 3600)); } # age in days
text_of() { date -u -d "@$(made "$1")" +%Y-%m-%dT%H:%M:%SZ; }

empty() { # A new volume
  rm -rf "${root:?}"/* /tmp/asked /tmp/slept /tmp/new-set /tmp/old-set /tmp/stop-after-move /tmp/server-never-ends
  echo 0 >/tmp/code
}

run() { # word for the script. Prints its output and its exit code
  local code=0
  # A faulty "daily" can load again and again without a pause.
  PATH="$tools:$PATH" /usr/bin/timeout --kill-after 5 20 bash "$job" "$1" >/tmp/output 2>&1 || code=$?
  cat /tmp/output >>/tmp/all-output
  echo "$(cat /tmp/output) exit $code" | in_one_line
}

# Not xargs: it ends with an error at a single quote, and a job that is stopped can write one.
in_one_line() { tr -s '[:space:]' ' ' | sed 's/^ //; s/ $//'; }

test_quote() {
  local job=/tmp/quote.sh
  printf 'echo "TEST one \x27 quote"\necho "  TEST next"\n' >"$job"
  same "a single quote in an output is only a sign" "TEST one ' quote TEST next exit 0" "$(run once)"
}

in_use() { tail -q -c +513 "$root"/current/*.cvd 2>/dev/null | uniq | xargs; }
sets() { find "$root" -maxdepth 1 -name 'set.*' | wc -l; }
asked() { cat /tmp/asked 2>/dev/null | wc -l; }

test_good() {
  empty
  offer 0 first
  same "the first set gets its place" "signatures.sh: new_set date=$(text_of 0) exit 0" "$(run once)"
  same "the set has exactly the three files" "bytecode.cvd daily.cvd main.cvd" "$(cd "$root/current/" && echo *)"
  same "the date file has the date of daily.cvd" "$(text_of 0)" "$(cat "$root/signatures-at")"
  same "freshclam gets the settings of the file and the download folder" \
    "--config-file=/docvault/signatures/freshclam.conf --datadir=/var/tmp/download" "$(cat /tmp/asked)"
  same "a sandbox can read the set, but not the download folder" "755 644 700" \
    "$(stat -L -c %a "$root/current" "$root/current/main.cvd" "$root/download" | xargs)"
  same "the same files again change nothing" "signatures.sh: unchanged date=$(text_of 0) exit 0 1 set" "$(run once) $(sets) set"
  same "freshclam was asked once in each run" 2 "$(asked)"

  offer 0 second
  same "new files get a new set" "signatures.sh: new_set date=$(text_of 0) exit 0 TEST-good second" "$(run once) $(in_use)"
  same "the set is complete before the link moves" "bytecode.cvd daily.cvd main.cvd" "$(xargs </tmp/new-set)"
  same "the old set is there until the link moves" "TEST-good first" "$(cat /tmp/old-set)"
  same "the set before stays" "TEST-good first" "$(tail -c +513 "$root/previous/main.cvd")"
  offer 0 third
  run once >/dev/null
  same "two sets stay" "2 TEST-good second TEST-good third" "$(sets) $(tail -c +513 "$root/previous/main.cvd") $(in_use)"
}

refused() { # title, code. The offered files must change nothing
  same "$1" "signatures.sh: ERROR $2 exit 1 TEST-good kept 1 set" "$(run once) $(in_use) $(sets) set"
}

kept() { # A volume with one good set. Then the test spoils the next one
  empty
  offer 1 kept
  run once >/dev/null
  offer 0 next
}

test_refused() {
  local file
  for file in main daily bytecode; do
    kept
    make_file "$file.cvd" "$(made 0)" TEST-damaged
    refused "a damaged $file.cvd is refused" "file_damaged $file.cvd"
  done
  kept
  make_file daily.cvd "$(made 0)" TEST-silent
  refused "a file without a word of sigtool is refused" "file_damaged daily.cvd"
  kept
  make_file daily.cvd TEST "TEST-good next"
  refused "a file without a date is refused" "file_damaged daily.cvd"
  kept
  make_file daily.cvd "$(made -3)" "TEST-good next"
  refused "a file from the future is refused" "date_wrong daily.cvd"
  kept
  make_file main.cvd "$(made 2)" "TEST-good next"
  refused "a file that is older than the one in use is refused" "older_than_before main.cvd"
  kept
  rm "$root/download/main.cvd" "$mirror/main.cvd"
  refused "half a set is refused" "file_missing main.cvd"
  kept
  mv "$mirror/main.cvd" /tmp/other.cvd
  ln -s /tmp/other.cvd "$mirror/main.cvd"
  refused "a link in the download folder is refused" "file_missing main.cvd"
  kept
  echo 17 >/tmp/code
  refused "the old set stays when the load fails" "load_failed code=17"
  empty
  offer 0 next
  make_file daily.cvd "$(made 0)" TEST-damaged
  same "a damaged first load leaves no set" \
    "signatures.sh: ERROR file_damaged daily.cvd signatures.sh: ERROR no_signatures exit 1 0 set no" \
    "$(run once) $(sets) set $([[ -L $root/current ]] && echo yes || echo no)"
  # The real program. It must refuse what only looks like a file of the makers.
  kept
  rm "$tools/sigtool"
  refused "the real sigtool refuses a file without the signature of the makers" "file_damaged main.cvd"
}

test_age() {
  local days text
  for days in 0 2 3 5 6 9; do
    empty
    offer "$days" old
    text=""
    if [[ $days -ge 6 ]]; then
      text=" signatures.sh: ERROR signatures_old days=$days"
    elif [[ $days -ge 3 ]]; then text=" signatures.sh: WARNING signatures_old days=$days"; fi
    same "the log says how old a set of $days days is" "signatures.sh: new_set date=$(text_of "$days")$text exit 0" "$(run once)"
    text="exit 0"
    if [[ $days -ge 6 ]]; then text="signatures.sh: ERROR signatures_old days=$days exit 1"; fi
    same "the health check with a set of $days days" "$text" "$(run check)"
  done
  echo 17 >/tmp/code
  same "the log says it also when the load fails" \
    "signatures.sh: ERROR load_failed code=17 signatures.sh: ERROR signatures_old days=9 exit 1" "$(run once)"
  empty
  same "the health check without a set" "signatures.sh: ERROR no_signatures exit 1" "$(run check)"
}

test_stopped() { # Each run starts well after one that was stopped somewhere
  kept
  mkdir "$root/set.TEST" "$root/download/tmp.TEST"
  ln -s set.TEST "$root/current.new"
  same "what a stopped run left is deleted" "signatures.sh: new_set date=$(text_of 0) exit 0 2 set download.no link.no" \
    "$(run once) $(sets) set download.$([[ -e $root/download/tmp.TEST ]] && echo yes || echo no) link.$([[ -L $root/current.new ]] && echo yes || echo no)"
  echo 1970-01-01T00:00:00Z >"$root/signatures-at"
  run once >/dev/null
  same "a run that stopped before the date gets the right date" "$(text_of 0)" "$(cat "$root/signatures-at")"
  : >/tmp/asked
  exec 8>"$root/download/lock"
  flock 8
  same "two runs never work at the same time" "signatures.sh: ERROR already_running exit 1 0" "$(run once) $(asked)"
  exec 8>&-

  kept
  : >/tmp/stop-after-move
  run once >/dev/null
  same "a stop directly after the move of the link keeps the new set" "TEST-good next 2 set" "$(in_use) $(sets) set"
  rm /tmp/stop-after-move
  same "the run after this stop is good" "signatures.sh: unchanged date=$(text_of 0) exit 0 $(text_of 0)" \
    "$(run once) $(cat "$root/signatures-at")"

  kept
  : >/tmp/server-never-ends
  same "a server that never ends is a fault, and the old set stays" \
    "signatures.sh: ERROR load_too_long exit 1 TEST-good kept 1 set" "$(run once) $(in_use) $(sets) set"
}

# A sandbox has the volume with read rights. This is enough to hold the lock of a file.
test_locks_of_a_sandbox() {
  local file held=() one
  kept
  while IFS= read -r file; do
    exec {one}<"$file"
    flock --nonblock "$one"
    held+=("$one")
  done < <(find "$root" -path "$root/download" -prune -o -type f -perm -o=r -print)
  same "a sandbox that holds each file it can read does not stop the job" \
    "signatures.sh: new_set date=$(text_of 0) exit 0, more than 3 files yes" \
    "$(run once), more than 3 files $([[ ${#held[@]} -gt 3 ]] && echo yes || echo no)"
  for one in "${held[@]}"; do exec {one}<&-; done
}

pause() { # Rounded to minutes, because the run itself needs some seconds
  echo $((($(tail -n 1 /tmp/slept) + 30) / 60)) minutes
}

test_daily() {
  empty
  offer 0 first
  run daily >/dev/null
  same "after a good load the job waits a day" "1440 minutes, asked 1" "$(pause), asked $(asked)"
  run daily >/dev/null
  same "a new start of the container does not ask again" "1440 minutes, asked 1" "$(pause), asked $(asked)"
  echo $((now + 40 * 86400)) >"$root/next"
  run daily >/dev/null
  same "a changed clock does not stop the job" "1440 minutes, asked 2" "$(pause), asked $(asked)"
  rm "$root/next"
  echo 17 >/tmp/code
  run daily >/dev/null
  same "after a fault the job waits four hours" "240 minutes, asked 3" "$(pause), asked $(asked)"
  run daily >/dev/null
  same "after a fault a new start does not ask again" "240 minutes, asked 3" "$(pause), asked $(asked)"
}

make_tools
: >/tmp/all-output
test_quote
test_good
test_age
test_stopped
test_locks_of_a_sandbox
test_daily
test_refused # The last one: it takes a stand-in away
same "wrong words are refused" "signatures.sh: ERROR usage: signatures.sh daily|once|check exit 1" "$(run TEST)"
same "the output has no message of a tool" 0 "$(grep -c CANARY /tmp/all-output)"
echo "$cases cases, $red red"
[[ $red -eq 0 ]]

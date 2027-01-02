#!/usr/bin/env bash
# The part "database" of restore.sh (docs/spec/09-build-deploy-operate.md, section 21, steps 3, 4 and 6): both
# dumps of one run, then after-restore.sql. restore.sh reads this file; it is no program of its own.
#
# Each dump is one transaction of psql. The commit comes only when each program before it ended well and the hash
# of the stored object fits. Else nothing of the dump stays, and the part can start again.
# shellcheck disable=SC2154 # "place", "record" and the words come from restore.sh.

run_form='[0-9]{8}T[0-9]{6}Z(-extra)?'

# Lines "<number of files> <run>". Only four files are a complete run: a dump without its hash is no good one.
read_runs() {
  local names
  names=$(list "$place/dumps/") || fail backup_not_reached
  runs=$(sed -nE "s#^[0-9]+;($run_form)/(docvault|keycloak)[.]dump[.]age([.]sha256)?\$#\\1#p" <<<"$names" |
    LC_ALL=C sort | uniq -c | awk '{ print $1, $2 }')
}

show_runs() {
  local count name
  read_runs
  while read -r count name; do
    [[ -n $name ]] || continue
    if [[ $count -eq 4 ]]; then echo "run $name complete"; else echo "run $name not_complete"; fi
  done < <(tail -n 10 <<<"$runs")
}

newest_run() {
  awk '$1 == 4 { last = $2 } END { print last }' <<<"$runs"
}

# A second start takes the run of the first one. Keycloak and the app must come from the same moment.
choose_run() {
  local started
  started=$(field run keycloak)
  started=${started:-$(field run)}
  read_runs
  run=${wanted_run:-${started:-$(newest_run)}}
  [[ -n $run ]] || fail no_complete_run
  [[ $run =~ ^$run_form$ ]] || fail config_not_valid run
  [[ -z $started || $run == "$started" ]] || fail other_run "$started"
  grep -qxF "4 $run" <<<"$runs" || fail run_not_complete "$run"
  echo "run $run"
}

run_seconds() { # run
  seconds_of "${1:0:4}-${1:4:2}-${1:6:2} ${1:9:2}:${1:11:2}:${1:13:2}"
}

run_time() { # run. For a person
  date -u -d "@$(run_seconds "$1")" '+%Y-%m-%d %H:%M:%S UTC'
}

# It is the input, so it is in no argument, no variable of the environment and no file.
read_key() {
  key=$(cat)
  [[ $key =~ AGE-SECRET-KEY- ]] || fail key_not_valid
}

key_as_file() { printf '%s\n' "$key"; }

hash_of() { # database
  local text
  text=$(rclone cat "$place/dumps/$run/$1.dump.age.sha256" 2>/dev/null) || fail backup_not_reached
  [[ $text =~ ^([0-9a-f]{64})\ \ $1[.]dump[.]age$ ]] || fail hash_wrong "$1"
  echo "${BASH_REMATCH[1]}"
}

# A program that ends early would break the ones before it, and then nobody knows which one was the cause.
and_drain() { # command
  local code=0
  "$@" 2>/dev/null || code=$?
  cat >/dev/null
  return "$code"
}

# Opens the whole dump once and keeps only the lines about it. Output 3 leads around the pipe.
facts_of() { # database
  set +e
  {
    rclone cat "$place/dumps/$run/$1.dump.age" 2>/dev/null |
      tee >(sha256sum | sed 's/ .*//; s/^/hash /' >&3) 2>/dev/null |
      and_drain age --decrypt --identity <(key_as_file) |
      and_drain pg_restore --list |
      sed -nE 's/^; Archive created at ([0-9-]+ [0-9:]+) UTC$/at \1/p; s/^; +dbname: (.*)$/name \1/p'
    echo "codes ${PIPESTATUS[*]}"
  } 3>&1
}

# Sets made[<database>], the time at which pg_dump began.
check_dump() { # database
  local facts hash loaded hashed opened listed at
  hash=$(hash_of "$1")
  facts=$(facts_of "$1")
  read -r loaded hashed opened listed _ < <(sed -n 's/^codes //p' <<<"$facts")
  [[ $loaded$hashed == 00 ]] || fail backup_not_reached
  grep -qxF "hash $hash" <<<"$facts" || fail hash_wrong "$1"
  [[ $opened == 0 ]] || fail key_does_not_open "$1"
  [[ $listed == 0 ]] || fail dump_not_read "$1"
  grep -qxF "name $1" <<<"$facts" || fail dump_of_other_database "$1"
  at=$(sed -n 's/^at //p' <<<"$facts")
  made[$1]=$(seconds_of "$at") || fail dump_not_read "$1"
  echo "dump $1 made $at"
  # A copy of this dump in another run says that one of the two was put there.
  [[ $(grep -cF "$hash" <<<"$hashes") == 1 ]] || fail dumps_of_two_runs
}

# The run has its time in its name, and the job dumps docvault first. So a dump that somebody took from another
# run began before this run, or after the next one. Only runs of the same kind never overlap.
check_dumps() {
  local next kind=Z
  declare -gA made=()
  hashes=$(rclone cat --include '*.sha256' "$place/dumps/" 2>/dev/null) || fail backup_not_reached
  check_dump docvault
  check_dump keycloak
  ((made[docvault] >= $(run_seconds "$run"))) || fail dumps_of_two_runs
  ((made[keycloak] >= made[docvault])) || fail dumps_of_two_runs
  if [[ $run == *-extra ]]; then kind=Z-extra; fi
  next=$(awk -v run="$run" -v kind="$kind" '$2 > run && substr($2, 16) == kind { print $2; exit }' <<<"$runs")
  [[ -z $next ]] || ((made[keycloak] < $(run_seconds "$next"))) || fail dumps_of_two_runs
}

# No table, no other schema and no large object. The roles of db-init are not in a database.
empty="NOT EXISTS (SELECT FROM pg_catalog.pg_namespace WHERE nspname !~ '^pg_' AND nspname NOT IN ('information_schema', 'public'))
  AND NOT EXISTS (SELECT FROM pg_catalog.pg_class WHERE relnamespace = to_regnamespace('public'))
  AND NOT EXISTS (SELECT FROM pg_catalog.pg_largeobject_metadata)"

is_empty() { # database
  sql "$1" <<<"SELECT $empty" || fail database_not_reached
}

# The statements of the dump, and the commit only at a good end. psql ends at the end of its input, and then a
# transaction without a commit leaves nothing.
statements_of() { # database, hash, record
  local codes
  echo "BEGIN;"
  echo "DO \$\$ BEGIN IF NOT ($empty) THEN RAISE EXCEPTION 'not empty' USING ERRCODE = 'DV001'; END IF; END \$\$;"
  set +e
  rclone cat "$place/dumps/$run/$1.dump.age" 2>/dev/null |
    tee >(sha256sum | cut -d ' ' -f 1 >/tmp/hash) 2>/dev/null |
    age --decrypt --identity <(key_as_file) 2>/dev/null |
    pg_restore -f - 2>/dev/null
  codes=${PIPESTATUS[*]}
  for _ in {1..50}; do
    if [[ -s /tmp/hash ]]; then break; fi
    sleep 0.1
  done
  if [[ $codes == "0 0 0 0" && $(cat /tmp/hash) == "$2" ]]; then
    echo "COMMENT ON DATABASE $1 IS '$3';"
    echo "COMMIT;"
  fi
}

load() { # database
  local hash code=0 state began
  hash=$(hash_of "$1")
  began=$(field began keycloak)
  rm -f /tmp/hash
  statements_of "$1" "$hash" "restore run=$run step=rows began=${began:-$started}" |
    psql -X -q -w -v ON_ERROR_STOP=1 -v VERBOSITY=sqlstate -d "$1" 2>&1 >/dev/null |
    sed -nE 's/.*ERROR: +([0-9A-Z]{5}).*/\1/p' >/tmp/errors || code=$?
  state=$(head -n 1 /tmp/errors)
  [[ $state != DV001 ]] || fail database_not_empty "$1"
  [[ -z $state ]] || fail load_failed "$1" "$state"
  read_record
  [[ $code == 0 && $(field run "$1") == "$run" ]] || fail load_failed "$1"
  echo "database $1 loaded"
}

# Once, and before the first start of the service. The number of the planned deletions is kept first, because a
# second run of the script would say 0.
clean() {
  local planned
  [[ $ai_cost =~ ^[0-9]{1,7}([.][0-9]{1,2})?$ ]] || fail config_not_valid ai-cost
  [[ $(sql docvault <<<"SELECT count(*) FROM pg_attribute
    WHERE attrelid = to_regclass('ops.installation') AND attname = 'restored_at'") == 1 ]] || fail migrate_first
  if [[ -z $(field planned) ]]; then
    planned=$(sql docvault <<<"SELECT count(*) FROM vault.deletion_task
      WHERE target_type = 'ACCOUNT' AND state = 'PLANNED'") || fail database_failed
    set_field planned "$planned"
  fi
  psql -X -q -w -v ON_ERROR_STOP=1 -d docvault -v ai_cost="$ai_cost" -f "$folder/after-restore.sql" >/dev/null 2>&1 ||
    fail after_restore_failed
  # Its mark is the proof. Without it the service would delete by old plans and ask for no delete list.
  [[ $(sql docvault <<<'SELECT restored_at IS NOT NULL AND confirmed_list IS NULL FROM ops.installation') == t ]] ||
    fail after_restore_failed
  set_field step cleaned
  echo "planned account deletions taken back: $(field planned)"
}

# "started" is where the duration for restore-check.sh begins. The first loaded database keeps it, so a later start
# does not make the restore look shorter.
restore_database() {
  local database open=() started
  started=$(date -u +%s)
  [[ $(field step) != finished ]] || fail database_not_empty docvault
  if [[ $(field step) == cleaned ]]; then
    echo "database: was done before"
    return 0
  fi
  require_nobody
  choose_run
  for database in keycloak docvault; do
    if [[ -n ${record[$database]} ]]; then
      echo "database $database was loaded before"
      continue
    fi
    [[ $(is_empty "$database") == t ]] || fail database_not_empty "$database"
    open+=("$database")
  done
  if [[ ${#open[@]} -gt 0 ]]; then
    read_key
    check_dumps
  fi
  [[ -n $real ]] || return 0
  [[ $ai_cost =~ ^[0-9]{1,7}([.][0-9]{1,2})?$ ]] || fail config_not_valid ai-cost
  for database in "${open[@]}"; do load "$database"; done
  key=
  clean
}

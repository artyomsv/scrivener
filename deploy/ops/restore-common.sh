#!/usr/bin/env bash
# What restore.sh and restore-check.sh share (docs/spec/09-build-deploy-operate.md, section 21): the logins, the
# questions to the database and to the storage, the note about the restore, and the stops. It is no program of its own.
# shellcheck disable=SC2034,SC2154 # "program", "secrets" and "accepted" come from the program, and it uses the rest.

day=86400
# One file in each bucket says whose it is (part 02, section 12.4).
marker=installation.json
id_form='[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}'

fail() {
  echo "$program: $*" >&2
  exit 1
}

remote() { # name of the remote, start of its settings, file with the secret, start of the name of another key
  local endpoint=$2_ENDPOINT provider=$2_PROVIDER key=${4:-$2}_KEY_ID
  printf '[%s]\ntype = s3\nprovider = %s\nendpoint = %s\naccess_key_id = %s\nsecret_access_key = %s\n' \
    "$1" "${!provider}" "${!endpoint}" "${!key}" "$(cat "$secrets/$3")"
}

pg_login() { # role, file with the password
  printf '*:*:*:%s:%s\n' "$1" "$(sed 's/[\\:]/\\&/g' "$secrets/$2")"
}

# The statements are the input. An error is only a code, because the message can hold a value.
sql() { # database
  psql -X -q -w -At -v ON_ERROR_STOP=1 -d "$1" 2>/dev/null
}

# "size;name" of each file. An error is an error here, and never an empty list.
list() { # folder
  rclone lsf --recursive --files-only --fast-list --format sp "$1" 2>/dev/null
}

seconds_of() { # "2000-01-31 23:59:59" in UTC
  date -u -d "$1" +%s
}

# What is done stands in the comment of each database: "restore run=<ID> step=<step> <name>=<value>...". Nothing
# else in the database changes, and a database with another comment is not ours.
read_record() {
  local line database form='^[a-z]+\|(restore run=[0-9A-Za-z-]+( [a-z]+=[0-9A-Za-z._-]+)*)?$'
  declare -gA record=()
  while read -r line; do
    database=${line%%|*}
    [[ $line =~ $form ]] || fail database_not_empty "$database"
    record[$database]=${line#*|}
  done < <(sql docvault <<<"SELECT datname || '|' || coalesce(shobj_description(oid, 'pg_database'), '')
    FROM pg_database WHERE datname IN ('docvault', 'keycloak')" || true)
  [[ ${#record[@]} -eq 2 ]] || fail database_not_reached
}

field() { # name, database
  local text=" ${record[${2:-docvault}]}"
  if [[ $text =~ \ $1=([^ ]+) ]]; then echo "${BASH_REMATCH[1]}"; fi
}

# All stops are shown before the program ends.
stops=()
asked=' '
halt() { # code, what it means. No yes lifts it
  echo "stop $1: $2"
  stops+=("$1")
}

# A stop that only the owner can lift
ask() { # code, what it means
  local code
  asked+="$1 "
  for code in "${accepted[@]}"; do
    if [[ $code == "$1" ]]; then
      echo "accepted $1"
      return 0
    fi
  done
  halt "$1" "$2"
}

# A yes to something that is not there any more stops too. An old database that was stopped after the yes asks nothing,
# and the false entry that it named would go into the new bucket.
end_of_questions() {
  local code
  [[ ${#stops[@]} -eq 0 ]] || fail "${stops[*]}"
  for code in "${accepted[@]}"; do
    [[ $asked == *" $code "* ]] || fail yes_without_question "$code"
  done
}

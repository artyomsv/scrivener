#!/usr/bin/env bash
# Functions that start the image "web" and look at its answers. ci/test-web.sh and
# ci/test-web-proxy.sh read this file. They set:
#   stack        new folder for the secrets of deploy/local/init.sh
#   work         empty folder of the test
#   web_network  words for docker run, so that this machine reaches port 8443 of web
#   web_place    words for curl when this is another port of this machine, else empty
#   container    name of the container
# Needs Linux with Docker, curl, git, jq and openssl.
# shellcheck disable=SC2034,SC2154 # The scripts and this file set variables for each other.
set -euo pipefail

part_03=docs/spec/03-api.md
part_09=docs/spec/09-build-deploy-operate.md
page=https://app.localhost:8443
no_store="no-store"
ca=$stack/local/secrets/tls/ca.crt
changed="" # A configuration with a planted fault

# A command that stops the script without a word would leave a red check without a reason.
set -E
trap 'echo "FAIL ${BASH_SOURCE[0]}, line $LINENO: exit code $?" >&2' ERR

# Not to standard output: that is often a file with the cases.
fail() {
  echo "FAIL $1" >&2
  exit 1
}

# In an own folder, so the secrets of a stack on this machine stay as they are.
make_certificates() {
  mkdir -p "$stack/local"
  cp deploy/images.lock "$stack/"
  cp deploy/local/init.sh "$stack/local/"
  "$stack/local/init.sh" >/dev/null
  # Only for this test: the user of the image is not the user of this machine.
  mkdir -m 755 "$work/tls"
  install -m 644 "$ca" "$work/tls/ca.crt"
  install -m 644 "$stack/local/secrets/tls/web.crt" "$work/tls/tls.crt"
  install -m 644 "$stack/local/secrets/tls/web.key" "$work/tls/tls.key"
}

start_web() { # public host, word for docker run...
  local end host=$1 options=("${web_network[@]}")
  shift
  if [[ -n $changed ]]; then options+=(--volume "$changed:/app/nginx.conf:ro"); fi
  docker rm --force "$container" >/dev/null 2>&1 || true
  docker run --detach --name "$container" "${options[@]}" --read-only \
    --tmpfs /tmp:size=64m,mode=1777,noexec,nosuid --cap-drop ALL --security-opt no-new-privileges \
    --volume "$work/tls:/run/tls:ro" --env "DOCVAULT_PUBLIC_HOST=$host" \
    --env "DOCVAULT_PUBLIC_HOST_PORT=$host:8443" --env DOCVAULT_UPSTREAM=vault-service.localhost:8443 \
    "$@" web:local >/dev/null
  # Not --retry: its shortest pause is 1 s, and web needs less.
  end=$((SECONDS + 60))
  until curl --silent --show-error --output /dev/null --cacert "$ca" "${web_place[@]}" \
    --max-time 5 "$page/" 2>"$work/not-ready"; do
    if [[ $SECONDS -ge $end ]]; then
      cat "$work/not-ready" >&2
      docker logs "$container" >&2
      fail "web does not answer"
    fi
    sleep 0.1
  done
}

# The first block of code after a line that starts with the text. awk reads the file to its end: git writes
# it in parts, and is red when nobody reads the next one. This happened only on a busy computer.
first_block() { # file, text
  git show "HEAD:$1" |
    awk -v text="$2" 'index($0, text) == 1 { on = 1 } on && /^```/ { n++; next } on && n == 1 { print }'
}

# "docs" is read from the commit, because ci/build.sh deletes the folder in CI.
in_part_09() { # name of a header
  local value
  value=$(git show "HEAD:$part_09" | sed -nE "s/^\| \`$1\` \| \`([^\`]+)\`.*/\1/p")
  [[ -n $value && $value != *$'\n'* ]] || fail "$part_09 has not one value for $1"
  echo "$value"
}

names=(Content-Security-Policy X-Content-Type-Options Referrer-Policy Cross-Origin-Opener-Policy
  Cross-Origin-Resource-Policy Permissions-Policy)

read_specification() {
  local name value
  for name in "${names[@]}"; do
    value=$(in_part_09 "$name")
    echo "$name: $value"
  done >"$work/common"
  hsts=$(in_part_09 Strict-Transport-Security)
}

# Path, host, word for curl... Sets "status", and leaves the files "headers" and "body". They are those
# of the last answer, if there is more than one.
ask() {
  local path=$1 host=$2
  shift 2
  : >"$work/body" # curl can leave the old one if the new one is empty
  status=$(curl --silent --show-error --cacert "$ca" "${web_place[@]}" --max-time 15 --header "Host: $host" \
    --dump-header "$work/all-headers" --output "$work/body" --write-out '%{http_code}' "$@" "$page$path")
  status=${status: -3}
  tr -d '\r' <"$work/all-headers" |
    awk '/^HTTP\// { text = "" } { text = text $0 "\n" } END { printf "%s", text }' >"$work/headers"
}

same() { # title, expected, actual
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

# Compares the status and all headers of the list. One that comes twice is a fault too. The letters of a
# name can be small or large. "common" is the file with the headers that each answer has.
common=$work/common
check_answer() { # title, status, Cache-Control, Strict-Transport-Security or nothing
  local title=$1 wanted=$2 cache=$3 forced=$4 all
  all="$(printf '%s|' "${names[@]}")Cache-Control|Strict-Transport-Security"
  same "$title" \
    "$({
      echo "$wanted"
      cat "$common"
      echo "Cache-Control: $cache"
      if [[ -n $forced ]]; then echo "Strict-Transport-Security: $forced"; fi
    } | sed 's/^[^:]*/\L&/' | LC_ALL=C sort)" \
    "$({
      echo "$status"
      grep -iE "^($all):" "$work/headers" || true
    } | sed 's/^[^:]*/\L&/' | LC_ALL=C sort)"
}

answer() { # the four of check_answer, words for "ask"...
  local expected=("${@:1:4}")
  shift 4
  ask "$@"
  check_answer "${expected[@]}"
}

# nginx writes the line after the answer. Sets "log" as soon as its last line has this status.
read_log() { # status
  local last="" end=$((SECONDS + 30))
  until [[ $last == *"\"status\":$1,"* || $SECONDS -ge $end ]]; do
    sleep 0.1
    last=$(docker logs --tail 1 "$container" 2>&1)
  done
  log=$(docker logs "$container" 2>&1)
}

# All fields are fixed, a number or the random ID of the service.
log_fields() {
  same "each line of the log has only these fields" \
    '["method","requestId","route","seconds","service","status","ts"]' "$(jq -c keys <<<"$log" | sort -u)"
}

no_red() { # file with the cases
  cat "$1"
  ! grep -q '^FAIL' "$1" || exit 1
}

change() { # sed command for the configuration
  changed=$work/nginx.conf
  sed -E "$1" web/nginx.conf >"$changed"
  chmod 644 "$changed"
  ! cmp -s web/nginx.conf "$changed" || fail "the sed command changed nothing: $1"
}

# Title of the case that must turn red, sed command, function that starts web and runs the case. More
# titles, each on its own line, are for one fault that must turn all of them red.
plant() {
  local title
  change "$2"
  "$3" >"$work/log"
  changed=""
  while IFS= read -r title; do
    if ! grep -qxF "FAIL $title" "$work/log"; then
      cat "$work/log"
      fail "a planted fault was not found: $title"
    fi
    echo "ok   planted fault: $title"
  done <<<"$1"
}

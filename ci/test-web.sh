#!/usr/bin/env bash
# T-OPS-10: the image "web" sends the headers of part 09, section 9, with each static answer and each
# error page. Also: another host name gets 421, the log holds no path, and a wrong public host stops
# the start. Then a real browser opens the start page: no CSP report, no line in the console, no request
# to another origin. Planted faults in web/nginx.conf must turn the named cases red.
#
#   ci/test-web.sh <new folder>
#
# The new folder keeps the secrets of the page in local/secrets for ci/report-guard.sh. The pictures
# (part 10, section 14.3) are in e2e/start-page/test-results. Needs the image of ci/build.sh, Linux with
# Docker, Node, curl, certutil, git, jq and openssl. Port 8443 must be free.
# /api, 413 and 502 come with E06-02.
# shellcheck disable=SC2016 # Texts for sed and nginx.
set -euo pipefail
cd "$(dirname "$0")/.."

part_09=docs/spec/09-build-deploy-operate.md
part_08=docs/spec/08-user-interface.md
page=https://app.localhost:8443
container=docvault-test-web
no_store="no-store"
one_year="max-age=31536000, immutable"
[[ $# -eq 1 ]] || {
  echo "usage: $0 <new folder>" >&2
  exit 2
}
stack=$1
ca=$stack/local/secrets/tls/ca.crt
work=$(mktemp -d)
clean_up() {
  docker rm --force "$container" >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap clean_up EXIT

fail() {
  echo "FAIL $1"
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
  install -m 644 "$stack/local/secrets/tls/web.crt" "$work/tls/tls.crt"
  install -m 644 "$stack/local/secrets/tls/web.key" "$work/tls/tls.key"
}

# The network of this machine, because the network card of a new container makes Chromium stop a load.
start_web() { # public host, word for docker run...
  local host=$1
  shift
  docker rm --force "$container" >/dev/null 2>&1 || true
  docker run --detach --name "$container" --network host --read-only \
    --tmpfs /tmp:size=64m,mode=1777,noexec,nosuid --cap-drop ALL --security-opt no-new-privileges \
    --volume "$work/tls:/run/tls:ro" --env "DOCVAULT_PUBLIC_HOST=$host" "$@" web:local >/dev/null
  if ! curl --silent --show-error --output /dev/null --cacert "$ca" --retry 20 --retry-delay 1 \
    --retry-all-errors --max-time 5 "$page/"; then
    docker logs "$container"
    fail "web does not answer"
  fi
}

# "docs" is read from the commit, because ci/build.sh deletes the folder in CI.
in_part_09() { # name of a header
  local value
  value=$(git show "HEAD:$part_09" | sed -nE "s/^\| \`$1\` \| \`([^\`]+)\`.*/\1/p")
  [[ -n $value && $value != *$'\n'* ]] || fail "$part_09 has not one value for $1" >&2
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

ask() { # path, host, word for curl... Sets "status", and leaves the files "headers" and "body"
  local path=$1 host=$2
  shift 2
  status=$(curl --silent --show-error --cacert "$ca" --max-time 5 --header "Host: $host" \
    --dump-header "$work/headers" --output "$work/body" --write-out '%{http_code}' "$@" "$page$path")
}

same() { # title, expected, actual
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

# Compares the status and all headers of the list. One that comes twice is a fault too.
answer() { # title, status, Cache-Control, Strict-Transport-Security or nothing, words for "ask"...
  local title=$1 wanted=$2 cache=$3 forced=$4 all
  shift 4
  ask "$@"
  all="$(printf '%s|' "${names[@]}")Cache-Control|Strict-Transport-Security"
  same "$title" \
    "$({
      echo "$wanted"
      cat "$work/common"
      echo "Cache-Control: $cache"
      if [[ -n $forced ]]; then echo "Strict-Transport-Security: $forced"; fi
    } | LC_ALL=C sort)" \
    "$({
      echo "$status"
      tr -d '\r' <"$work/headers" |
        grep -iE "^($all):" || true
    } | LC_ALL=C sort)"
}

# The first file with this ending that the start page names
hashed_file() { # ending
  grep -oE "/assets/[^\"]+\.$1" ui/dist/index.html | head -n 1
}

test_pages() {
  local path file
  answer "the start page" 200 "$no_store" "" / app.localhost
  same "it is the page that was built" "$(sha256sum <ui/dist/index.html)" "$(sha256sum <"$work/body")"
  answer "index.html" 200 "$no_store" "" /index.html app.localhost
  answer "a path of the app" 200 "$no_store" "" /documents/TEST app.localhost
  same "a path of the app shows the start page" "$(sha256sum <ui/dist/index.html)" "$(sha256sum <"$work/body")"
  for path in js css; do
    file=$(hashed_file "$path")
    answer "a $path file with a hash" 200 "$one_year" "" "$file" app.localhost
    same "a $path file with a hash is the one that was built" "$(sha256sum <"ui/dist$file")" "$(sha256sum <"$work/body")"
    ask "$file" app.localhost --header "Accept-Encoding: gzip"
    same "a $path file is compressed" gzip "$(sed -nE 's/^content-encoding: ([a-z]+)\r$/\1/Ip' "$work/headers")"
  done
}

test_errors() {
  local path
  answer "a missing file with a hash" 404 "$no_store" "" /assets/TEST-00000000.js app.localhost
  for path in /api /api/me /internal/TEST /job/TEST /q/health /ai/TEST; do
    answer "$path" 404 "$no_store" "" "$path" app.localhost
  done
  answer "another host name" 421 "$no_store" "" / TEST.localhost
  answer "another host name that ends in ours" 421 "$no_store" "" /api/me TEST.app.localhost
  answer "a method that a file does not have" 405 "$no_store" "" / app.localhost --request POST
}

# All fields are fixed or a number. The marker would be in a path, a query, a cookie or an address.
test_log() {
  local log last="" tries=0
  ask "/CANARY-path?CANARY-query" app.localhost --cookie CANARY-name=CANARY-value --referer "$page/CANARY-from"
  ask /assets/CANARY-file app.localhost
  # nginx writes the line after the answer.
  until [[ $last == *'"status":404'* || $tries -eq 20 ]]; do
    sleep 0.1
    last=$(docker logs --tail 1 "$container" 2>&1)
    tries=$((tries + 1))
  done
  log=$(docker logs "$container" 2>&1)
  same "each line of the log has only these fields" '["method","route","seconds","service","status","ts"]' \
    "$(jq -c keys <<<"$log" | sort -u)"
  same "the log holds the answer to the marker" '{"route":"static","method":"GET","status":404}' \
    "$(tail -n 1 <<<"$log" | jq -c '{route, method, status}')"
  same "the log holds no path, query, cookie or address" "" "$(grep -E 'CANARY|127\.0\.0\.1' <<<"$log" || true)"
}

test_container() {
  same "it runs as its user" "101:101" "$(docker exec "$container" stat -c '%u:%g' /proc/1)"
  same "the root is read-only" "touch: /TEST: Read-only file system" \
    "$(docker exec --user 0 "$container" touch /TEST 2>&1 || true)"
  same "it holds no source map" "" "$(docker exec "$container" find /srv/ui -name '*.map')"
}

all_cases() {
  test_pages
  test_errors
  test_log
}

no_red() { # file with the cases
  cat "$1"
  ! grep -q '^FAIL' "$1" || exit 1
}

test_public_host() {
  start_web test.invalid
  {
    answer "public host: the start page forces TLS" 200 "$no_store" "$hsts" / test.invalid
    answer "public host: another host name" 421 "$no_store" "$hsts" / app.localhost
  } >"$work/log"
  no_red "$work/log"
}

test_refused_start() {
  local host code
  for host in "" app.localhost:8443 APP.localhost 'a;b' .localhost; do
    code=0
    docker run --rm --network none --read-only --tmpfs /tmp --env "DOCVAULT_PUBLIC_HOST=$host" web:local \
      >"$work/log" 2>&1 || code=$?
    if [[ $code -ne 1 ]] || ! grep -q "DOCVAULT_PUBLIC_HOST must be" "$work/log"; then
      cat "$work/log"
      fail "web starts with the public host '$host', or gives no reason"
    fi
  done
  echo "ok   a wrong or missing public host stops the start"
}

start_changed() { # sed command for the configuration
  sed -E "$1" web/nginx.conf >"$work/nginx.conf"
  chmod 644 "$work/nginx.conf"
  ! cmp -s web/nginx.conf "$work/nginx.conf" || fail "the sed command changed nothing: $1"
  start_web app.localhost --volume "$work/nginx.conf:/app/nginx.conf:ro"
}

plant() { # title of the case that must turn red, sed command
  start_changed "$2"
  all_cases >"$work/log"
  if ! grep -qxF "FAIL $1" "$work/log"; then
    cat "$work/log"
    fail "a planted fault was not found: $1"
  fi
  echo "ok   planted fault: $1"
}

test_planted_faults() {
  plant "a missing file with a hash" 's/ always;/;/'
  plant "another host name" 's/ always;/;/'
  plant "the start page" 's|^    location / \{|&\n      add_header X-TEST TEST;|'
  plant "a js file with a hash" 's|^    location /assets/ \{|&\n      add_header X-TEST TEST;|'
  plant "a missing file with a hash" 's/\(200\|304\) /[0-9]+ /'
  plant "index.html" 's/default "no-store"/default ""/'
  plant "another host name" '/return 421;/d'
  plant "/api/me" 's/\(api\|internal/(internal/'
  plant "the log holds no path, query, cookie or address" 's/"method":"\$request_method"/"method":"$request_uri"/'
}

open_in_browser() { # word for Playwright...
  ci/browser-tests.sh "$ca" --config start-page/playwright.config.ts "$@"
}

# The planted fault comes first, because each run deletes the pictures of the one before.
test_browser() {
  [[ -d e2e/node_modules ]] || (cd e2e && npm ci --ignore-scripts --no-audit --no-fund)
  start_changed "s/script-src 'self'/script-src 'none'/"
  if open_in_browser --grep "desktop-light en" >"$work/log" 2>&1 ||
    ! grep -q 'finding: CSP at / "script-src' "$work/log"; then
    cat "$work/log"
    fail "the browser does not report a script that the policy blocks"
  fi
  echo "ok   planted fault: the browser reports a script that the policy blocks"
  start_web app.localhost
  open_in_browser || fail "the start page has a fault in the browser"
  echo "ok   the start page opens in both languages without a finding"
}

policy_of_part_08() {
  git show "HEAD:$part_08" |
    awk '/^## 21\. / { on = 1 } on && /^```/ { n++; next } on && n == 1 { print } n == 2 { exit }' |
    paste -sd ' ' -
}

make_certificates
read_specification
same "both parts have the same policy" "$(policy_of_part_08)" "$(in_part_09 Content-Security-Policy)" >"$work/log"
no_red "$work/log"
start_web app.localhost
{
  test_container
  all_cases
} >"$work/log"
no_red "$work/log"
test_public_host
test_refused_start
test_planted_faults
test_browser
echo "All planted faults were found"

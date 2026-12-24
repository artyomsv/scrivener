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
# Docker, Node, certutil and the tools of ci/web-cases.sh. Port 8443 must be free.
# ci/test-web-proxy.sh has the cases of /api.
# shellcheck disable=SC2016 # Texts for sed and nginx.
set -euo pipefail
cd "$(dirname "$0")/.."

part_08=docs/spec/08-user-interface.md
one_year="max-age=31536000, immutable"
[[ $# -eq 1 ]] || {
  echo "usage: $0 <new folder>" >&2
  exit 2
}
stack=$1
work=$(mktemp -d)
# The network of this machine, because the network card of a new container makes Chromium stop a load.
web_network=(--network host)
# shellcheck source=ci/web-cases.sh
. ci/web-cases.sh
clean_up() {
  docker rm --force "$container" >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap clean_up EXIT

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
    same "a $path file is compressed" gzip "$(sed -nE 's/^content-encoding: ([a-z]+)$/\1/Ip' "$work/headers")"
  done
}

test_errors() {
  local path
  answer "a missing file with a hash" 404 "$no_store" "" /assets/TEST-00000000.js app.localhost
  for path in /api /internal/TEST /job/TEST /q/health /ai/TEST; do
    answer "$path" 404 "$no_store" "" "$path" app.localhost
  done
  answer "another host name" 421 "$no_store" "" / TEST.localhost
  answer "another host name that ends in ours" 421 "$no_store" "" /api/me TEST.app.localhost
  answer "a method that a file does not have" 405 "$no_store" "" / app.localhost --request POST
}

# The marker would be in a path, a query, a cookie or an address.
test_log() {
  ask "/CANARY-path?CANARY-query" app.localhost --cookie CANARY-name=CANARY-value --referer "$page/CANARY-from"
  ask /assets/CANARY-file app.localhost
  read_log 404
  log_fields
  same "the log holds the answer to the marker" '{"route":"static","method":"GET","status":404,"requestId":""}' \
    "$(tail -n 1 <<<"$log" | jq -c '{route, method, status, requestId}')"
  same "the log holds no path, query, cookie or address" "" "$(grep -E 'CANARY|127\.0\.0\.1' <<<"$log" || true)"
}

test_container() {
  same "it runs as its user" "101:101" "$(docker exec "$container" stat -c '%u:%g' /proc/1)"
  same "the root is read-only" "touch: /TEST: Read-only file system" \
    "$(docker exec --user 0 "$container" touch /TEST 2>&1 || true)"
  same "it holds no source map" "" "$(docker exec "$container" find /srv/ui -name '*.map')"
}

all_cases() {
  start_web app.localhost
  test_pages
  test_errors
  test_log
}

test_public_host() {
  start_web test.invalid
  {
    answer "public host: the start page forces TLS" 200 "$no_store" "$hsts" / test.invalid
    answer "public host: another host name" 421 "$no_store" "$hsts" / app.localhost
  } >"$work/log"
  no_red "$work/log"
}

refused() { # name of the variable that is wrong, public host, the same with the port, name of the service
  local code=0
  docker run --rm --network none --read-only --tmpfs /tmp --env "DOCVAULT_PUBLIC_HOST=$2" \
    --env "DOCVAULT_PUBLIC_HOST_PORT=$3" --env "DOCVAULT_UPSTREAM=$4" web:local >"$work/log" 2>&1 || code=$?
  if [[ $code -ne 1 ]] || ! grep -q "^web: $1 must be" "$work/log"; then
    cat "$work/log"
    fail "web starts with '$2', '$3' and '$4', or gives no reason"
  fi
}

test_refused_start() {
  local host port service
  for host in "" app.localhost:8443 APP.localhost 'a;b' .localhost; do
    refused DOCVAULT_PUBLIC_HOST "$host" "$host:8443" service.localhost:8443
  done
  for port in "" TEST.localhost:8443 app.localhost: app.localhost:0 'app.localhost:1;b' app.localhost:1:2; do
    refused DOCVAULT_PUBLIC_HOST_PORT app.localhost "$port" service.localhost:8443
  done
  for service in "" service.localhost :8443 'a;b:8443' service.localhost:TEST; do
    refused DOCVAULT_UPSTREAM app.localhost app.localhost:8443 "$service"
  done
  echo "ok   a wrong or missing name stops the start"
}

test_planted_faults() {
  plant "a missing file with a hash" 's/ always;/;/' all_cases
  plant "another host name" 's/ always;/;/' all_cases
  plant "the start page" 's|^    location / \{|&\n      add_header X-TEST TEST;|' all_cases
  plant "a js file with a hash" 's|^    location /assets/ \{|&\n      add_header X-TEST TEST;|' all_cases
  plant "a missing file with a hash" 's/\(200\|304\) /[0-9]+ /' all_cases
  plant "index.html" 's/default "no-store"/default ""/' all_cases
  plant "another host name" '/return 421;/d' all_cases
  plant "/internal/TEST" 's/\(internal\|/(/' all_cases
  plant "/api" 's|location = /api \{|location = /TEST {|' all_cases
  plant "the log holds no path, query, cookie or address" 's/"method":"\$request_method"/"method":"$request_uri"/' all_cases
}

open_in_browser() { # word for Playwright...
  ci/browser-tests.sh "$ca" --config start-page/playwright.config.ts "$@"
}

# The planted fault comes first, because each run deletes the pictures of the one before.
test_browser() {
  [[ -d e2e/node_modules ]] || (cd e2e && npm ci --ignore-scripts --no-audit --no-fund)
  change "s/script-src 'self'/script-src 'none'/"
  start_web app.localhost
  if open_in_browser --grep "desktop-light en" >"$work/log" 2>&1 ||
    ! grep -q 'finding: CSP at / "script-src' "$work/log"; then
    cat "$work/log"
    fail "the browser does not report a script that the policy blocks"
  fi
  echo "ok   planted fault: the browser reports a script that the policy blocks"
  changed=""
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
{
  all_cases
  test_container
} >"$work/log"
no_red "$work/log"
test_public_host
test_refused_start
test_planted_faults
test_browser
echo "All planted faults were found"

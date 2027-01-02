#!/usr/bin/env bash
# T-OPS-10: the headers of the image "web" on /api, also with 404, 413, 429 and 502. This is also the
# first part of T-UPL-02: a body of 50 MB with a marker goes through web in both directions, slowly, and
# web writes it to no file. The same for a body of 32 bytes, the size of an unlock key. The part of
# vault-service is in ci/search-stack.sh.
# T-DOC-20: a part of an export that breaks in the middle is a failed download behind web too, and the
# service hears that the browser went away.
# Also: a service that is stopped or hangs, limits, the forwarded headers and paths, the certificate of the
# service, its new address, and a log without a path. Planted faults in web/nginx.conf must turn the named
# cases red.
#
#   ci/test-web-proxy.sh
#
# A small Java program stands for the service (ci/web/TestService.java). Needs the images of
# ci/build.sh, a JDK and the tools of ci/web-cases.sh. Port 18443 must be free. It is not 8443, so
# ci/test-web.sh can run at the same time.
# shellcheck disable=SC2016 # Texts for sed, nginx and the shell in the container.
set -euo pipefail
cd "$(dirname "$0")/.."

work=$(mktemp -d)
stack=$work/stack
network=docvault-test-web-proxy
container=docvault-test-web-proxy
services=()
# After a stop in the middle, the finished cases show the place.
clean_up() {
  local code=$?
  if [[ $code -ne 0 && -e $work/log ]]; then tail -n 3 "$work/log" >&2; fi
  docker rm --force "$container" "${services[@]}" >/dev/null 2>&1 || true
  docker network rm "$network" >/dev/null 2>&1 || true
  rm -rf "$work"
}
web_network=(--network "$network" --publish 127.0.0.1:18443:8443)
# The address in each request stays the one with port 8443.
web_place=(--connect-to app.localhost:8443:127.0.0.1:18443)
# shellcheck source=ci/web-cases.sh
. ci/web-cases.sh
trap clean_up EXIT

own_id=00000000-0000-4000-8000-000000000000
upload=/api/uploads/TEST/content
max_bytes=50000000 # L11

# The headers that the service sets itself. They are read from the commit, as those of part 09.
in_part_03() {
  first_block "$part_03" '**Headers on every `/api` answer'
}

# The file has 200 KB more after its text. A pipe holds only 64 KB, so git always meets a reader that ends
# early, on a fast and on a busy computer.
read_long_file() (
  # shellcheck disable=SC2329 # first_block calls it.
  git() { command git "$@" | { cat && printf '%200000s\n' ""; }; }
  in_part_03 || echo "exit code $?"
)

# make_service read the wanted block, before a fault is planted. Here a planted fault could stop the script.
test_long_file() {
  same "a long file gives the same block" "$(<"$work/service/own-headers")" "$(read_long_file)"
}

plant_early_end() {
  local title="a long file gives the same block"
  (
    eval "$(declare -f first_block | sed 's/n == 1 { print }/& n == 2 { exit }/')"
    test_long_file
  ) >"$work/log"
  if ! grep -qxF "FAIL $title" "$work/log"; then
    cat "$work/log"
    fail "a planted fault was not found: $title"
  fi
  echo "ok   planted fault: $title"
}

key_file() { # name, certificate, key
  openssl pkcs12 -export -in "$2" -inkey "$3" -out "$work/service/$1.p12" -passout pass:TEST-word
  chmod 644 "$work/service/$1.p12"
}

# Three keys: the right one, one of our CA with another name, one of another CA with the right name.
make_service() {
  local tls=$stack/local/secrets/tls
  mkdir -m 755 "$work/service"
  javac -Xlint:all -Werror -d "$work/service" ci/web/TestService.java
  in_part_03 >"$work/service/own-headers"
  grep -v '^X-Request-Id: ' "$work/service/own-headers" >"$work/own"
  [[ $(wc -l <"$work/own") -eq 5 ]] || fail "$part_03 has not the five headers"
  openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -noenc -days 2 -subj /CN=TEST \
    -addext subjectAltName=DNS:vault-service.localhost -keyout "$work/other.key" -out "$work/other.crt" 2>/dev/null
  key_file right "$tls/vault-service.crt" "$tls/vault-service.key"
  key_file other-name "$tls/web.crt" "$tls/web.key"
  key_file other-ca "$work/other.crt" "$work/other.key"
  chmod -R a+rX "$work/service"
}

# Ends when the service listens. So the time of its start never counts for a case about web.
start_service() { # name of the container
  local end
  services+=("$1")
  docker run --detach --name "$1" --network "$network" --network-alias vault-service.localhost --read-only \
    --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges --volume "$work/service:/service:ro" \
    "$(awk '$1 == "temurin-jre" { print $3 }' deploy/images.lock)" \
    java -Dsun.net.httpserver.nodelay=true -cp /service TestService TEST-word /service/own-headers 8443=/service/right.p12 \
    8444=/service/other-name.p12 8445=/service/other-ca.p12 >/dev/null
  end=$((SECONDS + 60))
  until [[ $(docker logs "$1" 2>&1) == *ready* ]]; do
    if [[ $SECONDS -ge $end ]]; then
      docker logs "$1" >&2
      fail "the test service does not start"
    fi
    sleep 0.1
  done
}

# True as soon as the service answers through web
service_answers() { # seconds
  local end=$((SECONDS + $1))
  while [[ $SECONDS -lt $end ]]; do
    # An old address gives no answer at all, so do not wait long for one.
    ask /api/TEST app.localhost --max-time 3
    if [[ $status == 200 ]]; then return 0; fi
    sleep 0.5
  done
  return 1
}

start_all() {
  start_web app.localhost
  if ! service_answers 30; then
    docker logs "${services[-1]}"
    fail "the test service does not answer through web, last status $status"
  fi
}

no_body() { # title
  same "$1: no body" "" "$(tr -d '\0' <"$work/body")"
}

test_answers() {
  answer "an answer without own headers" 200 "$no_store" "" /api/TEST app.localhost
  answer "404 of the service" 404 "$no_store" "" /api/TEST-missing app.localhost
  # Two headers come only from web.
  {
    grep -v '^Cache-Control: ' "$work/own"
    grep -E '^(Cross-Origin-Opener|Permissions)-Policy: ' "$work/common"
  } >"$work/common-api"
  common=$work/common-api
  answer "the service keeps its own headers" 200 "$no_store" "" /api/TEST-own-headers app.localhost
  common=$work/common
  ask /api/TEST app.localhost --header "Accept-Encoding: gzip"
  same "an answer of the service is not compressed" "" "$(grep -i '^content-encoding:' "$work/headers" || true)"
}

# The service gives each request back. The address 192.0.2.1 is only for samples.
test_forwarding() {
  local path gateway name invented=()
  for name in X-Forwarded-Host X-Forwarded-Proto X-Forwarded-For X-Forwarded-Port X-Forwarded-Prefix X-Forwarded-Ssl; do
    invented+=(--header "$name: 192.0.2.1")
  done
  gateway=$(docker network inspect --format '{{(index .IPAM.Config 0).Gateway}}' "$network")
  ask "/api/TEST?a=TEST%2F1" app.localhost "${invented[@]}" --header "Forwarded: for=192.0.2.1"
  same "the forwarded headers are those of web" \
    "$(printf '%s\n' "host: app.localhost:8443" "x-forwarded-for: $gateway" "x-forwarded-host: app.localhost:8443" \
      "x-forwarded-proto: https")" \
    "$(tr '[:upper:]' '[:lower:]' <"$work/body" | grep -E '^(host|x-forwarded-[a-z]+|forwarded):' | LC_ALL=C sort)"
  same "the path and the query arrive as they came" "/api/TEST?a=TEST%2F1" "$(head -n 1 "$work/body")"
  # The service would answer each of them with 200. A decoded path can look like one under /api.
  for path in /api /internal/TEST /job/TEST /q/health /ai/TEST /internal/..%2fapi/TEST /api/..%2finternal/TEST \
    /internal/../api/TEST /api/%54EST /api/TEST.json //api/TEST; do
    answer "$path" 404 "$no_store" "" "$path" app.localhost --path-as-is
  done
}

test_limits() {
  if [[ ! -e $work/too-large ]]; then head -c "$((max_bytes + 1))" /dev/zero >"$work/too-large"; fi
  answer "one byte over the limit" 413 "$no_store" "" "$upload" app.localhost --upload-file "$work/too-large"
  no_body "one byte over the limit"
  # Without a length, web sees the last byte only after it sent the others to the service.
  answer "one byte over the limit without a length" 413 "$no_store" "" "$upload" app.localhost \
    --header "Transfer-Encoding: chunked" --upload-file "$work/too-large"
  # The service gives it back, so the test also sees that curl sent all of it.
  ask /api/TEST app.localhost --header "Cookie: TEST=$(printf '%020000d' 0)"
  same "a login cookie of 20,000 characters" "200 20000" "$status $(sed -n 's/^Cookie: TEST=//p' "$work/body" | tr -d '\n' | wc -c)"
}

# The limit is 50 per second and 100 at once, for both paths together, also with a slash at the end. So
# the number of good answers depends on the time. With two counters it would be two times as large.
test_open_paths() {
  local start=${EPOCHREALTIME/./} passed most together crowd
  curl --silent --cacert "$ca" "${web_place[@]}" --max-time 15 --parallel --parallel-max 20 --output /dev/null --write-out '%{http_code}\n' \
    "$page/api/{me,public-config,me/}?[1-300]" >"$work/codes"
  most=$((103 + (${EPOCHREALTIME/./} - start) / 20000))
  # Each 20 ms one request is good again, and on a busy computer one request after the other is not
  # faster than that. So a crowd keeps the limit full while this one asks.
  curl --silent --cacert "$ca" "${web_place[@]}" --max-time 15 --parallel --parallel-max 20 --output /dev/null \
    "$page/api/me?[1-100000]" &
  crowd=$!
  for _ in {1..50}; do
    ask /api/me app.localhost
    if [[ $status == 429 ]]; then break; fi
  done
  kill "$crowd" 2>/dev/null || true
  wait "$crowd" 2>/dev/null || true
  check_answer "too many requests to the open paths" 429 "$no_store" ""
  no_body "too many requests to the open paths"
  same "429 says when to try again" "Retry-After: 1" "$(grep -i '^retry-after:' "$work/headers" || true)"
  passed=$(grep -c '^200$' "$work/codes" || true)
  together="$passed good answers, wanted are 101 to $most"
  if [[ $passed -ge 101 && $passed -le $most ]]; then together=yes; fi
  same "the open paths have one limit together" yes "$together"
  same "the other answers are 429" "200 429" "$(LC_ALL=C sort -u "$work/codes" | paste -sd ' ' -)"
  ask /api/TEST app.localhost
  same "the other paths have no limit in web" 200 "$status"
}

test_log() {
  ask /api/TEST-missing app.localhost
  read_log 404
  ask "/api/CANARY-path?CANARY-query" app.localhost --cookie CANARY-name=CANARY-value --referer "$page/CANARY-from"
  read_log 200
  log_fields
  same "the log holds the answer to the marker" \
    "{\"route\":\"api\",\"method\":\"GET\",\"status\":200,\"requestId\":\"$own_id\"}" \
    "$(tail -n 1 <<<"$log" | jq -c '{route, method, status, requestId}')"
  same "the log holds no path, query, cookie or address" "" "$(grep -E 'CANARY|([0-9]+\.){3}[0-9]' <<<"$log" || true)"
}

all_cases() {
  start_all
  test_answers
  test_forwarding
  test_limits
  test_log
  test_open_paths
}

# The static pages work without the service, so web itself starts.
test_certificate() {
  start_web app.localhost --env DOCVAULT_UPSTREAM=vault-service.localhost:8444
  answer "a service with another name" 502 "$no_store" "" /api/TEST app.localhost
  no_body "a service with another name"
  start_web app.localhost --env DOCVAULT_UPSTREAM=vault-service.localhost:8445
  answer "a service with a certificate of another CA" 502 "$no_store" "" /api/TEST app.localhost
}

# Each worker of nginx keeps addresses for itself. With more than one, a worker that never asked before
# finds the new address also without "valid". So the case would say nothing about an old address.
start_one_worker() {
  local before=$changed
  sed 's/^worker_processes auto;$/worker_processes 1;/' "${changed:-web/nginx.conf}" >"$work/one-worker.conf"
  chmod 644 "$work/one-worker.conf"
  grep -qx 'worker_processes 1;' "$work/one-worker.conf" || fail "web/nginx.conf has no line for the workers"
  changed=$work/one-worker.conf
  start_web app.localhost
  changed=$before
}

# A new container of the service has another address, and web stays. Both run for a moment, so Docker
# cannot give the old address again. Nobody asks web in this moment, so it never learns both.
# 7 s: web keeps the old address for max 3 s, a last request to it can wait 2 s, and 2 s are room.
test_new_address() {
  local answers=no start
  docker rm --force "${services[@]}" >/dev/null 2>&1 || true
  start_one_worker
  answer "no service" 502 "$no_store" "" /api/TEST app.localhost
  start_service "$network-1"
  if service_answers 30; then answers=yes; fi
  same "web finds a service that starts later" yes "$answers"
  start_service "$network-2"
  docker rm --force "$network-1" >/dev/null
  start=${EPOCHREALTIME/./}
  if service_answers 7; then answers=yes; else answers=no; fi
  echo "time until web finds the new address: $(((${EPOCHREALTIME/./} - start) / 1000)) ms"
  same "web finds the new address of the service" yes "$answers"
}

within_5_seconds() { # title. The status is 502 or 504, both show the same screen
  local start=${EPOCHREALTIME/./} spent
  # Without the limit, curl gives up after 15 s. This is a red case and not the end of the script.
  ask /api/TEST app.localhost || true
  spent=$(((${EPOCHREALTIME/./} - start) / 1000))
  echo "time $1: $spent ms, status $status"
  if [[ $status =~ ^50[24]$ && $spent -le 5000 ]]; then spent=yes; fi
  same "$1: an error after at most 5 s" yes "$spent"
}

# The container without a CPU still takes the connection, but nobody answers. A stopped one has no address,
# and web can still know the old one for 2 to 3 seconds.
test_outage() {
  start_all
  docker pause "${services[-1]}" >/dev/null
  within_5_seconds "a service that hangs"
  docker unpause "${services[-1]}" >/dev/null
  if service_answers 30; then ask /api/TEST app.localhost; fi
  same "the service answers again after it hung" 200 "$status"
  docker stop --time 1 "${services[-1]}" >/dev/null
  within_5_seconds "a service that was stopped a moment ago"
  sleep 4
  within_5_seconds "a stopped service, and web forgot its address"
  docker start "${services[-1]}" >/dev/null
}

# Reads each open file and each file in /tmp of the container, again and again. nginx deletes the name
# of a temporary file at once, so a search by name is not enough. "-f" leaves out pipes and sockets.
search='
  touch /tmp/TEST-started
  until [ -e /tmp/TEST-stop ]; do
    for file in /proc/[0-9]*/fd/* $(find /tmp -type f); do
      if [ -f "$file" ] && grep -qF CANARY- "$file" 2>/dev/null; then readlink "$file" || echo "$file"; fi
    done
  done | sort -u'

watched() { # title, command...
  local title=$1 pid end
  shift
  docker exec "$container" rm -f /tmp/TEST-started /tmp/TEST-stop
  docker exec "$container" sh -c "$search" >"$work/found" &
  pid=$!
  # Without this the body can be through before the first look, and then the case says nothing.
  end=$((SECONDS + 60))
  until docker exec "$container" test -e /tmp/TEST-started; do
    [[ $SECONDS -lt $end ]] || fail "the search for files does not start"
    sleep 0.1
  done
  "$@"
  docker exec "$container" touch /tmp/TEST-stop
  wait "$pid" || fail "the search for files stopped"
  same "$title: no file while it runs" "" "$(<"$work/found")"
}

slowly=(--limit-rate 10M --max-time 60)
download() {
  ask "$upload" app.localhost "${slowly[@]}"
}
send() {
  ask "$upload" app.localhost "${slowly[@]}" --upload-file "$work/large"
}

# Prints each file of the container with a marker, and each one that grep cannot read. It first plants two
# files with a marker, so an empty answer means that the search did not run. The user of web cannot open
# some folders of root, and web cannot write there.
look='for file; do
  [ -r "$file" ] || continue
  grep -qF CANARY- "$file"
  case $? in 0) echo "$file" ;; 1) ;; *) echo "not searched: $file" ;; esac
done'
marked_files() {
  docker exec --env "LOOK=$look" "$container" sh -c '
    for place in /dev/shm /tmp; do echo CANARY-control >"$place/TEST-control"; done
    find / /dev/shm \( -path /proc -o -path /sys -o -path /dev \) -prune -o -type f -exec sh -c "$LOOK" sh {} + 2>/dev/null
    rm /dev/shm/TEST-control /tmp/TEST-control' | LC_ALL=C sort
}

test_marked_files() {
  same "no file of the container has the marker, only the two planted ones" $'/dev/shm/TEST-control\n/tmp/TEST-control' \
    "$(marked_files)"
}

# A search that cannot run must turn the case red, and not look like "nothing found".
plant_search() { # title, sed command for the functions, word for the log
  (
    look=$(sed "$2" <<<"$look")
    eval "$(declare -f marked_files | sed "$2")"
    test_marked_files
  ) >"$work/log" 2>&1
  if ! grep -q '^FAIL no file of the container has the marker' "$work/log" || ! grep -qF -- "$3" "$work/log"; then
    cat "$work/log"
    fail "a planted fault was not found: $1"
  fi
  echo "ok   planted fault: $1"
}

test_stream() {
  start_all
  watched "50 MB from the service" download
  mv "$work/body" "$work/large"
  same "50 MB from the service arrive, with a marker in each 4 KB" "200 $max_bytes 12208" \
    "$status $(stat -c %s "$work/large") $(grep -c '^CANARY-body ' "$work/large")"
  watched "50 MB to the service" send
  same "50 MB to the service arrive" "200 $max_bytes $(sha256sum <"$work/large" | cut -d ' ' -f 1)" "$status $(<"$work/body")"
  test_marked_files
}

send_key() {
  ask /api/vault/checks/TEST/unlock-key app.localhost --request PUT --header "Content-Type: application/octet-stream" \
    --data-binary "@$work/key"
}

# nginx treats a small body in another way: it fits into the buffer in memory.
test_small_body() {
  start_all
  printf CANARY-small-body-of-32-bytes-ok >"$work/key"
  watched "32 bytes to the service" send_key
  same "32 bytes to the service arrive" "200 32 $(sha256sum <"$work/key" | cut -d ' ' -f 1)" "$status $(<"$work/body")"
}

# The numbers of curl: 18 and 56 for a connection that ends too early, 92 for a stream of HTTP/2.
test_cut_part() {
  local code=0
  start_all
  curl --silent --cacert "$ca" "${web_place[@]}" --max-time 15 --output "$work/body" \
    "$page/api/exports/TEST-cut/parts/1" || code=$?
  if [[ $code =~ ^(18|56|92)$ ]]; then code=failed; fi
  same "a part of an export that breaks is a failed download" "failed CANARY-part" "$code $(<"$work/body")"
}

test_browser_gone() {
  local pid end
  start_all
  curl --silent --cacert "$ca" "${web_place[@]}" --max-time 60 --no-buffer --output "$work/part" \
    "$page/api/exports/TEST-long/parts/1" &
  pid=$!
  end=$((SECONDS + 30))
  until [[ -s $work/part || $SECONDS -ge $end ]]; do sleep 0.1; done
  ask /api/TEST-gone app.localhost
  same "a part runs while the browser takes it" "gone: false" "$(<"$work/body")"
  kill "$pid" 2>/dev/null || true
  wait "$pid" 2>/dev/null || true
  end=$((SECONDS + 10))
  until [[ $(<"$work/body") == "gone: true" || $SECONDS -ge $end ]]; do
    sleep 0.1
    ask /api/TEST-gone app.localhost
  done
  same "the service hears that the browser went away" "gone: true" "$(<"$work/body")"
}

# Runs all functions, so one log shows each fault.
run() { # function...
  local cases red=0
  for cases in "$@"; do
    "$cases" >"$work/log"
    cat "$work/log"
    if grep -q '^FAIL' "$work/log"; then red=1; fi
  done
  [[ $red -eq 0 ]] || fail "a case above is red"
}

test_planted_faults() {
  plant_early_end
  plant_search "the search for a marker does not start" 's/"$container"/TEST-missing/' TEST-missing
  plant_search "the search for a marker cannot read a file" 's/grep -qF/grep --TEST/' "not searched: /"
  plant_search "a third file has a marker" 's|for place in|echo CANARY- >/tmp/TEST-third; &|' /tmp/TEST-third
  plant "50 MB to the service: no file while it runs" 's/proxy_request_buffering off/proxy_request_buffering on/' test_stream
  plant "32 bytes to the service: no file while it runs" \
    's/proxy_request_buffering off;/proxy_request_buffering on; client_body_in_file_only clean;/' test_small_body
  plant "50 MB from the service: no file while it runs" \
    's/proxy_buffering off/proxy_buffering on/; /proxy_max_temp_file_size/d' test_stream
  plant $'a service with another name\na service with a certificate of another CA' \
    's/proxy_ssl_verify on/proxy_ssl_verify off/' test_certificate
  plant "a service with another name" 's/proxy_ssl_name \$proxy_host/proxy_ssl_name app.localhost/' test_certificate
  plant "a part of an export that breaks is a failed download" \
    's/proxy_http_version 1.1/proxy_http_version 1.0/' test_cut_part
  plant "a service with another name: no body" '/error_page 413/d' test_certificate
  plant "web finds the new address of the service" 's/ valid=2s//' test_new_address
  plant "web finds the new address of the service" 's/ valid=2s/ valid=20s/' test_new_address
  plant "a service that hangs: an error after at most 5 s" '/proxy_connect_timeout/d' test_outage
  plant "32 bytes to the service arrive" 's/proxy_connect_timeout 2s;/& proxy_read_timeout 2s;/' test_small_body
  plant $'one byte over the limit\none byte over the limit without a length' \
    's/client_max_body_size 50000000/client_max_body_size 50000001/' all_cases
  plant "a login cookie of 20,000 characters" '/large_client_header_buffers/d' all_cases
  plant "the service keeps its own headers" 's/(X-Content-Type-Options) \S+/\1 nosniff/' all_cases
  plant "an answer without own headers" 's/"" "same-origin";/"" "";/' all_cases
  plant "an answer of the service is not compressed" \
    's/^    location \/api\/ \{/&\n      gzip on; gzip_proxied any; gzip_types *; gzip_min_length 1;/' all_cases
  plant "the forwarded headers are those of web" '/X-Forwarded-Port/d' all_cases
  plant "the forwarded headers are those of web" 's/X-Forwarded-For \$remote_addr/X-Forwarded-For $proxy_add_x_forwarded_for/' all_cases
  plant "/internal/TEST" 's/\(internal\|job/(job/' all_cases
  plant "/internal/..%2fapi/TEST" '/docvault_plain_path \{/,/\}/ s/default "";/default yes;/' all_cases
  plant "the open paths have one limit together" 's/limit_req_zone \$server_name/limit_req_zone $uri/' all_cases
  plant "the open paths have one limit together" 's|me\)/\?\$ \{|me)$ {|' all_cases
  plant "too many requests to the open paths" '/limit_req zone/d' all_cases
  plant "the log holds no path, query, cookie or address" 's/"method":"\$request_method"/"method":"$request_uri"/' all_cases
}

docker network create "$network" >/dev/null
make_certificates
read_specification
make_service
run test_long_file test_new_address all_cases test_certificate test_outage test_stream test_small_body \
  test_cut_part test_browser_gone
test_planted_faults
echo "All planted faults were found"

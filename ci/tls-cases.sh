#!/usr/bin/env bash
# T-OPS-11 inside the stack: each client of web and vault-service refuses a certificate of another CA and a
# wrong name. ci/test-stack.sh reads this file while its stack runs, and has the functions "same" and
# "within". The class TlsTest of stack-tests has the connections of the browser.
#
# A small server (ci/tls/TlsStandIn.java) stands for the called one. It writes whether a client sent data to
# it, so the judge is never the client itself. Each connection has three ports there, one after the other:
# the right certificate, one of another CA with the right name, and one of our CA with another name. The real
# images call it with the real settings of compose.yml. Only the host and the port are changed.
# shellcheck disable=SC2016 # Texts for the shell in the container.
set -euo pipefail

root=${root:?set by ci/test-stack.sh}
work=${work:?set by ci/test-stack.sh}
local=${local:?set by ci/test-stack.sh}
tls_server=docvault-tls-server
tls_host=tls-test.localhost
tls_connections=()

# The first port of the next connection
tls_port=7000
next_tls_port() { tls_port=$((tls_port + 10)); }

remove_tls_containers() {
  docker ps --all --quiet --filter name='^docvault-tls-' | xargs -r docker rm --force >/dev/null 2>&1 || true
}

# init.sh in an own folder, with our name for "web". With the key of the CA in it, it uses this CA.
make_tls_folder() { # name, source of the CA or nothing
  local folder=$work/tls/$1/local
  mkdir -p "$folder/secrets/tls"
  cp "$work/deploy/images.lock" "$work/tls/$1/"
  sed "s/web=app.localhost/web=$tls_host/" "$local/init.sh" >"$folder/init.sh"
  if [[ -n ${2:-} ]]; then cp "$2"/ca.{crt,key} "$folder/secrets/tls/"; fi
  bash "$folder/init.sh" >/dev/null
}

tls_key_file() { # name, folder, certificate
  local from=$work/tls/$2/local/secrets/tls
  openssl pkcs12 -export -in "$from/$3.crt" -inkey "$from/$3.key" -certfile "$from/ca.crt" \
    -out "$work/tls/doors/$1.p12" -passout pass:TEST-word
}

make_tls_files() {
  local built=$root/vault-service/build/quarkus-app
  mkdir -p "$work/tls/doors" "$work/tls/probe"
  make_tls_folder ours "$local/secrets/tls"
  make_tls_folder other
  tls_key_file right ours web
  tls_key_file other-ca other web
  tls_key_file other-name ours keycloak
  javac -d "$work/tls/doors" "$root/ci/tls/TlsStandIn.java"
  javac -proc:none -cp "$built/app/*:$built/lib/main/*" -d "$work/tls/probe" "$root/ci/tls/S3Probe.java"
}

start_tls_server() {
  local port doors=()
  for port in $(seq 7010 10 7190); do
    doors+=("$port=/doors/right.p12" "$((port + 1))=/doors/other-ca.p12" "$((port + 2))=/doors/other-name.p12")
  done
  docker run --detach --name "$tls_server" --network "${COMPOSE_PROJECT_NAME}_app" --network-alias "$tls_host" \
    --user "$(id -u):$(id -g)" --read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges \
    --volume "$work/tls/doors:/doors:ro" "$(awk '$1 == "temurin-jre" { print $3 }' "$work/deploy/images.lock")" \
    java -Xmx128m -cp /doors TlsStandIn TEST-word "${doors[@]}" >/dev/null
  docker network connect --alias "$tls_host" "${COMPOSE_PROJECT_NAME}_data" "$tls_server"
  tls_wait 20 tls_server_is_ready || docker logs "$tls_server" >&2
}

tls_server_is_ready() { [[ $(docker logs "$tls_server" 2>&1) == *ready* ]]; }

tls_wait() { # seconds, command that ends with 0 when it is there
  local end=$((SECONDS + $1))
  shift
  until "$@"; do
    if [[ $SECONDS -ge $end ]]; then return 1; fi
    sleep 0.3
  done
}

# What the server says about the clients of a port. Nothing when no client came.
tls_answer() { # port
  docker logs "$tls_server" 2>&1 | sed -n "s/^$1 //p" | sort -u
}
tls_has_answer() { [[ -n $(tls_answer "$1") ]]; }

# In the background: the service can stay when only the login fails.
run_tls_client() { # port or name, word for "docker compose run"..., service, command or nothing
  docker compose run --detach --no-deps -T --name "docvault-tls-$1" "${@:2}" \
    >"$work/tls/run-$1" 2>&1 </dev/null || cat "$work/tls/run-$1" >&2
}

# One more container of vault-service that surely runs. The cases must ask from the service itself.
test_right_container() {
  local id
  run_tls_client other --entrypoint sleep vault-service 120
  id=$(docker compose ps --quiet vault-service)
  same "TLS: the questions come from the running service, also beside other containers of it" "true ${id:0:12}" \
    "$(docker inspect -f '{{.State.Running}}' docvault-tls-other) $(within vault-service cat /proc/sys/kernel/hostname)"
  docker rm --force docvault-tls-other >/dev/null
}

# Each address in the settings of vault-service and of "migrate", also one that comes later. The public
# origin is only a name, nobody calls it.
tls_addresses() {
  docker compose config --format json | jq -r '
    .services | to_entries[] | select(.key == "vault-service" or .key == "migrate") | .key as $service
    | .value.environment | to_entries[] | select(.key != "DOCVAULT_PUBLIC_ORIGIN")
    | select(.value // "" | test("^[a-z:]+://")) | "\($service) \(.key) \(.value)"'
}

start_vault_service_clients() {
  local service name address door
  while read -r service name address; do
    next_tls_port
    tls_connections+=("$tls_port $service with $name")
    for door in 0 1 2; do
      run_tls_client $((tls_port + door)) \
        --env "$name=$(sed -E "s,://[^/]+,://$tls_host:$((tls_port + door))," <<<"$address")" "$service" &
    done
  done < <(tls_addresses)
}

# The first address is the real S3.
start_s3_client() {
  local addresses=(https://s3.localhost:8333) door
  next_tls_port
  tls_connections+=("$tls_port vault-service to S3")
  for door in 0 1 2; do addresses+=("https://$tls_host:$((tls_port + door))"); done
  docker compose run --rm --no-deps -T --name docvault-tls-s3 --entrypoint java \
    --volume "$work/tls/probe:/probe:ro" --volume "$local/secrets/s3_app:/run/secrets/s3_app:ro" vault-service \
    @/app/java.options -cp '/probe:/app/app/*:/app/lib/main/*' S3Probe "${addresses[@]}" \
    >"$work/tls/s3" 2>"$work/tls/s3-messages" </dev/null &
}

start_web_clients() { # title, option for "docker compose run"...
  local door
  next_tls_port
  tls_connections+=("$tls_port $1")
  for door in 0 1 2; do
    ask_tls_web $((tls_port + door)) "${@:2}" &
  done
}

# The new container of web answers after a moment. It has no port on this machine.
ask_tls_web() { # port, option for "docker compose run"...
  run_tls_client "$1" --env "DOCVAULT_UPSTREAM=$tls_host:$1" "${@:2}" web
  tls_wait 20 web_called "$1" || docker logs "docvault-tls-$1" >&2
}

web_called() { # port
  within vault-service sh -c "printf 'GET /api/public-config HTTP/1.0\r\nHost: app.localhost\r\n\r\n' |
    timeout 5 openssl s_client -quiet -connect docvault-tls-$1:8443 -servername app.localhost" >/dev/null || true
  tls_has_answer "$1"
}

tls_cases() { # title, first port
  local door names=("accepts the right certificate" "refuses a certificate of another CA" "refuses a wrong name")
  local wanted=(accepted refused refused)
  for door in 0 1 2; do
    tls_wait 60 tls_has_answer $(($2 + door)) || docker logs --tail 20 "docvault-tls-$(($2 + door))" >&2 || true
    same "TLS: $1: ${names[door]}" "${wanted[door]}" "$(tls_answer $(($2 + door)))"
  done
}

# The versions that a server takes, for a client that wants our CA and the right name. Old versions have only
# old ciphers. The alert comes from the server, so a client without TLS 1.1 does not look like a refusal.
tls_versions() { # address, name, more words for openssl
  within vault-service sh -c '
    address=$1 name=$2
    shift 2
    for version in tls1_1 tls1_2 tls1_3; do
      timeout 10 openssl s_client -brief -connect "$address" -servername "$name" -verify_hostname "$name" \
        -verify_return_error -CAfile /run/secrets/tls_ca -cipher DEFAULT@SECLEVEL=0 "-$version" "$@" </dev/null 2>&1 |
        grep -oE "alert protocol version|TLSv1[.0-9]*$|verify error.*" | head -n 1
    done' sh "$@" | xargs
}

# The TLS registry of Quarkus gives vault-service only 1.3. The others also take 1.2.
test_tls_versions() {
  local server name
  for server in app.localhost:8443 id.localhost:8444 vault-service.localhost:8443 postgres.localhost:5432 s3.localhost:8333; do
    name=${server%:*}
    if [[ $name == postgres.localhost ]]; then set -- -starttls postgres; else set --; fi
    same "TLS: $name has the right certificate, takes 1.3 and refuses 1.1" \
      "alert protocol version $([[ $name == vault-service.localhost ]] && echo alert protocol version || echo TLSv1.2) TLSv1.3" "$(tls_versions "$server" "$name" "$@")"
  done
}

# The same nginx.conf, but it checks no certificate and takes the old version.
start_planted_web() {
  sed -E 's/proxy_ssl_verify on;/proxy_ssl_verify off;/
    s/^( *)ssl_protocols .*/\1ssl_protocols TLSv1.1 TLSv1.2 TLSv1.3; ssl_ciphers DEFAULT:@SECLEVEL=0;/' \
    "$root/web/nginx.conf" >"$work/tls/nginx.conf"
  chmod 644 "$work/tls/nginx.conf"
  start_web_clients "planted web" --volume "$work/tls/nginx.conf:/app/nginx.conf:ro"
}

# Two more clients that accept everything: one of HTTPS and one of PostgreSQL
start_planted_clients() {
  local door
  next_tls_port
  tls_connections+=("$tls_port planted openssl")
  for door in 0 1 2; do
    within vault-service sh -c "echo TEST | timeout 5 openssl s_client -quiet -connect $tls_host:$((tls_port + door))" >/dev/null || true
  done
  next_tls_port
  tls_connections+=("$tls_port planted psql")
  for door in 0 1 2; do
    within postgres psql -X -w "host=$tls_host port=$((tls_port + door)) user=TEST dbname=TEST sslmode=require" \
      -c 'SELECT 1' >/dev/null || true
  done
}

# The cases must turn red for a client that accepts everything.
test_planted_tls() { # title, first port
  local out
  out=$(tls_cases "$@")
  same "planted fault: TLS: the cases find a client that accepts everything: $1" "ok FAIL FAIL" \
    "$(awk '$1 == "ok" || $1 == "FAIL" { print $1 }' <<<"$out" | xargs)"
}

test_tls() {
  local start=$SECONDS row
  make_tls_files
  start_tls_server
  test_right_container
  start_vault_service_clients
  start_s3_client
  start_web_clients "web to vault-service"
  start_planted_web
  same "planted fault: TLS: the search finds a server with TLS 1.1" "TLSv1.1 TLSv1.2 TLSv1.3" \
    "$(tls_wait 60 tls_has_answer "$tls_port" && tls_versions "docvault-tls-$tls_port:8443" app.localhost)"
  start_planted_clients
  test_tls_versions
  for row in "${tls_connections[@]}"; do
    if [[ ${row#* } == planted* ]]; then
      test_planted_tls "${row#* }" "${row%% *}"
    else
      tls_cases "${row#* }" "${row%% *}"
    fi
  done
  wait
  same "TLS: the S3 client of vault-service works with the real S3" works "$(head -n 1 "$work/tls/s3")"
  if [[ $(head -n 1 "$work/tls/s3") != works ]]; then cat "$work/tls/s3" "$work/tls/s3-messages" >&2; fi
  same "TLS: all addresses of the service were found" yes \
    "$([[ $(tls_addresses | grep -cE '^(vault-service DOCVAULT_(DB_APP|DB_WORKER|LOGIN)|migrate DOCVAULT_DB_MIGRATE)_URL ') -eq 4 ]] && echo yes || echo no)"
  remove_tls_containers
  echo "the cases of TLS needed $((SECONDS - start)) seconds"
}

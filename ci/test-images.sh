#!/usr/bin/env bash
# Tests the images that ci/build.sh built from the commit HEAD: what goes into the build, users,
# rights and labels, and that they start with a read-only root. Needs Docker with
# buildx, curl, jq and openssl. The rules for each image are in ci/image-rules.sh later (E05-14).
set -euo pipefail
cd "$(dirname "$0")/.."

work=$(mktemp -d)
containers=()
clean_up() {
  if [[ ${#containers[@]} -gt 0 ]]; then docker rm --force "${containers[@]}" >/dev/null 2>&1 || true; fi
  rm -rf "$work"
}
trap clean_up EXIT

fail() {
  echo "FAIL $1"
  exit 1
}

same() { # title, expected, actual
  if [[ $2 != "$3" ]]; then
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
    exit 1
  fi
  echo "ok   $1"
}

# All files that Docker gets from a folder, one path per line.
context_files() { # folder
  rm -rf "$work/seen"
  docker buildx build --quiet --output "type=local,dest=$work/seen" --file - "$1" \
    <<<$'FROM scratch\nCOPY . /' >/dev/null
  (cd "$work/seen" && find . -type f | sed 's|^\./||' | LC_ALL=C sort)
}

test_context() {
  local app=vault-service/build/quarkus-app file folder=$work/context
  local good=(LICENSE NOTICE "build/licences/Maven~TEST~1.txt" ui/dist/index.html ui/dist/assets/TEST.js
    "$app/app/TEST.jar" "$app/lib/boot/TEST.jar" "$app/lib/main/TEST.jar" "$app/quarkus-run.jar"
    "$app/quarkus/TEST.jar" "$app/quarkus/quarkus-application.dat" deploy/ops/TEST.sh deploy/postgres/TEST.sh)
  local private=(.env TEST-private.txt docs/TEST.md deploy/local/secrets/TEST-key
    deploy/ops/TEST-private.txt deploy/postgres/TEST-private.txt ui/.env ui/TEST.pdf
    vault-service/.env vault-service/build/TEST-private "$app/.env" "$app/TEST-private.txt" "$app/app/.env"
    "$app/lib/main/TEST-key.pem" "$app/quarkus/TEST-private.txt" build/licences/TEST-key.pem build/state/ui)
  for file in "${good[@]}" "${private[@]}"; do
    mkdir -p "$(dirname "$folder/$file")"
    echo TEST >"$folder/$file"
  done
  cp .dockerignore "$folder"
  same "only the outputs reach the build" "$(printf '%s\n' "${good[@]}" | LC_ALL=C sort)" "$(context_files "$folder")"
  echo '!vault-service/' >>"$folder/.dockerignore"
  context_files "$folder" >"$work/log"
  grep -qxF "$app/TEST-private.txt" "$work/log" || fail "a planted hole in .dockerignore was not found"
  echo "ok   a planted hole in .dockerignore is found"
}

test_settings() {
  local name user
  while read -r name user; do
    same "$name: user" "$user" "$(docker image inspect -f '{{.Config.User}}' "$name:local")"
    same "$name: only the labels title, commit and licence" \
      "$(jq -ncS --arg title "$name" --arg commit "$(git rev-parse HEAD)" '{
        "org.opencontainers.image.title": $title,
        "org.opencontainers.image.revision": $commit,
        "org.opencontainers.image.licenses": "All rights reserved"}')" \
      "$(docker image inspect -f '{{json .Config.Labels}}' "$name:local" | jq -cS .)"
    same "$name: linux/amd64" linux/amd64 "$(docker image inspect -f '{{.Os}}/{{.Architecture}}' "$name:local")"
  done <<<$'vault-service 10010:10010\nweb 101\nops-tools 10012:10012'
}

in_image() { # image, program, word...
  local image=$1 program=$2
  shift 2
  docker run --rm --network none --entrypoint "$program" "$image:local" "$@" 2>&1 || true
}

# The hash and the name of each file below the folder "."
hashes='find . -type f -exec sha256sum {} + | LC_ALL=C sort -k 2'

# The user of the image must open each folder and read each file. The list of the libraries is no part of the image.
test_content() {
  same "vault-service: its user can read each file that Gradle made" \
    "$(cd vault-service/build/quarkus-app && bash -c "$hashes" | grep -v ' \./quarkus-app-dependencies\.txt$')" \
    "$(in_image vault-service sh -c "cd /app && $hashes")"
  same "web: its user can read each file that npm made" "$(cd ui/dist && bash -c "$hashes")" \
    "$(in_image web sh -c "cd /srv/ui && $hashes")"
}

test_files() {
  same "vault-service: the files belong to root" $'755 0:0\n755 0:0\n644 0:0\n644 0:0' \
    "$(in_image vault-service stat -c '%a %u:%g' /app /app/lib /app/quarkus-run.jar /licenses/LICENSE)"
  same "web: the files belong to root" $'755 0:0\n644 0:0\n644 0:0' \
    "$(in_image web stat -c '%a %u:%g' /srv/ui /srv/ui/index.html /licenses/LICENSE)"
  same "vault-service: the process cannot change a file" "touch: cannot touch '/app/quarkus-run.jar': Permission denied" \
    "$(in_image vault-service touch /app/quarkus-run.jar)"
  same "web: the foreign server block is gone" "" "$(in_image web ls /etc/nginx/conf.d)"
  [[ $(in_image vault-service ls /licenses/libraries) == *Maven~io.quarkus* ]] || fail "no licence of a Java library"
  [[ $(in_image web ls /licenses/libraries) == *npm~react~* ]] || fail "no licence of an npm library"
  echo "ok   the licences of the libraries are in the images"
}

start() { # container port, word for docker run... Sets "container" and "address"
  local port=$1
  shift
  container=$(docker run --detach --read-only --tmpfs /tmp:size=64m,mode=1777,noexec,nosuid --cap-drop ALL \
    --security-opt no-new-privileges --volume "$work/tls:/tls:ro" --publish "127.0.0.1::$port" "$@")
  containers+=("$container")
  address=https://localhost:$(docker port "$container" "$port/tcp" | sed 's/.*://')
}

load() { # path
  if ! curl --silent --show-error --fail --cacert "$work/tls/server.crt" --retry 30 --retry-delay 1 \
    --retry-all-errors --max-time 5 "$address$1"; then
    docker logs "$container" >&2
    fail "no answer on $1" >&2
  fi
}

test_start() {
  mkdir -m 755 "$work/tls"
  openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -noenc -days 2 -subj "/CN=TEST" \
    -addext "subjectAltName=DNS:localhost" -keyout "$work/tls/server.key" -out "$work/tls/server.crt" 2>/dev/null
  # Only for this test: the user of the image is not the user of this machine.
  chmod 644 "$work/tls/server.key" "$work/tls/server.crt"

  start 9000 --env DOCVAULT_TLS_CERTIFICATE=/tls/server.crt --env DOCVAULT_TLS_KEY=/tls/server.key \
    --env DOCVAULT_BRAND_NAME=TEST-app vault-service:local
  same "vault-service answers on its health path" UP "$(load /q/health/live | jq -r .status)"
  same "vault-service writes the commit into its first line" "$(git rev-parse HEAD | cut -c 1-12)" \
    "$(docker logs "$container" | jq -r 'select(.event == "service_started") | .commit')"
  same "vault-service runs as its user" "10010:10010" \
    "$(docker exec "$container" stat -c '%u:%g' /proc/1)"
  same "the root of vault-service is read-only" "touch: cannot touch '/TEST': Read-only file system" \
    "$(docker exec --user 0 "$container" touch /TEST 2>&1 || true)"

  cat >"$work/server.conf" <<'CONF'
server {
  listen 8443 ssl;
  ssl_certificate /tls/server.crt;
  ssl_certificate_key /tls/server.key;
  root /srv/ui;
}
CONF
  chmod 644 "$work/server.conf"
  start 8443 --volume "$work/server.conf:/etc/nginx/conf.d/test.conf:ro" web:local
  load / >"$work/index.html"
  cmp "$work/index.html" ui/dist/index.html || fail "web shows another start page"
  echo "ok   web shows the start page that was built"
  same "web runs as its user" "101:101" "$(docker exec "$container" stat -c '%u:%g' /proc/1)"
}

# The age key is only for this test. Without a network, psql and rclone can only show their version.
test_ops_tools() {
  same "ops-tools: root owns the scripts" "755 0:0 /ops/01-roles.sh 755 0:0 /ops/db-init.sh" \
    "$(in_image ops-tools stat -c '%a %u:%g %n' /ops/01-roles.sh /ops/db-init.sh | xargs)"
  same "ops-tools: with a read-only root and any user, its tools work" "PostgreSQL) 18 PostgreSQL) 18 rclone v1 TEST-text" \
    "$(docker run --rm --network none --read-only --tmpfs /tmp:size=16m,mode=1777,noexec,nosuid --cap-drop ALL \
      --security-opt no-new-privileges --user 12345:12345 ops-tools:local bash -euc '
        for tool in psql pg_dump; do $tool --version | grep -o "PostgreSQL) 18"; done
        rclone version | grep -o "^rclone v1"
        age-keygen -o /tmp/TEST-key 2>/dev/null
        echo TEST-text | age -e -i /tmp/TEST-key | age -d -i /tmp/TEST-key' 2>&1 | xargs)"
}

# Rights, owner and name of each of our files and folders
rights() { # tag of vault-service
  docker run --rm --network none --entrypoint find "vault-service:$1" /app /licenses -exec stat -c '%a %u:%g %n' {} + |
    LC_ALL=C sort -k 3
}

# COPY --link with an owner as a number works on another base. The closed folder stands for a machine
# with another umask: it must change nothing in the image.
test_new_base() {
  local jre
  jre=$(awk '$1 == "temurin-jre" { print $3 }' deploy/images.lock)
  chmod 700 vault-service/build/quarkus-app/lib/main
  if ! ci/build.sh images vault-service --set "vault-service.contexts.base-jre=docker-image://$jre" \
    --set vault-service.tags=vault-service:test-base >"$work/log" 2>&1; then
    cat "$work/log"
    fail "no build on another base"
  fi
  rights local >"$work/rights"
  grep -q '^755 0:0 /app/lib/main$' "$work/rights" || fail "the list of the rights has no libraries"
  same "every file belongs to root, and only root can write" "" "$(grep -vE '^(755|644) 0:0 ' "$work/rights" || true)"
  same "another base and a closed folder change no owner and no right" "$(<"$work/rights")" "$(rights test-base)"
}

# An image has no network while it is built, so it can load nothing from Maven Central or elsewhere.
# Bake reads only files of this folder, so the planted Dockerfile is in build/.
test_no_network() {
  local network code planted=build/TEST.Dockerfile
  sed 's|^ARG COMMIT|RUN wget -q -O /dev/null https://repo1.maven.org/maven2/\n&|' \
    deploy/images/java.Dockerfile >"$planted"
  for network in none default; do
    code=0
    ci/build.sh images vault-service --set "vault-service.dockerfile=$planted" \
      --set "vault-service.network=$network" --set vault-service.tags=vault-service:test-network \
      >"$work/$network.log" 2>&1 || code=$?
  done
  rm "$planted"
  if [[ $code -ne 0 ]] && grep -q "bad address" "$work/default.log"; then
    fail "the planted download finds no server, also with a network"
  fi
  if ! grep -q "bad address" "$work/none.log"; then
    cat "$work/none.log"
    fail "an image can load a file while it is built"
  fi
  echo "ok   an image can load no file while it is built, and with a network it could"
}

seconds_for() { # word for bake...
  local start=$EPOCHREALTIME
  ci/build.sh images "$@" >"$work/log" 2>&1 || {
    cat "$work/log"
    fail "bake $*"
  }
  echo "$(((${EPOCHREALTIME/./} - ${start/./}) / 100000))" | sed -E 's/(.)$/.\1/; s/^\./0./'
}

# Only shown. A slow machine is no fault of the image.
show_times() {
  echo "time vault-service, with the package update of its base: $(seconds_for --set vault-service.no-cache=true vault-service) s"
  echo "time vault-service on a finished base: $(seconds_for --set '*.no-cache=false' --set vault-service.no-cache=true vault-service) s"
}

test_context
test_settings
test_files
test_content
test_start
test_ops_tools
test_new_base
test_no_network
show_times

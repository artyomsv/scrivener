#!/usr/bin/env bash
# Tests the images that ci/build.sh built from the commit HEAD: what goes into the build, the
# rights of the files, and that vault-service, its command migrate, the tools of ops-tools and docproc start
# with a read-only root. vault-service gets a database, because its start checks want one (part 09,
# section 13). It runs with the common block of deploy/local/compose.yml, and without one of these walls
# it does not start (T-OPS-01). ci/test-web.sh starts web, and ci/image-rules.sh has the rules of each
# image. Needs Docker with buildx and Compose, curl, jq and openssl. The machine needs swap.
set -euo pipefail
cd "$(dirname "$0")/.."

work=$(mktemp -d)
containers=()
networks=()
clean_up() {
  if [[ ${#containers[@]} -gt 0 ]]; then docker rm --force --volumes "${containers[@]}" >/dev/null 2>&1 || true; fi
  if [[ ${#networks[@]} -gt 0 ]]; then docker network rm "${networks[@]}" >/dev/null 2>&1 || true; fi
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
  local app=vault-service/build/quarkus-app theme=deploy/keycloak/theme/docvault/login file folder=$work/context
  local good=(LICENSE NOTICE deploy/images/java.options deploy/images/docproc-root.py "build/licences/Maven~TEST~1.txt"
    ui/dist/index.html ui/dist/assets/TEST.js "$app/app/TEST.jar" "$app/lib/boot/TEST.jar"
    "$app/lib/main/TEST.jar" "$app/quarkus-run.jar" "$app/quarkus/TEST.jar" "$app/quarkus/quarkus-application.dat"
    deploy/keycloak/realm-docvault.json deploy/keycloak/refused-passwords.txt deploy/keycloak/start.sh
    "$theme/TEST.ftl" "$theme/theme.properties" "$theme/messages/TEST.properties" "$theme/resources/css/TEST.css"
    "$theme/resources/fonts/archivo.txt" "$theme/resources/fonts/TEST.woff2" "$theme/resources/img/TEST.svg"
    docproc/docproc/TEST.py docproc/docproc/TEST/TEST.py docproc/requirements.txt ci/licences/texts/Apache-2.0.txt
    job-contract/src/main/resources/contract/v1/TEST.schema.json
    deploy/ops/TEST.sh deploy/ops/TEST.sql deploy/postgres/TEST.sh deploy/postgres/pg_hba.conf web/nginx.conf web/start.sh)
  local private=(.env TEST-private.txt docs/TEST.md deploy/images/TEST-private.txt
    deploy/keycloak/TEST-private.json "$theme/TEST-private.txt" "$theme/resources/fonts/TEST-private.txt" deploy/local/secrets/TEST-key deploy/ops/TEST-private.txt
    docproc/.env docproc/docproc/TEST.pdf docproc/tests/TEST.py docproc/dev/requirements.txt ci/licences/known
    job-contract/src/main/resources/contract/v1/TEST.json
    deploy/postgres/TEST-private.txt ui/.env ui/TEST.pdf vault-service/.env vault-service/build/TEST-private "$app/.env" "$app/TEST-private.txt" "$app/app/.env"
    "$app/lib/main/TEST-key.pem" "$app/quarkus/TEST-private.txt" build/licences/TEST-key.pem build/state/ui
    web/TEST-private.txt)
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

test_platform() {
  local name
  for name in vault-service web ops-tools docproc; do
    same "$name: linux/amd64" linux/amd64 "$(docker image inspect -f '{{.Os}}/{{.Architecture}}' "$name:local")"
  done
}

in_image() { # image, program, word...
  local image=$1 program=$2
  shift 2
  docker run --rm --network none --entrypoint "$program" "$image:local" "$@" 2>&1 || true
}

# The hash and the name of each file below the folder "."
hashes='find . -type f -exec sha256sum {} + | LC_ALL=C sort -k 2'

# The user of the image must open each folder and read each file. The list of the libraries is no part of the
# image, and java.options does not come from Gradle.
test_content() {
  same "vault-service: its user can read each file that Gradle made" \
    "$(cd vault-service/build/quarkus-app && bash -c "$hashes" | grep -v ' \./quarkus-app-dependencies\.txt$')" \
    "$(in_image vault-service sh -c "cd /app && $hashes" | grep -v ' \./java\.options$')"
  same "web: its user can read each file that npm made" "$(cd ui/dist && bash -c "$hashes")" \
    "$(in_image web sh -c "cd /srv/ui && $hashes")"
}

test_files() {
  same "vault-service: the files belong to root" $'755 0:0\n755 0:0\n644 0:0\n644 0:0' \
    "$(in_image vault-service stat -c '%a %u:%g' /app /app/lib /app/quarkus-run.jar /licenses/LICENSE)"
  same "web: the files belong to root" $'755 0:0\n644 0:0\n755 0:0\n644 0:0\n644 0:0' \
    "$(in_image web stat -c '%a %u:%g' /srv/ui /srv/ui/index.html /app/start.sh /app/nginx.conf /licenses/LICENSE)"
  same "vault-service: the process cannot change a file" "touch: cannot touch '/app/quarkus-run.jar': Permission denied" \
    "$(in_image vault-service touch /app/quarkus-run.jar)"
  same "web: nginx is the one of deploy/images.lock" \
    "nginx version: nginx/$(awk '$1 == "nginx" { sub(/-.*/, "", $2); print $2 }' deploy/images.lock)" "$(in_image web nginx -v)"
  same "web: the foreign server block is gone" "" "$(in_image web ls /etc/nginx/conf.d)"
  [[ $(in_image vault-service ls /licenses/libraries) == *Maven~io.quarkus* ]] || fail "no licence of a Java library"
  [[ $(in_image web ls /licenses/libraries) == *npm~react~* ]] || fail "no licence of an npm library"
  echo "ok   the licences of the libraries are in the images"
}

# The walls of vault-service in deploy/local/compose.yml as words for docker run. The user stays the one of
# the image. Compose wants each name of .env. Sets "walls".
read_walls() {
  sed -n 's/=.*/=1/p' deploy/local/.env.example >"$work/env"
  docker compose --file deploy/local/compose.yml --env-file "$work/env" config --format json >"$work/compose.json"
  jq --raw-output '.services["vault-service"]
    | (if .read_only then "--read-only" else empty end),
      (.tmpfs[] | "--tmpfs=\(.)"),
      (.cap_drop[] | "--cap-drop=\(.)"),
      (.security_opt[] | "--security-opt=\(.)"),
      (.ulimits | to_entries[] | "--ulimit=\(.key)=\(.value | if type == "object" then "\(.soft):\(.hard)" else . end)"),
      "--memory=\(.mem_limit)",
      "--memory-swap=\(.memswap_limit)"' \
    "$work/compose.json" >"$work/walls"
  mapfile -t walls <"$work/walls"
  same "vault-service has all walls in Compose" \
    "--read-only --tmpfs=/tmp --cap-drop=ALL --security-opt=no-new-privileges:true --ulimit=core=1 --memory=4294967296 --memory-swap=4294967296" \
    "$(sed 's/^\(--tmpfs=[^:]*\):.*/\1/; s/=1:1$/=1/' "$work/walls" | xargs)"
}

start() { # container port, word for docker run... Sets "container" and "address"
  local port=$1
  shift
  container=$(docker run --detach "${walls[@]}" --volume "$work/tls:/tls:ro" --publish "127.0.0.1::$port" "$@")
  containers+=("$container")
  address=https://localhost:$(docker port "$container" "$port/tcp" | sed 's/.*://')
}

load() { # path
  if ! curl --silent --show-error --fail --cacert "$work/tls/server.crt" --retry 90 --retry-delay 1 \
    --retry-all-errors --max-time 5 "$address$1"; then
    docker logs "$container" >&2
    fail "no answer on $1" >&2
  fi
}

# PostgreSQL with TLS and the roles of deploy/postgres. Its name is not "localhost", because the
# original image asks for no password there. Sets "network".
start_database() {
  local role image database try
  image=$(awk '$1 == "postgres" { print $3 }' deploy/images.lock)
  mkdir -m 755 "$work/secrets"
  for role in superuser migrate app worker logclean backup; do
    echo "TEST-$(openssl rand -hex 32)" >"$work/secrets/db_$role"
  done
  echo "TEST-$(openssl rand -hex 32)" >"$work/secrets/oidc_web"
  echo "TEST-$(openssl rand -hex 32)" >"$work/secrets/oidc_accounts"
  echo "TEST-$(openssl rand -hex 32)" >"$work/secrets/s3_app"
  chmod 644 "$work/secrets/"*
  network=$(docker network create "test-images-$$")
  networks+=("$network")
  database=$(docker run --detach --network "$network" --network-alias test-database \
    --volume "$work/tls:/tls:ro" --volume "$work/secrets:/run/secrets:ro" --volume "$PWD/deploy/postgres:/roles:ro" \
    --env POSTGRES_DB=docvault --env POSTGRES_PASSWORD_FILE=/run/secrets/db_superuser \
    --entrypoint bash "$image" -euc '
      install -o postgres -m 600 /tls/server.key /server.key
      exec docker-entrypoint.sh postgres -c ssl=on -c ssl_cert_file=/tls/server.crt -c ssl_key_file=/server.key')
  containers+=("$database")
  for ((try = 0; try < 60; try++)); do
    if docker exec "$database" pg_isready --quiet --host test-database; then break; fi
    sleep 1
  done
  # shellcheck disable=SC2016 # The shell in the container reads the password.
  if ! docker exec --env PGHOST=test-database --env PGUSER=postgres --env PGDATABASE=docvault \
    --env PGSSLMODE=verify-full --env PGSSLROOTCERT=/tls/server.crt "$database" \
    bash -euc 'PGPASSWORD=$(cat /run/secrets/db_superuser) exec bash /roles/01-roles.sh' >"$work/log" 2>&1; then
    cat "$work/log"
    docker logs "$database"
    fail "the database has no roles"
  fi
}

# The words of docker run for one group of docvault.db. The container gets no other password. Sets "login".
login_of() { # role
  local group=DOCVAULT_DB_${1^^}
  login=(--env "${group}_URL=jdbc:postgresql://test-database:5432/docvault" --env "${group}_CA=/tls/server.crt"
    --env "${group}_PASSWORD_FILE=/run/secrets/db_$1" --volume "$work/secrets/db_$1:/run/secrets/db_$1:ro")
}

test_migrate() {
  login_of migrate
  if ! docker run --rm --read-only --tmpfs /tmp:size=64m,mode=1777,noexec,nosuid --cap-drop ALL \
    --security-opt no-new-privileges --network "$network" --volume "$work/tls/server.crt:/tls/server.crt:ro" \
    "${login[@]}" vault-service:local migrate >"$work/log" 2>&1; then
    cat "$work/log"
    fail "vault-service cannot migrate an empty database"
  fi
  echo "ok   vault-service migrates an empty database"
}

# The code with which vault-service refuses to start. Nothing when it starts: then it is stopped.
refusal_with() { # word for docker run...
  timeout 180 docker run --rm "$@" --volume "$work/tls:/tls:ro" "${service[@]}" >"$work/refusal" 2>&1 || true
  jq --raw-input --raw-output 'fromjson? | objects | select(.event == "start_refused") | .failureCode' \
    "$work/refusal" >"$work/code"
  [[ -s $work/code ]] || tail -n 20 "$work/refusal" >&2
  cat "$work/code"
}

without() { # start of a word. The walls without the words that begin with it, in "rest"
  local word
  rest=()
  for word in "${walls[@]}"; do [[ $word == "$1"* ]] || rest+=("$word"); done
  [[ ${#rest[@]} -lt ${#walls[@]} ]] || fail "there is no wall $1"
}

# One wall is missing in each start. test_start shows the good case with the same words.
test_walls() {
  local -a rest
  echo "this machine: core pattern '$(</proc/sys/kernel/core_pattern)', $(grep SwapTotal /proc/meminfo | tr -s ' ')"
  without --read-only
  same "a writable root stops the start" disk_writable "$(refusal_with "${rest[@]}")"
  # That profile names the pack for tests. The words of test_start name the one of the image instead.
  same "the profile for tests changes nothing" disk_writable "$(refusal_with "${rest[@]}" --env QUARKUS_PROFILE=test)"
  without --tmpfs
  same "a /tmp on the disk stops the start" disk_writable "$(refusal_with "${rest[@]}" --volume /tmp)"
  without --ulimit
  same "a core dump limit above 1 stops the start" core_dump_active "$(refusal_with "${rest[@]}" --ulimit core=-1)"
  if [[ $(</proc/sys/kernel/core_pattern) == '|'* ]]; then
    same "the limit 0 is refused, because a program of this machine gets the dumps" core_dump_active \
      "$(refusal_with "${rest[@]}" --ulimit core=0)"
  fi
  if grep -qE '^SwapTotal: +0 kB$' /proc/meminfo; then fail "this machine has no swap, so the next fault cannot be planted"; fi
  without --memory
  same "a start without a limit for swap is refused" swap_active "$(refusal_with "${rest[@]}")"
  same "a start with a part of the swap is refused" swap_active "$(refusal_with "${rest[@]}" --memory=1g --memory-swap=2g)"
}

test_start() {
  local -a login app service
  read_walls
  mkdir -m 755 "$work/tls"
  openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -noenc -days 2 -subj "/CN=TEST" \
    -addext "subjectAltName=DNS:localhost,DNS:test-database" -keyout "$work/tls/server.key" -out "$work/tls/server.crt" 2>/dev/null
  # The commands of part 09, section 12.2, for the corpus key.
  openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out "$work/tls/private.pem"
  openssl pkey -in "$work/tls/private.pem" -pubout -out "$work/tls/public.pem"
  cat "$work/tls/private.pem" "$work/tls/public.pem" >"$work/tls/corpus.key"
  # Only for this test: the user of the image is not the user of this machine.
  chmod 644 "$work/tls/server.key" "$work/tls/server.crt" "$work/tls/corpus.key"

  start_database
  test_migrate
  login_of app
  app=("${login[@]}")
  login_of worker
  # There is no login and no storage here, and the service starts without them.
  service=(--network "$network" "${app[@]}" "${login[@]}" --env DOCVAULT_TLS_CERTIFICATE=/tls/server.crt
    --env DOCVAULT_TLS_KEY=/tls/server.key --env DOCVAULT_CORPUS_SIGNING_KEY=/tls/corpus.key
    --env DOCVAULT_BRAND_NAME=TEST-app
    --env DOCVAULT_LOGIN_URL=https://localhost:1/realms/TEST-realm --env DOCVAULT_LOGIN_CA=/tls/server.crt
    --env DOCVAULT_LOGIN_SECRET_FILE=/run/secrets/oidc_web --volume "$work/secrets/oidc_web:/run/secrets/oidc_web:ro"
    --env DOCVAULT_ACCOUNTS_SECRET_FILE=/run/secrets/oidc_accounts
    --volume "$work/secrets/oidc_accounts:/run/secrets/oidc_accounts:ro"
    --env DOCVAULT_STORAGE_ENDPOINT=https://localhost:1 --env DOCVAULT_STORAGE_REGION=us-east-1
    --env DOCVAULT_STORAGE_CA=/tls/server.crt --env DOCVAULT_STORAGE_KEY_ID=TEST-app
    --env DOCVAULT_STORAGE_SECRET_FILE=/run/secrets/s3_app --volume "$work/secrets/s3_app:/run/secrets/s3_app:ro"
    --env DOCVAULT_STORAGE_BUCKETS_VAULT=vault --env DOCVAULT_STORAGE_BUCKETS_CONTROL=control
    --env DOCVAULT_PUBLIC_ORIGIN=https://localhost:8443 --env QUARKUS_HTTP_PROXY_TRUSTED_PROXIES=127.0.0.1
    --env DOCVAULT_PACKS_ENABLED=ch-zh-tax vault-service:local)
  start 9000 "${service[@]}"
  same "vault-service answers on its health path" UP "$(load /q/health/live | jq -r .status)"
  same "vault-service writes the commit into its first line" "$(git rev-parse HEAD | cut -c 1-12)" \
    "$(docker logs "$container" | jq --raw-input --raw-output 'fromjson? | objects | select(.event == "service_started") | .commit')"
  same "vault-service runs with the options of its file" \
    "java $(paste -sd ' ' deploy/images/java.options) -jar /app/quarkus-run.jar" \
    "$(docker exec "$container" cat /proc/1/cmdline | tr '\0' ' ' | sed 's/ $//')"
  same "vault-service runs as its user" "10010:10010" \
    "$(docker exec "$container" stat -c '%u:%g' /proc/1)"
  same "the root of vault-service is read-only" "touch: cannot touch '/TEST': Read-only file system" \
    "$(docker exec --user 0 "$container" touch /TEST 2>&1 || true)"
  test_walls

  # Without the address of a database it says what is missing and ends.
  same "the command migrate names the missing address" "migrate_failed migrate_url_not_valid" \
    "$({ docker run --rm --network none --read-only --tmpfs /tmp:size=64m,mode=1777,noexec,nosuid \
      --cap-drop ALL --security-opt no-new-privileges vault-service:local migrate || true; } |
      jq -r '"\(.event) \(.failureCode)"')"
}

# The age key is only for this test. Without a network, psql and rclone can only show their version.
test_ops_tools() {
  same "ops-tools: root owns the scripts" "755 0:0 /ops/01-roles.sh 755 0:0 /ops/backup.sh 755 0:0 /ops/backup-keep.sh 755 0:0 /ops/backup-stop.sh 755 0:0 /ops/db-init.sh 755 0:0 /ops/dump-stream.sh 755 0:0 /ops/log-clean.sh 644 0:0 /ops/after-restore.sql 644 0:0 /ops/permit-old-methods.sql 644 0:0 /ops/realm-docvault.json" \
    "$(in_image ops-tools stat -c '%a %u:%g %n' /ops/01-roles.sh /ops/backup.sh /ops/backup-keep.sh /ops/backup-stop.sh /ops/db-init.sh /ops/dump-stream.sh /ops/log-clean.sh /ops/after-restore.sql /ops/permit-old-methods.sql /ops/realm-docvault.json | xargs)"
  same "ops-tools: with a read-only root and any user, its tools work" "PostgreSQL) 18 PostgreSQL) 18 rclone v1 TEST-text" \
    "$(docker run --rm --network none --read-only --tmpfs /tmp:size=16m,mode=1777,noexec,nosuid --cap-drop ALL \
      --security-opt no-new-privileges --user 12345:12345 ops-tools:local bash -euc '
        for tool in psql pg_dump; do $tool --version | grep -o "PostgreSQL) 18"; done
        rclone version | grep -o "^rclone v1"
        age-keygen -o /tmp/TEST-key 2>/dev/null
        echo TEST-text | age -e -i /tmp/TEST-key | age -d -i /tmp/TEST-key' 2>&1 | xargs)"
}

# Where the text of the file is after the end of a container: the log, the files or the settings. The export has
# the image and the writable layer, but no folder in memory. A place that cannot be read is never clean.
traces() { # container
  local place
  for place in logs export inspect; do
    docker "$place" "$1" >"$work/trace" 2>&1 || echo "$place failed"
    if grep -aq 'CANARY-text' "$work/trace"; then echo "$place"; fi
  done
  rm "$work/trace"
}

# The words of part 04, section 15.2 for the work container, without the read-only root. The settings of the
# runner have their own tests. Sets "container" and "ended", the exit code.
run_docproc() { # certificate, word for docker run...
  local certificate=$1 name="docproc-$RANDOM"
  shift
  container=$(docker run --detach --name "$name" --network "$job_network" --cap-drop ALL \
    --security-opt no-new-privileges --ulimit core=1 --memory 1g --memory-swap 1g --pids-limit 512 \
    --tmpfs /work:size=64m,mode=0700,uid=10001,gid=10001,noexec,nosuid,nodev \
    --tmpfs /tmp:size=16m,mode=1777,noexec,nosuid,nodev \
    --env DOCVAULT_GATEWAY_URL=https://gateway:8443 --env "DOCVAULT_GATEWAY_CERT=$(<"$certificate")" "$@" docproc:local)
  containers+=("$container")
  ended=$(timeout 120 docker wait "$container") || fail "docproc does not end"
}

# A set for the virus scan with one rule, for the marker. Nobody signed it, so the shipped list refuses it.
# The other list permits it. Both are only for this test.
make_signatures() {
  mkdir -m 755 "$work/signatures" "$work/signatures/set.TEST"
  ln -s set.TEST "$work/signatures/current"
  # shellcheck disable=SC2016 # "$" is a part of the marker.
  python3 -c 'import sys, time
word = b"X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-" + b"ANTIVIRUS-TEST-FILE!$H+H*"
folder = sys.argv[1]
open(folder + "/TEST.ndb", "w").write("TEST.Marker:0:*:" + word.hex() + "\n")
open(folder + "/TEST.date", "w").write(("ClamAV-VDB:TEST:1:1:90:TEST:TEST:TEST:" + str(int(time.time()))).ljust(512))' "$work/signatures/set.TEST"
  printf '%s\n' 'NAMES = ("TEST.ndb", "TEST.date")' 'DATED = "TEST.date"' 'OPTIONS = ()' >"$work/signature_set.py"
  chmod 644 "$work/signature_set.py" "$work/signatures/set.TEST/"*
}

# The fake gateway of docproc/tests, with the Python of the image. Sets "gateway".
start_job_gateway() { # word of tests/image_gateway.py...
  local samples=job-contract/src/test/resources/samples try
  if [[ -n ${gateway:-} ]]; then docker rm --force "$gateway" >/dev/null; fi
  gateway=$(docker run --detach --network "$job_network" --network-alias gateway --entrypoint python \
    --env PYTHONPATH=/test:/app --volume "$PWD/docproc/tests:/test/tests:ro" --volume "$PWD/$samples:/$samples:ro" \
    --volume "$work/unit:/unit:ro" docproc:local -m tests.image_gateway /unit "$@")
  containers+=("$gateway")
  for ((try = 0; try < 60; try++)); do
    if docker logs "$gateway" 2>&1 | grep -c '^listening$' >/dev/null; then return; fi
    sleep 0.5
  done
  docker logs "$gateway"
  fail "the gateway for docproc does not listen"
}

test_docproc() {
  local name gateway="" ended job_network files='find . -name "*.py" -exec sha256sum {} + | LC_ALL=C sort -k 2'
  # The image has only Python. So Python looks at the files.
  local hashes='
import hashlib, pathlib
for file in sorted(pathlib.Path(".").rglob("*.py"), key=lambda one: "./" + str(one)):
    print(hashlib.sha256(file.read_bytes()).hexdigest() + "  ./" + str(file))'
  local rights='
import os, sys
for name in sys.argv[1:]:
    one = os.stat(name)
    print(f"{one.st_mode & 0o7777:o} {one.st_uid}:{one.st_gid}")'
  local installer='
import glob
print(*glob.glob("/usr/local/bin/pip*"), *glob.glob("/usr/local/lib/python3*/site-packages/pip*"))'
  local starts='
import os, pathlib, sysconfig
print([name for name in os.listdir("/opt/venv/bin") if not name.startswith("python")],
      [file.parent.name for file in pathlib.Path(sysconfig.get_path("purelib")).rglob("__main__.py")])'
  local licences='
import os, pathlib, re, sysconfig
folders = sorted(pathlib.Path(sysconfig.get_path("purelib")).glob("*.dist-info"))
print(len(folders), "packages")
for folder in folders:
    names = [str(file.relative_to(folder)) for file in folder.rglob("*") if file.is_file()]
    if not any(re.search("(^|/)(licenses/|(licen[cs]e|copying)[^/]*$)", name, re.I) for name in names):
        print(folder.name.split("-")[0])
print(*sorted(os.listdir("/licenses/libraries")), sep="\n")'
  local job=$'listening\nPOST /job/v1/key\nGET /job/v1/inputs/1\nPOST /job/v1/result\ninternal_error'
  same "docproc: its user can read each file of the program" "$(cd docproc/docproc && bash -c "$files")" \
    "$(docker run --rm --network none --workdir /app/docproc --entrypoint python docproc:local -c "$hashes")"
  same "docproc: the files belong to root" $'755 0:0\n644 0:0\n644 0:0\n644 0:0' \
    "$(in_image docproc python -c "$rights" /app/docproc /app/docproc/crypto.py /app/contract/v1/packet.schema.json /licenses/LICENSE)"
  same "docproc: Python is the one of deploy/images.lock" \
    "Python $(awk '$1 == "python" { sub(/-.*/, "", $2); print $2 }' deploy/images.lock)" "$(in_image docproc python --version)"
  same "docproc: Python is the one of ci/tools.lock" \
    "Python $(sed -nE 's/^python .*cpython-([0-9.]+)%2B.*/\1/p' ci/tools.lock)" "$(in_image docproc python --version)"
  same "docproc: no package has a start program" "[] []" "$(in_image docproc python -c "$starts")"
  same "planted fault: a start program is found" "['TEST-start'] ['PIL']" \
    "$(docker run --rm --network none --volume /dev/null:/opt/venv/bin/TEST-start:ro \
      --volume /dev/null:/opt/venv/lib/python3.13/site-packages/PIL/__main__.py:ro --entrypoint python docproc:local -c "$starts" 2>&1 || true)"
  same "docproc: nobody can install a package" "/opt/venv/bin/python: No module named pip" "$(in_image docproc python -m pip)"
  same "docproc: no installer of the base is left" "" "$(in_image docproc python -c "$installer")"
  # Pillow can be built with these two. The first is under the GPL and the second under the LGPL.
  same "docproc: Pillow has no part under the GPL" "False False True" \
    "$(in_image docproc python -c "from PIL import features; print(*map(features.check, ('libimagequant', 'fribidi', 'libjpeg_turbo')))")"
  # An engine for scripts would be a word in this list.
  same "docproc: PDFium starts and runs no script" "()" \
    "$(in_image docproc python -c "import pypdfium2; print(pypdfium2.PDFIUM_INFO.flags)")"
  # Without this locale in the image, the answer has a warning and another name.
  same "docproc: the locale is German" $'de_DE.UTF-8\nUTF-8' "$(in_image docproc python -c 'import locale, os
print(os.environ["LANG"], locale.setlocale(locale.LC_ALL, "") and locale.nl_langinfo(locale.CODESET), sep="\n")')"
  # It trusts only the certificate of its gateway (part 04, section 9.2).
  same "docproc: no public certificate is in the image" 0 \
    "$(in_image docproc python -c 'import ssl; print(len(ssl.create_default_context().get_ca_certs()))')"
  # The packages without a licence text in their folder. "docproc.Dockerfile" adds the text of each.
  same "docproc: each package has its licence text" $'11 packages\nbazel_runfiles\nPyPI~bazel-runfiles.txt' \
    "$(in_image docproc python -c "$licences")"

  # With another list, a file could switch a signature off. The tests have such a list.
  same "docproc: the shipped list permits only the three official files" \
    "('main.cvd', 'daily.cvd', 'bytecode.cvd') daily.cvd ('--fail-if-cvd-older-than=7', '--official-db-only=yes')" \
    "$(in_image docproc python -c 'from docproc.signature_set import *; print(NAMES, DATED, OPTIONS)')"

  same "docproc: the worker of the pictures draws a page" '["image/png", 1414, 2000, 0]' \
    "$(docker run --rm --network none --read-only --cap-drop ALL --security-opt no-new-privileges --memory 1g --memory-swap 1g \
      --volume "$PWD/testdata/made:/files:ro" --entrypoint python docproc:local -c "import json, subprocess, sys
words = ['/files/TEST-letter.pdf', '1', '-1', '100000000', '2000', str(2**31)]
done = subprocess.run([sys.executable, '-m', 'docproc.image_worker', *words], capture_output=True, check=True)
found = json.loads(done.stdout.splitlines()[1])
print(json.dumps([found['type'], found['width'], found['height'], found['turned']]))" 2>&1 || true)"
  # The worker that parses is a process of its own, so it must also start in the image.
  same "docproc: the pdf worker reads a file" '["application/pdf", 2, [true, true]]' \
    "$(docker run --rm --network none --read-only --cap-drop ALL --security-opt no-new-privileges --memory 1g --memory-swap 1g \
      --volume "$PWD/testdata/made:/files:ro" --entrypoint python docproc:local -c "import json; from pathlib import Path
from docproc.scan import look_at
found = look_at(Path('/files/TEST-letter.pdf'), 200, 100_000_000)
print(json.dumps([found['mediaType'], found['pageCount'], [page['textLayer'] for page in found['pages']]]))" 2>&1 || true)"

  job_network=$(docker network create --internal "test-docproc-$$")
  networks+=("$job_network")
  mkdir -m 755 "$work/unit"
  for name in unit other; do
    openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -noenc -days 2 -subj "/CN=gateway" \
      -addext "subjectAltName=DNS:gateway" -keyout "$work/unit/$name.key" -out "$work/unit/$name.crt" 2>/dev/null
  done
  chmod 644 "$work/unit/"*

  # With a root that it could change, so an attempt to write shows itself.
  start_job_gateway
  run_docproc "$work/unit/unit.crt"
  same "docproc gets its packet and its file, and without signatures the job ends with its code" "0 $job" "$ended $(docker logs "$gateway" 2>&1)"
  same "docproc prints nothing" "" "$(docker logs "$container" 2>&1)"
  same "docproc writes nothing outside of its memory folders" "" "$(docker diff "$container")"
  start_job_gateway
  run_docproc "$work/unit/unit.crt" --read-only
  same "docproc works with a read-only root" "0 $job" "$ended $(docker logs "$gateway" 2>&1)"

  # The file is only a text. So after the virus scan comes the check of its type.
  make_signatures
  start_job_gateway
  run_docproc "$work/unit/unit.crt" --read-only --volume "$work/signatures:/signatures:ro" \
    --volume "$work/signature_set.py:/app/docproc/signature_set.py:ro"
  same "docproc scans its file, and then looks at its type" "0 ${job/internal_error/file_type_refused}" "$ended $(docker logs "$gateway" 2>&1)"
  same "clamscan prints nothing into the log" "" "$(docker logs "$container" 2>&1)"
  start_job_gateway
  run_docproc "$work/unit/unit.crt" --read-only --volume "$work/signatures:/signatures:ro"
  same "docproc with its shipped list refuses signatures of another name" "0 $job" "$ended $(docker logs "$gateway" 2>&1)"

  # The part of T-CAN-02 for a page that needs no engine.
  start_job_gateway page
  run_docproc "$work/unit/unit.crt" --volume "$PWD/docproc/tests/page_program.py:/app/docproc/__main__.py:ro"
  same "docproc reads a page and sends its text and its picture only locked" \
    $'0 listening\nPOST /job/v1/key\nGET /job/v1/inputs/1\nPUT /job/v1/outputs/1\nPUT /job/v1/outputs/2\nPOST /job/v1/result\nok' \
    "$ended $(docker logs "$gateway" 2>&1)"
  same "no text of the page is in the log, the layer or the settings" "" "$(traces "$container")"
  same "docproc prints nothing for a page, and writes no file, also no picture" " " \
    "$(docker logs "$container" 2>&1) $(docker diff "$container" 2>&1)"
  same "docproc has no volume of its own" "[]" "$(docker inspect --format '{{json .Mounts}}' "$container" | jq -c '[.[] | select(.Type == "volume")]')"

  start_job_gateway
  run_docproc "$work/unit/other.crt" --read-only
  same "docproc sends nothing to the gateway of another unit" "1 listening" "$ended $(docker logs "$gateway" 2>&1)"
  same "docproc also prints nothing then" "" "$(docker logs "$container" 2>&1)"

  container=$(docker run --detach --network none --user 0 --entrypoint python docproc:local \
    -c 'print("TEST"); open("/TEST", "w").close()')
  containers+=("$container")
  docker wait "$container" >/dev/null
  same "a planted text and a planted file are found" "TEST A /TEST" "$(docker logs "$container") $(docker diff "$container")"
  container=$(docker run --detach --network none --user 0 --env TEST=CANARY-text --entrypoint python docproc:local \
    -c 'print("CANARY-text"); print("CANARY-text", file=open("/TEST", "w"))')
  containers+=("$container")
  docker wait "$container" >/dev/null
  same "planted fault: the text is found at each place" $'logs\nexport\ninspect' "$(traces "$container")"
  same "planted fault: a search that fails is not clean" $'logs failed\nexport failed\ninspect failed' "$(traces TEST-none)"
}

# Rights, owner and name of each of our files and folders
rights() { # tag of vault-service
  docker run --rm --network none --entrypoint find "vault-service:$1" /app /licenses -exec stat -c '%a %u:%g %n' {} + |
    LC_ALL=C sort -k 3
}

java_of() { # file with the rows of deploy/images.lock
  awk '$1 == "temurin-jre" { sub(/-.*/, "", $2); sub(/_/, "+", $2); print $2 }' "$1"
}

# The scan for known faults takes the version of Java from this row.
test_java() {
  local real
  real=$(in_image vault-service java --version | sed -nE 's/.*Temurin-([0-9.]+\+[0-9]+).*/\1/p' | sort -u)
  same "vault-service: Java is the one of deploy/images.lock" "$(java_of deploy/images.lock)" "$real"
  sed -E 's/^temurin-jre [0-9.]+/temurin-jre 25.0.4.1/' deploy/images.lock >"$work/planted.lock"
  same "planted fault: an old version in the row is read" "25.0.4.1+2" "$(java_of "$work/planted.lock")"
  [[ $(java_of "$work/planted.lock") != "$real" ]] || fail "a wrong version of Java looks right"
}

# The private keys below two public roots were stolen in October 2026 (CVE-2026-114820). The database of the
# scanner cannot say if our Java still trusts them, because Temurin has its own list. So this looks.
test_public_roots() {
  local roots bad='CN="?(emSign ECC Root CA - G3|AAA Certificate Services)'
  same "the search finds both roots when they are there" 2 \
    "$(grep -cE "$bad" <<<$'CN=emSign ECC Root CA - G3, OU=TEST\nCN=TEST, OU=TEST\nCN=AAA Certificate Services, O=TEST')"
  roots=$(in_image vault-service keytool -list -v -cacerts -storepass changeit | sed -n 's/^Owner: //p')
  [[ $(wc -l <<<"$roots") -gt 50 ]] || fail "cannot read the public roots of Java"
  same "Java does not trust the two roots of the stolen keys" "" \
    "$(grep -E "$bad" <<<"$roots" || true)"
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

# Only shown, for a person who reads what is in the image. The large folders are one line with their number.
show_docproc_files() {
  local container
  container=$(docker create --network none docproc:local)
  containers+=("$container")
  docker export "$container" | tar -t | grep -v '/$' |
    sed -E 's,^(usr/local/lib/python3[^/]*|opt/venv/lib/[^/]+/site-packages/[^/]+|usr/share/common-licenses|usr/lib/locale/[^/]+)/.*,\1/ (files),' |
    LC_ALL=C sort | uniq -c | sed 's/^/file docproc: /'
}

# Only shown, so a person sees a jump. The start is the time until the program ends, because it has no gateway.
show_docproc() {
  local start try
  echo "size docproc: $(docker image inspect -f '{{.Size}}' docproc:local) bytes, compressed $(docker save docproc:local | gzip | wc -c)"
  for try in 1 2 3 4 5; do
    start=$EPOCHREALTIME
    docker run --rm --network none docproc:local >/dev/null 2>&1 || true
    echo "start docproc, try $try: $(((${EPOCHREALTIME/./} - ${start/./}) / 1000)) ms"
  done
  # The image has no compiled Python files, because they hold a time and make each build different.
  docker run --rm --network none --read-only --tmpfs /tmp --entrypoint python docproc:local -c '
import os, subprocess, sys, time
def seconds(more):
    began = time.monotonic()
    subprocess.run([sys.executable, "-m", "docproc"], env=os.environ | more, stderr=subprocess.DEVNULL)
    return time.monotonic() - began
kept = {"PYTHONPYCACHEPREFIX": "/tmp", "PYTHONDONTWRITEBYTECODE": ""}
seconds(kept)
for name, more in ("without", {}), ("with", kept):
    print(f"start of Python {name} compiled files: {min(seconds(more) for _ in range(5)):.2f} s")'
}

test_context
test_platform
test_files
test_content
test_start
test_ops_tools
test_docproc
test_java
test_public_roots
test_new_base
test_no_network
show_docproc_files
show_docproc
show_times

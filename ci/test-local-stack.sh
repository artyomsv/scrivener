#!/usr/bin/env bash
# Starts deploy/local/compose.yml from a copy of the committed files and looks at the running
# containers. Needs Linux with Docker, bash, git and sudo. Not as root. Then planted faults in
# compose.yml and pg_hba.conf must turn the named cases red.
# shellcheck disable=SC2016 # Texts for the shell in the container and for the templates of Docker.
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
root=$(dirname "$(dirname "$self")")
work=$(mktemp -d)
local=$work/deploy/local
export COMPOSE_PROJECT_NAME=docvault-test
export COMPOSE_FILE=$local/compose.yml:$work/networks.yml
versioning='<VersioningConfiguration xmlns="http://s3.amazonaws.com/doc/2006-03-01/"><Status>Enabled</Status></VersioningConfiguration>'
cases=0
red=0

clean_up() {
  if [[ -f $local/.env ]]; then docker compose down --volumes >/dev/null 2>&1 || true; fi
  rm -rf "$work"
}
trap clean_up EXIT

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

image() { # service
  local name=$1
  if [[ $name == s3 ]]; then name=seaweedfs; fi
  awk -v name="$name" '$1 == name { print $3 }' "$work/deploy/images.lock"
}

copy_files() {
  git -C "$root" archive HEAD deploy | tar -x -C "$work"
  if [[ -n ${FAULT:-} ]]; then
    sed -i "$FAULT" "$local/compose.yml" "$work/deploy/postgres/pg_hba.conf"
  fi
  # Compose makes only networks that a service uses. The other services come later.
  cat >"$work/networks.yml" <<YML
services:
  test-networks:
    image: $(image postgres)
    entrypoint: [sleep, "3600"]
    init: true
    networks: [edge, app, identity, data, jobs, ai-out]
    secrets: [tls_ca]
    user: "$(id -u):$(id -g)"
  test-client:
    image: $(image s3)
    entrypoint: [sleep, "3600"]
    init: true
    networks: [data]
    secrets: [tls_ca]
    user: "$(id -u):$(id -g)"
YML
}

# True if each service runs and none has a health check that is not green.
all_healthy() {
  local states
  states=$(docker compose ps --all --format '{{.State}}/{{.Health}}')
  [[ -n $states ]] && ! grep -qvxE 'running/(healthy)?' <<<"$states"
}

# "up --wait" can end with 0 when its time is over, so the states are read too.
start() { # prints yes when all services are healthy
  local seconds=90
  if [[ -n ${FAULT:-} ]]; then seconds=45; fi
  if docker compose up --detach --wait --wait-timeout "$seconds" >"$work/up" 2>&1 && all_healthy; then
    echo yes
  else
    echo no
    docker compose ps --all >&2
    docker compose logs --no-color postgres s3 2>&1 | tail -n 40 >&2
  fi
}

within() { docker compose exec -T "$@" 2>&1; } # service, command
inside() { within postgres "$@"; }

# SQL from the standard input. It goes over the network name, not over the socket.
sql() { # more words for the connection
  inside bash -c 'PGPASSWORD=$(cat /run/secrets/db_superuser) exec psql -X -q -w -At -d "$1"' psql \
    "host=postgres.localhost user=postgres dbname=postgres sslmode=verify-full sslrootcert=/run/secrets/tls_ca $*" ||
    true
}

wait_for() { # seconds, command that ends with 0 when it is there
  local end=$((SECONDS + $1))
  shift
  until "$@"; do
    if [[ $SECONDS -ge $end ]]; then return 1; fi
    sleep 0.5
  done
}

test_secrets() {
  local file=/run/secrets/db_superuser service secret
  same "a secret has the mode 600 and the user of init.sh" "600 $(id -u)" "$(stat -c '%a %u' "$local/secrets/db_superuser")"
  for service in postgres s3; do
    secret=db_superuser
    if [[ $service == s3 ]]; then secret=s3_app; fi
    same "$service: it runs as the user of init.sh" "$(id -u):$(id -g)" "$(within "$service" sh -c 'echo "$(id -u):$(id -g)"')"
    same "$service: it can read its secret" 64 "$(within "$service" cat "/run/secrets/$secret" | wc -c | tr -d ' ')"
  done
  # The answer to the question why the containers do not use the user of their image.
  same "the user of the image cannot read a secret" "cat: $file: Permission denied" \
    "$(docker compose exec -T --user postgres postgres cat "$file" 2>&1 || true)"
  same "root without rights cannot read a secret" "cat: $file: Permission denied" \
    "$(docker compose exec -T --user 0:0 postgres cat "$file" 2>&1 || true)"
}

test_container() { # service
  local id
  id=$(docker compose ps --quiet "$1")
  same "$1: the image is the one of images.lock" "$(image "$1")" "$(docker inspect -f '{{.Config.Image}}' "$id")"
  same "$1: it has a health check" healthy \
    "$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$id")"
  same "$1: it has no port on the host" "0 false" \
    "$(docker inspect -f '{{len .HostConfig.PortBindings}} {{.HostConfig.PublishAllPorts}}' "$id")"
  same "$1: the root file system is read-only" true "$(docker inspect -f '{{.HostConfig.ReadonlyRootfs}}' "$id")"
  same "$1: it has only its own volume" "${COMPOSE_PROJECT_NAME}_$1-data" \
    "$(docker inspect -f '{{range .Mounts}}{{if eq .Type "volume"}}{{.Name}} {{end}}{{end}}' "$id" | xargs)"
  same "$1: no process can get a capability" "CapBnd: 0000000000000000" "$(within "$1" grep CapBnd /proc/1/status | tr -s '\t ' ' ')"
  same "$1: no process can get new rights" "NoNewPrivs: 1" "$(within "$1" grep NoNewPrivs /proc/1/status | tr -s '\t ' ' ')"
  same "$1: there is no core dump" "1 1" "$(within "$1" grep 'Max core file size' /proc/1/limits | awk '{ print $5, $6 }')"
  same "$1: it is only in the network data" "${COMPOSE_PROJECT_NAME}_data" \
    "$(docker inspect -f '{{range $name, $net := .NetworkSettings.Networks}}{{$name}} {{end}}' "$id" | xargs)"
}

test_networks() {
  local name full
  for name in edge app identity data jobs ai-out; do
    case $name in
      jobs | ai-out) full=docvault-$name ;;
      *) full=${COMPOSE_PROJECT_NAME}_$name ;;
    esac
    same "the network $name: internal or not" "$([[ $name == edge || $name == ai-out ]] && echo false || echo true)" \
      "$(docker network inspect -f '{{.Internal}}' "$full")"
  done
  same "the host has no address in the network jobs" isolated \
    "$(docker network inspect -f '{{index .Options "com.docker.network.bridge.gateway_mode_ipv4"}}' docvault-jobs)"
  same "the network jobs has the label for the runner" jobs-network \
    "$(docker network inspect -f '{{index .Labels "docvault.role"}}' docvault-jobs)"
}

refusal() { grep -oE 'no pg_hba.conf entry|no encryption|certificate verify failed|does not match host name|no password supplied|unable to get local issuer certificate|no alternative certificate subject name' | paste -sd ' ' -; }

test_tls() {
  same "a connection with TLS works" t "$(sql <<<'SELECT ssl FROM pg_stat_ssl WHERE pid = pg_backend_pid()')"
  same "a connection without TLS is refused" "no pg_hba.conf entry no encryption" "$(sql sslmode=disable <<<'SELECT 1' | refusal)"
  same "a client refuses the certificate of another CA" "certificate verify failed" "$(sql sslrootcert=system <<<'SELECT 1' | refusal)"
  same "a client refuses a wrong name" "does not match host name" \
    "$(sql host=vault-service.localhost hostaddr=127.0.0.1 <<<'SELECT 1' | refusal)"
  same "the socket needs the password too" "no password supplied" \
    "$( (inside psql -X -w -h /run/postgresql -U postgres -c 'SELECT 1' || true) | refusal)"
}

test_log_settings() {
  same "the log settings are those of part 09, section 16.4" \
    "log_error_verbosity=terse log_min_duration_statement=-1 log_min_error_statement=panic log_min_messages=log log_parameter_max_length=0 log_parameter_max_length_on_error=0 log_statement=none" \
    "$(sql <<<"SELECT string_agg(name || '=' || setting, ' ' ORDER BY name COLLATE \"C\") FROM pg_settings WHERE name IN ('log_statement', 'log_min_duration_statement', 'log_parameter_max_length', 'log_parameter_max_length_on_error', 'log_min_error_statement', 'log_error_verbosity', 'log_min_messages')")"
}

log_has() { docker compose logs --no-color postgres >"$work/log" 2>&1 && grep -qF -e "$1" "$work/log"; }

sleeper() {
  pid=$(sql <<<"SELECT pid FROM pg_stat_activity WHERE wait_event = 'PgSleep'")
  [[ $pid =~ ^[0-9]+$ ]]
}

# A connection to a database that does not exist. The server writes this name into its log.
marker_is_in_log() {
  sql dbname=CANARY-marker </dev/null >/dev/null
  log_has CANARY-marker
}

test_log() {
  local name pid=""
  same "the planted statements fail" "22P02 22P02 23505 23514 42601" "$(sql <<'SQL' | sed -n 's/.*ERROR: *//p' | xargs
\set VERBOSITY sqlstate
CREATE TEMP TABLE test_log (number integer, name text UNIQUE CHECK (name <> 'CANARY-check'));
INSERT INTO test_log (number) VALUES ('CANARY-value');
INSERT INTO test_log (number) VALUES ($1) \bind 'CANARY-parameter' \g
INSERT INTO test_log (name) VALUES ('CANARY-unique');
INSERT INTO test_log (name) VALUES ('CANARY-unique');
INSERT INTO test_log (name) VALUES ('CANARY-check');
INSERT INTO test_log (name) VALUES ('TEST') "CANARY-syntax";
SQL
  )"
  # After a crash the server writes the statement of the dead process as a detail.
  sql <<<"SELECT pg_sleep(60), 'CANARY-crash'" >/dev/null &
  if wait_for 20 sleeper; then inside bash -c "kill -9 $pid" || true; fi
  same "the log shows the crash of a process" yes "$(wait_for 20 log_has 'terminated by signal 9' && echo yes || echo no)"
  same "the search finds a planted marker" yes "$(wait_for 30 marker_is_in_log && echo yes || echo no)"
  for name in value parameter unique check syntax crash; do
    same "the log has no trace of CANARY-$name" no "$(log_has "CANARY-$name" && echo yes || echo no)"
  done
}

# curl in a container. Docker sends the answer and the messages of curl on two ways, so one can pass the
# other. The messages come first here, and the status is always the end of the output.
curl_in() { # service, curl option..., address
  docker compose exec -T "$1" curl -sS --max-time 20 --cacert /run/secrets/tls_ca -w ' %{http_code}' \
    "${@:2}" >"$work/answer" 2>"$work/messages" || true
  cat "$work/messages" "$work/answer"
}

# An HTTPS client in another container. curl leads each name under localhost to its own machine, so
# the option --connect-to leads it to the service. Prints the answer, a space and the status. The
# status is 000 when there is no answer.
client() { # curl option..., address
  curl_in test-client --connect-to ::s3: "$@"
}

# A signed request, as the S3 client of the app sends it.
s3() { # key, curl option..., path
  local key=$1 path=${!#}
  shift
  printf 'user = "%s:%s"\n' "$key" "$(cat "$local/secrets/s3_$key")" |
    client -K - --aws-sigv4 aws:amz:eu-central-1:s3 "${@:1:$#-1}" "https://s3.localhost:8333/$path"
}

status() { # as for s3
  s3 "$@" | tail -c 3
  echo
}

is_status() { # expected, then as for s3
  [[ $(status "${@:2}") == "$1" ]]
}

put() { # path, content, curl option... Prints the ID of the version
  s3 admin -X PUT --data-binary "$2" "${@:3}" -o /dev/null -w '%header{x-amz-version-id}' "$1"
}

versions() { # bucket. Their IDs, also those of the marks for a deletion
  s3 admin "$1?versions=" | grep -oE '<VersionId>[^<]+' | cut -d '>' -f 2 || true
}

test_s3_keys() {
  local bucket
  # Without its health check the storage can still be on its way up here.
  same "s3: the key admin makes a bucket" yes "$(wait_for 30 is_status 200 admin -X PUT vault && echo yes || echo no)"
  same "s3: the key admin makes the other buckets" "200 200 200" \
    "$(for bucket in corpus control test-other; do status admin -X PUT "$bucket"; done | xargs)"
  same "s3: the key app writes an object" yes \
    "$(wait_for 60 is_status 200 app -X PUT --data-binary TEST-object vault/TEST-kept && echo yes || echo no)"
  same "s3: the key app reads the object" "TEST-object 200" "$(s3 app vault/TEST-kept)"
  same "s3: the key app writes into its other buckets" "200 200" \
    "$(for bucket in corpus control; do status app -X PUT --data-binary TEST-object "$bucket/TEST-1"; done | xargs)"
  same "s3: the key app lists its bucket" "<Key>TEST-1" "$(s3 app 'corpus?list-type=2' | grep -oE '<Key>[^<]+')"
  same "s3: the key app deletes an object" "204 404" "$(status app -X DELETE corpus/TEST-1) $(status app corpus/TEST-1)"
  same "s3: the key app cannot write into another bucket" 403 "$(status app -X PUT --data-binary TEST-object test-other/TEST-1)"
  same "s3: the key app cannot make a bucket" 403 "$(status app -X PUT test-new)"
  same "s3: the key app cannot delete its bucket" 403 "$(status app -X DELETE corpus)"
  same "s3: the key app cannot change its bucket" "403 403 403" \
    "$(for bucket in 'corpus?versioning=' 'corpus?policy=' 'corpus?object-lock='; do status app -X PUT --data-binary "$versioning" "$bucket"; done | xargs)"
  same "s3: the key app cannot copy from another bucket" "200 403" \
    "$(status admin -X PUT --data-binary TEST-object test-other/TEST-2) $(status app -X PUT -H 'x-amz-copy-source: /test-other/TEST-2' corpus/TEST-2)"
  same "s3: a client without a key is refused" "403 403" \
    "$(client https://s3.localhost:8333/vault/TEST-kept | tail -c 3) $(client -X PUT --data-binary TEST-object https://s3.localhost:8333/vault/TEST-1 | tail -c 3)"
  same "s3: a client with a wrong secret is refused" 403 \
    "$(client --aws-sigv4 aws:amz:eu-central-1:s3 -u app:TEST-wrong https://s3.localhost:8333/vault/TEST-kept | tail -c 3)"
}

# Ports that other containers can reach: listening, and not on 127.x or ::1.
open_ports() {
  local port
  within s3 cat /proc/net/tcp /proc/net/tcp6 |
    awk '$4 == "0A" && $2 !~ /^(......7F|00000000000000000000000001000000):/ { sub(/.*:/, "", $2); print $2 }' |
    while read -r port; do echo $((16#$port)); done | sort -nu | xargs
}

# A client that shows the certificate of a service.
service_client() { # address
  curl_in s3 --cert /run/secrets/tls_s3_crt --key /run/secrets/tls_s3_key "$1"
}

openssl_client() { # option
  within test-networks openssl s_client -connect s3.localhost:8333 -CAfile /run/secrets/tls_ca \
    -verify_return_error "$@" </dev/null || true
}

test_s3_tls() {
  local address
  address=$(docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$(docker compose ps --quiet s3)")
  same "s3: its image finds s3.localhost in the container network" "$address" \
    "$(within test-client getent hosts s3.localhost | awk 'NR == 1 { print $1 }')"
  same "s3: a client without TLS is refused" "Client sent an HTTP request to an HTTPS server. 400" \
    "$(client http://s3.localhost:8333/healthz | xargs)"
  same "s3: a client refuses the certificate of another CA" "unable to get local issuer certificate" \
    "$(client --cacert /etc/ssl/certs/ca-certificates.crt https://s3.localhost:8333/healthz | refusal)"
  same "s3: a client refuses a wrong name" "no alternative certificate subject name" \
    "$(client https://vault-service.localhost:8333/healthz | refusal)"
  same "s3: TLS 1.2 and 1.3 work" "TLSv1.2 TLSv1.3" \
    "$( (openssl_client -tls1_2 && openssl_client -tls1_3) | sed -nE 's/^New, (TLSv[0-9.]+),.*/\1/p' | sort -u | xargs)"
  same "s3: TLS 1.1 is refused" "alert protocol version" \
    "$(openssl_client -tls1_1 -cipher DEFAULT@SECLEVEL=0 | grep -oE 'alert protocol version' | head -n 1)"
  same "s3: only two ports are open for other containers" "8333 18333" "$(open_ports)"
  same "s3: the inner port refuses a client without TLS" 000 \
    "$(client --http2-prior-knowledge http://s3.localhost:18333/ | tail -c 3)"
  same "s3: the inner port refuses a client without a certificate" "alert 000" \
    "$(client https://s3.localhost:18333/ | grep -oE 'alert|[0-9]{3}$' | xargs)"
  same "s3: the inner port refuses the certificate of a service" "alert 000" \
    "$(service_client https://s3.localhost:18333/ | grep -oE 'alert|[0-9]{3}$' | xargs)"
}

test_s3_versions() {
  local first second id
  put vault/TEST-twice TEST-old >/dev/null
  put vault/TEST-twice TEST-new >/dev/null
  same "s3: a bucket keeps no old version by default" 1 "$(s3 admin 'vault?versions=&prefix=TEST-twice' | grep -o '<Version>' | wc -l | tr -d ' ')"
  same "s3: a bucket can keep versions" "200 200" \
    "$(status admin -X PUT test-versions) $(status admin -X PUT --data-binary "$versioning" 'test-versions?versioning=')"
  first=$(put test-versions/TEST-1 TEST-old)
  second=$(put test-versions/TEST-1 TEST-new)
  same "s3: each write makes a version" yes "$([[ -n $first && -n $second && $first != "$second" ]] && echo yes || echo no)"
  same "s3: a deletion without a version hides the object" "204 404" \
    "$(status admin -X DELETE test-versions/TEST-1) $(status admin test-versions/TEST-1)"
  same "s3: the old version is still there" "TEST-old 200" "$(s3 admin "test-versions/TEST-1?versionId=$first")"
  same "s3: the list has two versions and the mark" 3 "$(versions test-versions | wc -l | tr -d ' ')"
  for id in $(versions test-versions); do status admin -X DELETE "test-versions/TEST-1?versionId=$id" >/dev/null; done
  same "s3: a deletion of each version leaves nothing" "0 404" \
    "$(versions test-versions | wc -l | tr -d ' ') $(status admin "test-versions/TEST-1?versionId=$first")"
}

locked() { # name, mode, time. Prints the ID of the version
  put "test-lock/$1" TEST-locked -H "x-amz-object-lock-mode: $2" \
    -H "x-amz-object-lock-retain-until-date: $(date -u -d "$3" +%Y-%m-%dT%H:%M:%SZ)"
}

# The key admin has all rights. So a refusal comes from the lock.
test_s3_lock() {
  local id short
  same "s3: a bucket can have object lock" 200 "$(status admin -X PUT -H 'x-amz-bucket-object-lock-enabled: true' test-lock)"
  id=$(put test-lock/TEST-free TEST-object)
  same "s3: a version without a lock can be deleted" 204 "$(status admin -X DELETE "test-lock/TEST-free?versionId=$id")"
  id=$(locked TEST-strict COMPLIANCE '+1 day')
  same "s3: nobody deletes a locked version" "403 403" \
    "$(status admin -X DELETE "test-lock/TEST-strict?versionId=$id") $(status admin -X DELETE -H 'x-amz-bypass-governance-retention: true' "test-lock/TEST-strict?versionId=$id")"
  same "s3: nobody makes the time of a lock shorter" 403 \
    "$(status admin -X PUT --data-binary "<Retention xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\"><Mode>COMPLIANCE</Mode><RetainUntilDate>$(date -u -d '+1 hour' +%Y-%m-%dT%H:%M:%SZ)</RetainUntilDate></Retention>" "test-lock/TEST-strict?retention=&versionId=$id")"
  same "s3: a bucket with a locked version cannot be deleted" 409 "$(status admin -X DELETE test-lock)"
  same "s3: the locked version is still there" "TEST-locked 200" "$(s3 admin "test-lock/TEST-strict?versionId=$id")"
  short=$(locked TEST-short COMPLIANCE '+8 seconds')
  same "s3: a short lock holds, and ends with its time" "403 yes" \
    "$(status admin -X DELETE "test-lock/TEST-short?versionId=$short") $(wait_for 30 is_status 204 admin -X DELETE "test-lock/TEST-short?versionId=$short" && echo yes || echo no)"
  id=$(locked TEST-soft GOVERNANCE '+1 day')
  same "s3: the mode GOVERNANCE has a way around for the key admin" "403 204" \
    "$(status admin -X DELETE "test-lock/TEST-soft?versionId=$id") $(status admin -X DELETE -H 'x-amz-bypass-governance-retention: true' "test-lock/TEST-soft?versionId=$id")"
}

test_s3_log() {
  docker compose logs --no-color s3 >"$work/s3-log" 2>&1
  same "s3: the log holds only errors" 0 "$(grep -cE '\| [IW][0-9]{4} ' "$work/s3-log" || true)"
  same "s3: the log holds no secret" 0 \
    "$(grep -cF -e "$(cat "$local/secrets/s3_app")" -e "$(cat "$local/secrets/s3_admin")" "$work/s3-log" || true)"
}

# Docker Desktop shows each file of the host as a file of root with the mode 777.
test_docker_desktop() {
  sql <<<'CREATE TABLE test_kept AS SELECT 1 AS number' >/dev/null
  docker compose down >/dev/null 2>&1
  sudo chown -R 0:0 "$local/secrets"
  sudo chmod -R 777 "$local/secrets"
  same "the stack starts with files as Docker Desktop shows them" yes "$(start)"
  same "postgres: a new container keeps the data" 1 "$(sql <<<'SELECT number FROM test_kept')"
  same "s3: a new container keeps the data" yes "$(wait_for 60 is_status 200 app vault/TEST-kept && echo yes || echo no)"
}

plant() { # sed commands, titles of all cases that must turn red
  local out code=0 title
  out=$(FAULT=$1 "$self" 2>&1) || code=$?
  shift
  for title in "$@"; do
    if [[ $code -eq 1 ]] && grep -qxF "FAIL $title" <<<"$out"; then
      same "planted fault: $title" found found
    else
      same "planted fault: $title" found "not found, exit $code"
      printf '  | %s\n' "${out//$'\n'/$'\n  | '}"
    fi
  done
}

copy_files
"$local/init.sh" >/dev/null
same "the stack starts" yes "$(start)"
if [[ $red -eq 0 ]]; then
  test_secrets
  test_container postgres
  test_container s3
  test_networks
  test_tls
  test_log_settings
  test_log
  test_s3_keys
  test_s3_tls
  test_s3_versions
  test_s3_lock
  test_s3_log
  test_docker_desktop
fi
if [[ -z ${FAULT:-} && $red -eq 0 ]]; then
  docker compose down --volumes >/dev/null 2>&1
  plant 's/^  user: .*/  user: "999:999"/' "the stack starts"
  # A good pair, but for another name: only the health check can see it.
  plant 's/tls\/postgres\./tls\/web./' "the stack starts"
  plant 's/tls\/s3\./tls\/web./' "the stack starts"
  plant '/^    healthcheck:/,/start_interval/d' "postgres: it has a health check" "s3: it has a health check"
  plant 's/ssl_key_file=.*/ssl_key_file=\/run\/secrets\/tls_postgres_key/
    s/^  read_only: true/  read_only: false/
    s/cap_drop: \[ALL\]/cap_drop: []/
    s/no-new-privileges:true/no-new-privileges:false/
    s/core: 1/core: 0/
    s/^  postgres:$/&\n    ports: ["127.0.0.1::5432"]/
    s/^  s3:$/&\n    ports: ["127.0.0.1::8333"]/
    s/-ip.bind=127.0.0.1/-ip.bind=0.0.0.0/
    /WEED_GRPC_S3_/d
    /target: \/data/d
    s/"Write:vault"/"Write", "Read", "PutBucketVersioning"/
    s/^        umask 077/&; set -x/
    s/stderrthreshold=ERROR/stderrthreshold=INFO/
    s/^  app: { internal: true }/  app: {}/
    s/gateway_mode_ipv4: isolated/gateway_mode_ipv4: nat/
    s/docvault.role: jobs-network/docvault.role: TEST/
    s/^hostssl /host /
    s/^local .*/local all all trust/
    s/log_min_messages=log/log_min_messages=warning/
    s/log_error_verbosity=terse/log_error_verbosity=default/' \
    "the stack starts with files as Docker Desktop shows them" \
    "postgres: the root file system is read-only" \
    "postgres: no process can get a capability" \
    "postgres: no process can get new rights" \
    "postgres: there is no core dump" \
    "postgres: it has no port on the host" \
    "s3: the root file system is read-only" \
    "s3: no process can get a capability" \
    "s3: no process can get new rights" \
    "s3: there is no core dump" \
    "s3: it has no port on the host" \
    "s3: it has only its own volume" \
    "s3: only two ports are open for other containers" \
    "s3: the inner port refuses a client without TLS" \
    "s3: the key app cannot write into another bucket" \
    "s3: the key app cannot change its bucket" \
    "s3: the key app cannot copy from another bucket" \
    "s3: the log holds only errors" \
    "s3: the log holds no secret" \
    "the network app: internal or not" \
    "the host has no address in the network jobs" \
    "the network jobs has the label for the runner" \
    "a connection without TLS is refused" \
    "the socket needs the password too" \
    "the log settings are those of part 09, section 16.4" \
    "the log has no trace of CANARY-value" \
    "the log has no trace of CANARY-parameter" \
    "the log has no trace of CANARY-unique" \
    "the log has no trace of CANARY-check" \
    "the log has no trace of CANARY-syntax" \
    "the log has no trace of CANARY-crash"
  # Only the setting that part 09 added to the first six. Without it the value is in the message.
  # And without its file of keys, SeaweedFS lets everybody in.
  plant '/log_min_messages=log/d
    /s3.config=/d' \
    "the log has no trace of CANARY-value" \
    "s3: a client without a key is refused" \
    "s3: a client with a wrong secret is refused"
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]

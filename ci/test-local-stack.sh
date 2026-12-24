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

image() { awk '$1 == "postgres" { print $3 }' "$work/deploy/images.lock"; }

copy_files() {
  git -C "$root" archive HEAD deploy | tar -x -C "$work"
  if [[ -n ${FAULT:-} ]]; then
    sed -i "$FAULT" "$local/compose.yml" "$work/deploy/postgres/pg_hba.conf"
  fi
  # Compose makes only networks that a service uses. The other services come later.
  cat >"$work/networks.yml" <<YML
services:
  test-networks:
    image: $(image)
    entrypoint: [sleep, "3600"]
    init: true
    networks: [edge, app, identity, data, jobs, ai-out]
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
  if [[ -n ${FAULT:-} ]]; then seconds=30; fi
  if docker compose up --detach --wait --wait-timeout "$seconds" >"$work/up" 2>&1 && all_healthy; then
    echo yes
  else
    echo no
    docker compose ps --all >&2
    docker compose logs --no-color postgres 2>&1 | tail -n 20 >&2
  fi
}

inside() { docker compose exec -T postgres "$@" 2>&1; }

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
  local file=/run/secrets/db_superuser
  same "a secret has the mode 600 and the user of init.sh" "600 $(id -u)" "$(stat -c '%a %u' "$local/secrets/db_superuser")"
  same "PostgreSQL runs as the user of init.sh" "$(id -u):$(id -g)" "$(inside bash -c 'echo "$(id -u):$(id -g)"')"
  same "PostgreSQL can read its secret" 64 "$(inside cat "$file" | wc -c | tr -d ' ')"
  # The answer to the question why the containers do not use the user of their image.
  same "the user of the image cannot read a secret" "cat: $file: Permission denied" \
    "$(docker compose exec -T --user postgres postgres cat "$file" 2>&1 || true)"
  same "root without rights cannot read a secret" "cat: $file: Permission denied" \
    "$(docker compose exec -T --user 0:0 postgres cat "$file" 2>&1 || true)"
}

test_container() {
  local id
  id=$(docker compose ps --quiet postgres)
  same "the image is the one of images.lock" "$(image)" "$(docker inspect -f '{{.Config.Image}}' "$id")"
  same "PostgreSQL has a health check" healthy \
    "$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$id")"
  same "PostgreSQL has no port on the host" "0 false" \
    "$(docker inspect -f '{{len .HostConfig.PortBindings}} {{.HostConfig.PublishAllPorts}}' "$id")"
  same "the root file system is read-only" true "$(docker inspect -f '{{.HostConfig.ReadonlyRootfs}}' "$id")"
  same "no process can get a capability" "CapBnd: 0000000000000000" "$(inside grep CapBnd /proc/1/status | tr -s '\t ' ' ')"
  same "no process can get new rights" "NoNewPrivs: 1" "$(inside grep NoNewPrivs /proc/1/status | tr -s '\t ' ' ')"
  same "there is no core dump" "0 0" "$(inside grep 'Max core file size' /proc/1/limits | awk '{ print $5, $6 }')"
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
  same "PostgreSQL is only in the network data" "${COMPOSE_PROJECT_NAME}_data" \
    "$(docker inspect -f '{{range $name, $net := .NetworkSettings.Networks}}{{$name}} {{end}}' "$(docker compose ps --quiet postgres)" | xargs)"
}

refusal() { grep -oE 'no pg_hba.conf entry|no encryption|certificate verify failed|does not match host name|no password supplied' | paste -sd ' ' -; }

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

# Docker Desktop shows each file of the host as a file of root with the mode 777.
test_docker_desktop() {
  sql <<<'CREATE TABLE test_kept AS SELECT 1 AS number' >/dev/null
  docker compose down >/dev/null 2>&1
  sudo chown -R 0:0 "$local/secrets"
  sudo chmod -R 777 "$local/secrets"
  same "the stack starts with files as Docker Desktop shows them" yes "$(start)"
  same "a new container keeps the data" 1 "$(sql <<<'SELECT number FROM test_kept')"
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
  test_container
  test_networks
  test_tls
  test_log_settings
  test_log
  test_docker_desktop
fi
if [[ -z ${FAULT:-} && $red -eq 0 ]]; then
  docker compose down --volumes >/dev/null 2>&1
  plant 's/^  user: .*/  user: "999:999"/' "the stack starts"
  # A good pair, but for another name: only the health check can see it.
  plant 's/tls\/postgres\./tls\/web./' "the stack starts"
  plant '/^    healthcheck:/,/start_interval/d' "PostgreSQL has a health check"
  plant 's/ssl_key_file=.*/ssl_key_file=\/run\/secrets\/tls_postgres_key/
    s/^  read_only: true/  read_only: false/
    s/cap_drop: \[ALL\]/cap_drop: []/
    s/no-new-privileges:true/no-new-privileges:false/
    s/core: 0/core: 1/
    s/^  postgres:$/&\n    ports: ["127.0.0.1::5432"]/
    s/^  app: { internal: true }/  app: {}/
    s/gateway_mode_ipv4: isolated/gateway_mode_ipv4: nat/
    s/docvault.role: jobs-network/docvault.role: TEST/
    s/^hostssl /host /
    s/^local .*/local all all trust/
    s/log_min_messages=log/log_min_messages=warning/
    s/log_error_verbosity=terse/log_error_verbosity=default/' \
    "the stack starts with files as Docker Desktop shows them" \
    "the root file system is read-only" \
    "no process can get a capability" \
    "no process can get new rights" \
    "there is no core dump" \
    "PostgreSQL has no port on the host" \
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
  plant '/log_min_messages=log/d' "the log has no trace of CANARY-value"
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]

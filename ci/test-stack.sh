#!/usr/bin/env bash
# Starts the whole local stack as a person does (part 09, section 10.2), from a copy of the committed
# files. It looks at web, vault-service and Keycloak, makes a login with create-user.sh and runs the
# tests of the module stack-tests. Then planted faults must turn the named cases red.
# ci/tls-cases.sh has the cases of the certificates inside the stack.
# ci/test-local-stack.sh has the cases of the storages and the jobs. Needs Linux with Docker, bash, curl,
# git, jq, the JDK and the images of ci/build.sh. Not as root. It prints no password.
# shellcheck disable=SC2016 # Texts for the shell in the container.
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
root=$(dirname "$(dirname "$self")")
work=$(mktemp -d)
local=$work/deploy/local
ca=$local/secrets/tls/ca.crt
login=https://id.localhost:8444
refused_word=00000000000000000000000000000000
good_word=11111111111111111111111111111111
export COMPOSE_PROJECT_NAME=docvault-stack
export COMPOSE_FILE=$local/compose.yml
cases=0
red=0

clean_up() {
  remove_tls_containers
  if [[ -f $local/.env ]]; then docker compose down --volumes >/dev/null 2>&1 || true; fi
  rm -rf "$work"
}
trap clean_up EXIT

# shellcheck source=ci/tls-cases.sh
. "$root/ci/tls-cases.sh"

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

copy_files() {
  git -C "$root" archive HEAD deploy | tar -x -C "$work"
  if [[ -n ${FAULT:-} ]]; then
    sed -i "$FAULT" "$local/compose.yml" "$local/create-user.sh" "$work"/deploy/keycloak/{start.sh,realm-docvault.json,LocalClient.java}
  fi
  # A word that looks like a random password, for test_bad_luck
  echo "$refused_word" >>"$work/deploy/keycloak/refused-passwords.txt"
}

# Each name of .env.example, once missing and once without a value
test_missing_values() {
  local name line stops names
  mapfile -t names < <(sed -nE 's/^([A-Z_]+)=.*/\1/p' "$local/.env.example")
  for name in "${names[@]}"; do
    stops=""
    for line in "" "$name="; do
      { grep -v "^$name=" "$local/.env" && echo "$line"; } >"$work/env"
      if docker compose --env-file "$work/env" config --quiet 2>"$work/refusal"; then
        stops+=" none"
      else
        stops+=" $(grep -oE 'required variable [A-Z_]+ ' "$work/refusal" | sort -u | cut -d ' ' -f 3 | xargs)"
      fi
    done
    same "without $name nothing starts, and the message has this name" " $name $name" "$stops"
  done
}

start() { # prints yes when all services work
  local good
  good=$(printf '%s\n' "db-init exited  0" "keycloak running healthy 0" "migrate exited  0" \
    "postgres running healthy 0" "s3 running healthy 0" "vault-service running healthy 0" "web running  0")
  if timeout --kill-after 10 420 docker compose up --detach >"$work/up" 2>&1 && [[ $(states) == "$good" ]]; then
    echo yes
  else
    echo no
    states >&2
    tail -n 20 "$work/up" >&2
    docker compose logs --no-color --tail 60 db-init migrate keycloak vault-service web >&2
  fi
}

states() { docker compose ps --all --format '{{.Service}} {{.State}} {{.Health}} {{.ExitCode}}' | LC_ALL=C sort; }

# Service, command. Without the number, Compose 2.38.2 takes a container of "docker compose run" first, and
# it can end at any moment.
within() { docker compose exec --index 1 -T "$@" 2>&1; }

inspect() { # service, template
  docker inspect -f "$2" "$(docker compose ps --all --quiet "$1")"
}

test_service() { # name, image, networks, files with a secret or a certificate
  local limits
  same "$1: the image is the right one" "$2" "$(inspect "$1" '{{.Config.Image}}')"
  same "$1: it is only in its networks" "$3" \
    "$(inspect "$1" '{{range $name, $net := .NetworkSettings.Networks}}{{println $name}}{{end}}' | sed "s/^${COMPOSE_PROJECT_NAME}_//" | LC_ALL=C sort | xargs)"
  same "$1: it gets only its secrets" "$4" \
    "$(inspect "$1" '{{range .Mounts}}{{println .Destination}}{{end}}' | sed -nE 's,^/run/(secrets|tls)/,,p' | LC_ALL=C sort | xargs)"
  same "$1: the root file system is read-only" true "$(inspect "$1" '{{.HostConfig.ReadonlyRootfs}}')"
  same "$1: it has no volume" 0 "$(inspect "$1" '{{range .Mounts}}{{println .Type}}{{end}}' | grep -c volume || true)"
  limits=$(inspect "$1" '{{.HostConfig.Memory}} {{.HostConfig.MemorySwap}}')
  same "$1: the memory has a limit, and there is no swap" yes \
    "$([[ $limits =~ ^([1-9][0-9]+)\ ([0-9]+)$ && ${BASH_REMATCH[1]} == "${BASH_REMATCH[2]}" ]] && echo yes || echo "$limits")"
  same "$1: it runs as the user of init.sh" "$(id -u):$(id -g)" "$(within "$1" sh -c 'echo "$(id -u):$(id -g)"')"
  same "$1: no process can get a capability or new rights" "CapBnd: 0000000000000000 NoNewPrivs: 1" \
    "$(within "$1" grep -E '^(CapBnd|NoNewPrivs):' /proc/1/status | xargs)"
  same "$1: there is no core dump" "1 1" "$(within "$1" grep 'Max core file size' /proc/1/limits | awk '{ print $5, $6 }')"
}

port() { # address, port
  if timeout 5 bash -c 'exec 3<>"/dev/tcp/$1/$2"' bash "$1" "$2" 2>/dev/null; then echo open; else echo closed; fi
}

test_ports() {
  local other
  other=$(hostname -I | cut -d ' ' -f 1)
  same "only web and Keycloak have a port, and only on 127.0.0.1" "127.0.0.1:8443 127.0.0.1:8444" \
    "$(docker compose ps --all --quiet | xargs docker inspect |
      jq -r '.[].HostConfig.PortBindings // {} | .[][]? | "\(.HostIp):\(.HostPort)"' | LC_ALL=C sort | xargs)"
  same "this computer reaches the app and the login" "open open" "$(port 127.0.0.1 8443) $(port 127.0.0.1 8444)"
  same "another address of this computer has no app and no admin console" "closed closed" \
    "$(port "$other" 8443) $(port "$other" 8444)"
}

ends() { "$@" >/dev/null 2>&1 && echo "0" || echo "not 0"; } # command

# The health checks must also find a certificate that is wrong.
test_health_checks() {
  local check client=(java -Xmx128m /docvault/keycloak/LocalClient.java health)
  check=$(docker compose config --format json | jq -r '.services["vault-service"].healthcheck.test[-1]')
  same "vault-service: the health check wants the right name and our CA" "0 not 0 not 0" \
    "$(ends within vault-service sh -c "$check") $(ends within vault-service sh -c "${check//vault-service.localhost/web.localhost}") $(ends within vault-service sh -c "${check//tls_ca/tls_vault_service_crt}")"
  same "keycloak: the health check wants the right name" "0 not 0" \
    "$(ends within keycloak "${client[@]}") $(ends within -e KC_HOSTNAME=https://keycloak:8444 keycloak "${client[@]}")"
}

# Runs in the container of the service, because the port is not on this computer.
internal() { # method, path, certificate that is trusted
  within vault-service sh -c "
    printf '$1 $2 HTTP/1.0\r\nHost: vault-service.localhost\r\nContent-Length: 0\r\n\r\n' |
      openssl s_client -quiet -connect vault-service.localhost:8444 -servername vault-service.localhost \
        -verify_hostname vault-service.localhost -verify_return_error -CAfile /run/secrets/$3 2>/dev/null" |
    grep -oE '^HTTP/1[.][01] [0-9]{3}' | cut -d ' ' -f 2
}

test_internal_port() {
  same "vault-service: the internal port refuses each caller and has no path of the app" "401 401 404" \
    "$(internal POST /internal/jobs/claim tls_ca) $(internal POST /job/v1/key tls_ca) $(internal GET /api/public-config tls_ca)"
  same "vault-service: the internal port has the certificate of our CA" "" \
    "$(internal POST /internal/jobs/claim tls_vault_service_crt)"
}

test_issuer() {
  local path=/realms/docvault/.well-known/openid-configuration issuer='"issuer":"[^"]+"' expected="\"issuer\":\"$login/realms/docvault\""
  same "a browser sees the right issuer" "$expected" "$(curl -sS --max-time 20 --cacert "$ca" "$login$path" | grep -oE "$issuer")"
  same "vault-service sees the same issuer" "$expected" "$(within vault-service sh -c "
    printf 'GET $path HTTP/1.0\r\nHost: id.localhost:8444\r\n\r\n' |
      openssl s_client -quiet -connect id.localhost:8444 -servername id.localhost -verify_hostname id.localhost \
        -verify_return_error -CAfile /run/secrets/tls_ca 2>/dev/null" | grep -oE "$issuer")"
}

# People in all realms. The accounts of the clients do not count.
people() {
  within postgres bash -c 'PGPASSWORD=$(cat /run/secrets/db_superuser) exec psql -X -q -w -At -d "$1" -c "$2"' psql \
    "host=postgres.localhost user=postgres dbname=keycloak sslmode=verify-full sslrootcert=/run/secrets/tls_ca" \
    "SELECT count(*) FROM user_entity WHERE service_account_client_link IS NULL"
}

create_user() { # name. Prints the exit code and the status of Keycloak. The output is in a file
  local code=0
  "$local/create-user.sh" "$1" >"$work/output" 2>&1 || code=$?
  echo "$code $(grep -oE 'Keycloak answers [0-9]+|give one name' "$work/output" || true)"
}

password() { sed -n 's/^Password: //p' "$1"; } # output of create-user.sh

# Commands in front of the real ones: fixed numbers in the place of random ones, and an input that is cut on
# its way into the container. The second number is fixed too: the filter of Keycloak also refuses about 1 of
# 1800 random passwords that are not in the list (part 09, section 11), and then a third try is right.
test_bad_luck() {
  local tools=$work/tools
  mkdir "$tools"
  printf '#!/usr/bin/env bash\necho try >>"%s/tries"\n[[ $(wc -l <"%s/tries") -gt 1 ]] && echo %s || echo %s\n' \
    "$tools" "$tools" "$good_word" "$refused_word" >"$tools/od"
  chmod +x "$tools/od"
  same "after a refused random password, create-user.sh takes another one" "0  2 yes" \
    "$(PATH=$tools:$PATH create_user TEST-user-3) $(wc -l <"$tools/tries") $([[ $(password "$work/output") == "$good_word" ]] && echo yes || echo no)"
  printf '#!/usr/bin/env bash\necho %s\n' "$refused_word" >"$tools/od"
  same "it does not try for ever" "1 Keycloak answers 400" "$(PATH=$tools:$PATH create_user TEST-user-4)"
  rm "$tools/od"
  printf '#!/usr/bin/env bash\nhead -c 20 | "%s" "$@"\n' "$(command -v docker)" >"$tools/docker"
  chmod +x "$tools/docker"
  same "a cut input makes no login, and the message says so" "1  1 1" \
    "$(PATH=$tools:$PATH create_user TEST-user-5) $(grep -cE '^Only 20 of [0-9]+ bytes of the user arrived$' "$work/output") $(grep -cF 'no login was made' "$work/output")"
  same "only the good try made an account" 3 "$(people)"
  if [[ -z ${FAULT:-} ]]; then trial "$tools"; fi
}

measure() { # word of Measure.java
  # shellcheck disable=SC2016
  docker compose exec -T keycloak sh -c 'exec java -cp "$(ls /opt/keycloak/lib/lib/main/com.google.guava.*.jar | tr "\n" ":")" /docvault/keycloak/Measure.java "$1"' sh "$1"
}

# TRIAL. The old case with an unlucky second password, and the new case 100 times.
trial() { # folder for commands
  local tools=$1 unlucky n good=0 got
  rm -f "$tools/docker"
  measure count
  unlucky=$(measure found)
  same "trial: the unlucky password is not in the list" 0 "$(grep -cxF "$unlucky" "$work/deploy/keycloak/refused-passwords.txt" || true)"
  : >"$tools/tries"
  printf '#!/usr/bin/env bash\necho try >>"%s/tries"\ncase $(wc -l <"%s/tries") in 1) echo %s ;; 2) echo %s ;; *) exec "%s" "$@" ;; esac\n' \
    "$tools" "$tools" "$refused_word" "$unlucky" "$(command -v od)" >"$tools/od"
  chmod +x "$tools/od"
  same "trial: an unlucky second password gives the red line of the ticket" "0  3 yes" \
    "$(PATH=$tools:$PATH create_user TEST-unlucky) $(wc -l <"$tools/tries") $([[ $(password "$work/output") =~ ^[0-9a-f]{32}$ ]] && echo yes || echo no)"
  printf '#!/usr/bin/env bash\necho try >>"%s/tries"\n[[ $(wc -l <"%s/tries") -gt 1 ]] && echo %s || echo %s\n' \
    "$tools" "$tools" "$good_word" "$refused_word" >"$tools/od"
  for n in {1..100}; do
    : >"$tools/tries"
    got="$(PATH=$tools:$PATH create_user "TEST-round-$n") $(wc -l <"$tools/tries") $([[ $(password "$work/output") == "$good_word" ]] && echo yes || echo no)"
    if [[ $got == "0  2 yes" ]]; then good=$((good + 1)); else echo "TRIAL round $n: $got"; fi
  done
  same "trial: the case of create-user.sh is green 100 of 100" 100 "$good"
  rm "$tools/od"
}

test_create_user() {
  local name first
  same "nobody has an account at the start, also not in the realm of the operator" 0 "$(people)"
  for name in "" ab "TEST user" 'TEST"user' -TEST; do
    same "create-user.sh refuses the name '$name'" "1 give one name" "$(create_user "$name")"
  done
  same "create-user.sh makes a login" "0 " "$(create_user TEST-user-1)"
  cp "$work/output" "$local/login"
  first=$(password "$local/login")
  same "it shows the random password once" "1 32" "$(grep -cE '[0-9a-f]{32}' "$local/login") ${#first}"
  same "a second login with this name is refused" "1 Keycloak answers 409" "$(create_user TEST-user-1)"
  same "a failed run shows no password" 0 "$(grep -cE '[0-9a-f]{32}|^Password' "$work/output" || true)"
  same "another login gets another password" "0 yes" \
    "$(create_user TEST-user-2)$([[ $(password "$work/output") =~ ^[0-9a-f]{32}$ && $(password "$work/output") != "$first" ]] && echo yes || echo no)"
  same "both have an account" 2 "$(people)"
  test_bad_luck
  rm "$work/output"
  same "no file holds the password" "" "$(grep -rlF -e "${first:-none}" --exclude login "$work" || true)"
}

# The Java tests. A class that did not run has no result.
test_with_java() {
  local class results=$root/stack-tests/build/test-results/testStack
  rm -rf "$results"
  (cd "$root" && ./gradlew :stack-tests:testStack "-PstackFolder=$local" --console=plain) >"$work/gradle" 2>&1 || true
  for class in AppTest LoginTest TlsTest; do
    same "stack-tests: $class" passed \
      "$(grep -qE '<testsuite .*tests="[1-9][0-9]*" skipped="0" failures="0" errors="0"' "$results/TEST-docvault.stack.$class.xml" 2>/dev/null && echo passed || echo failed)"
  done
  if [[ -z ${FAULT:-} ]]; then tail -n 60 "$work/gradle"; fi
}

log_lines() { # word. How many lines of all logs have it
  docker compose logs --no-color >"$work/log" 2>&1
  grep -ciF -e "$1" "$work/log" || true
}

# An empty line would be found in every log.
secret_lines() {
  local file
  for file in "$local"/secrets/*_*; do cat "$file" && echo; done | grep .
  password "$local/login"
}

test_logs() {
  local refused='{"username": "CANARY-refused", "credentials": [{"type": "password", "value": "passwordpassword"}]}'
  same "Keycloak refuses a password of the list" "Keycloak answers 400 invalidPasswordBlacklistedMessage" \
    "$(printf '%s' "$refused" | within keycloak java -Xmx128m /docvault/keycloak/LocalClient.java create-user "${#refused}" |
      grep -oE 'Keycloak answers .*')"
  same "a person gets no token in the realm of the operator" invalid_grant \
    "$(curl -sS --max-time 20 --cacert "$ca" -d client_id=admin-cli -d grant_type=password \
      -d username=CANARY-master -d password=CANARY-word "$login/realms/master/protocol/openid-connect/token" | jq -r .error)"
  same "no log names a user after a refused password" 0 "$(log_lines CANARY-refused)"
  same "no log names a user after a failed login in the realm of the operator" 0 "$(log_lines CANARY-master)"
  same "no log holds a typed password" 0 "$(log_lines CANARY-word)"
  same "no log names a user after the logins" 0 "$(log_lines TEST-user)"
  same "no log holds a secret" 0 "$(docker compose logs --no-color 2>&1 | grep -cF -f <(secret_lines) || true)"
  same "the search looks at the logs" yes "$([[ $(log_lines db-init.sh:) -gt 0 ]] && echo yes || echo no)"
}

# How many lines of the input have a cookie that a browser got from the app, or a token. A dump shows the
# bytes of a binary column as hex.
token_lines() {
  cat >"$work/text"
  {
    grep -nF -f "$local/cookies" "$work/text" || true
    grep -nE 'eyJ[A-Za-z0-9_-]{8,}\.' "$work/text" || true
    grep -nE '\\x([0-9a-f]{2})*65794a([0-9a-f]{2}){8,}2e' "$work/text" || true
  } | sort -u | wc -l
}

tables() { # all rows of the database of the app
  within postgres bash -c 'PGPASSWORD=$(cat /run/secrets/db_superuser) exec pg_dump --no-password --data-only "$1"' pg_dump \
    "host=postgres.localhost user=postgres dbname=docvault sslmode=verify-full sslrootcert=/run/secrets/tls_ca"
}

# After the two logins of LoginTest with the same person
test_user_row() {
  same "one person has one row after two logins" 1 \
    "$(tables | sed -n '/^COPY vault\.app_user /,/^\\\.$/p' | grep -c $'\tACTIVE\t' || true)"
  same "no table holds the name of the login" 0 "$(tables | grep -ciF TEST-user || true)"
}

# After the logins of LoginTest
test_tokens() {
  same "the search finds a cookie, a token and the bytes of a token" 3 \
    "$({ head -n 1 "$local/cookies" && echo 'TEST eyJTESTTEST.TEST' &&
      printf '%s\n' '1 \\x5465794a54455354544553542e54'; } | token_lines)"
  same "the search looks at the tables" yes "$([[ $(tables | grep -c '^COPY ') -gt 0 ]] && echo yes || echo no)"
  same "no table holds a cookie or a token of the login" 0 "$(tables | token_lines)"
  same "no log holds a cookie or a token of the login" 0 "$(docker compose logs --no-color 2>&1 | token_lines)"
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
test_missing_values
started=$(start)
same "the stack starts without a profile" yes "$started"
if [[ $started == yes ]]; then
  test_service web web:local "app edge identity" "ca.crt tls.crt tls.key"
  test_service vault-service vault-service:local "app data docvault-jobs identity" \
    "corpus_signing_key db_app db_worker oidc_accounts oidc_web s3_app tls_ca tls_vault_service_crt tls_vault_service_key"
  test_service keycloak "$(awk '$1 == "keycloak" { print $3 }' "$work/deploy/images.lock")" "data edge identity" \
    "db_keycloak keycloak_admin oidc_accounts oidc_runner oidc_web tls_ca tls_keycloak_crt tls_keycloak_key"
  test_ports
  test_health_checks
  test_internal_port
  test_issuer
  # Its faults are planted in its own cases, not in compose.yml.
  if [[ -z ${FAULT:-} ]]; then test_tls; fi
  test_create_user
  test_with_java
  test_logs
  test_user_row
  test_tokens
fi
if [[ -z ${FAULT:-} && $red -eq 0 ]]; then
  docker compose down --volumes >/dev/null 2>&1
  plant 's/:?delete .env and run init.sh}/:-}/
    s/"127.0.0.1:844\([34]\):/"844\1:/
    s/^  web:$/&\n    read_only: false/
    s/^    memswap_limit: 1536m/    memswap_limit: 2g/
    s/^      - db_worker$/&\n      - oidc_runner/
    s/^      app: { aliases: \[vault-service.localhost\] }/&\n      edge: {}/
    s/DOCVAULT_UPSTREAM: .*/DOCVAULT_UPSTREAM: vault-service.localhost:9000/
    s/-verify_return_error//
    s/^      DOCVAULT_PACKS_ENABLED: .*/&\n      DOCVAULT_JOBS_PORT: 8445/
    s/^log-level=.*/log-level=WARN/
    /^spi-events-listener/d
    s/^ *echo "Name:/echo "$password" >>TEST-file; &/
    s/^for _ in 1 2 3; do/for _ in 1; do/
    s/user.length != expected/false/
    s/"pkce.code.challenge.method"/"TEST"/' \
    "after a refused random password, create-user.sh takes another one" \
    "a cut input makes no login, and the message says so" \
    "without KC_HOSTNAME nothing starts, and the message has this name" \
    "only web and Keycloak have a port, and only on 127.0.0.1" \
    "another address of this computer has no app and no admin console" \
    "web: the root file system is read-only" \
    "keycloak: the memory has a limit, and there is no swap" \
    "vault-service: it gets only its secrets" \
    "vault-service: it is only in its networks" \
    "vault-service: the health check wants the right name and our CA" \
    "vault-service: the internal port refuses each caller and has no path of the app" \
    "no file holds the password" \
    "stack-tests: AppTest" \
    "stack-tests: LoginTest" \
    "no log names a user after a refused password" \
    "no log names a user after a failed login in the realm of the operator"
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]

#!/usr/bin/env bash
# Tests deploy/local/init.sh in a copy of the committed files. Needs bash, git, openssl and, on
# Linux, Docker and curl. On Windows no Linux container runs in CI, so a small program stands for
# Docker there. Then each planted fault in init.sh must turn the named case red.
# shellcheck disable=SC2016 # The sed commands of the planted faults hold the text "$name".
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
root=$(dirname "$(dirname "$self")")
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
local=$work/repo/deploy/local
services="web=app keycloak=id vault-service=vault-service postgres=postgres s3=s3"
port=18440
cases=0
red=0
windows=no
if [[ $(uname -s) == MINGW* ]]; then windows=yes; fi

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

copy_repository() {
  mkdir -p "$work/repo" "$work/bin"
  git -C "$root" archive HEAD .gitignore .gitattributes deploy | tar -x -C "$work/repo"
  if [[ -n ${FAULT:-} ]]; then
    sed "$FAULT" "$local/init.sh" >"$work/changed"
    if cmp -s "$work/changed" "$local/init.sh"; then
      echo "the planted fault changed nothing"
      exit 3
    fi
    cat "$work/changed" >"$local/init.sh" # keeps the file mode
  fi
  git -C "$work/repo" init -q --object-format=sha256
  git -C "$work/repo" add -A
  git -C "$work/repo" -c user.name=TEST -c user.email=TEST@invalid commit -q -m TEST
}

# Node is a Windows program like docker.exe. So it sees what Git Bash makes of the arguments.
stand_in_for_docker() {
  cat >"$work/bin/docker" <<'SH'
#!/usr/bin/env bash
set -euo pipefail
node -e '
  const args = process.argv.slice(1);
  const good = args[0] === "run" && args.includes("/work") && args.includes("/work:mode=1777,size=1m");
  if (!good) { console.error("docker got changed paths"); process.exit(1); }
' -- "$@"
while [[ $1 != -c ]]; do shift; done
script=$2
shift 3
cd "$(mktemp -d)"
exec bash -c "$script" make_tls "$@"
SH
  chmod +x "$work/bin/docker"
  PATH=$work/bin:$PATH
}

run() { # prints "exit <code>"; the output of the script goes to a file
  local code=0
  "$local/init.sh" >"$work/out" 2>&1 || code=$?
  cat "$work/out" >>"$work/all"
  echo "exit $code"
}

files() { (cd "$local" && find .env secrets -type f | LC_ALL=C sort); }

# Path, content, time and inode of each file.
state() {
  (cd "$local" && files | while read -r file; do
    echo "$(sha256sum "$file") $(stat -c '%Y %i' "$file")"
  done)
}

state_without() { state | grep -v "$1" || true; }

leaks() { # text file: yes if it holds a secret or a line of a key
  (
    cd "$local"
    for file in secrets/*; do
      if [[ -f $file ]]; then cat "$file" && echo; fi
    done
    grep -hv -e '-----' secrets/tls/*.key
  ) | grep . >"$work/values"
  if grep -qF -f "$work/values" "$1"; then echo yes; else echo no; fi
}

expected_files() {
  local entry
  {
    echo .env
    printf 'secrets/%s\n' db_superuser db_migrate db_app db_worker db_logclean db_backup \
      db_keycloak db_keycloak_backup s3_admin s3_app s3_backup s3_backup_read s3_backup_status keycloak_admin oidc_web oidc_runner oidc_accounts \
      corpus_signing_key
    for entry in ca $services; do printf 'secrets/tls/%s\n' "${entry%=*}.crt" "${entry%=*}.key"; done
  } | LC_ALL=C sort
}

# The containers run as the user who ran the script, so this must not be root.
test_root() {
  local code=0
  # shellcheck disable=SC2024 # The output belongs to the normal user.
  sudo "$local/init.sh" >"$work/out" 2>&1 || code=$?
  same "root is refused and no file is made" "exit 1 no" "exit $code $([[ -e $local/secrets || -e $local/.env ]] && echo yes || echo no)"
  sudo rm -rf "$local/secrets" "$local/.env"
}

test_first_run() {
  same "the first run works" "exit 0" "$(run)"
  if [[ $red -gt 0 ]]; then cat "$work/out"; fi
  same "the first run makes all files" "$(expected_files)" "$(files)"
  same "git status shows no secret" "" "$(git -C "$work/repo" status --porcelain)"
  same "each random secret has 64 characters" "" \
    "$(find "$local/secrets" -maxdepth 1 -type f ! -name corpus_signing_key ! -size 64c)"
  same "the corpus key is a key for P-256 with its public key" \
    "$(openssl pkey -in "$local/secrets/corpus_signing_key" -pubout | tr -d '\r') 1 1" \
    "$(corpus_key_part 'PUBLIC KEY') $(corpus_key_part 'PRIVATE KEY' | grep -c 'BEGIN PRIVATE KEY') $(openssl pkey -in "$local/secrets/corpus_signing_key" -noout -text | grep -c 'NIST CURVE: P-256')"
  same "each secret is different" "" "$(cd "$local/secrets" && find . -maxdepth 1 -type f -exec sha256sum {} + | cut -d' ' -f1 | sort | uniq -d)"
  same ".env has the names of .env.example" "$(grep -oE '^[A-Z_]+=' "$local/.env.example")" "$(grep -oE '^[A-Z_]+=' "$local/.env")"
  same ".env.example has no value" "" "$(grep -E '^[^#]*=.' "$local/.env.example" || true)"
  same ".env has no empty value" "" "$(grep -E '=$' "$local/.env" || true)"
  same ".env names the user who ran the script" "$(id -u) $(id -g)" "$(sed -nE 's/^DOCVAULT_[UG]ID=//p' "$local/.env" | xargs)"
  if [[ $windows == no ]]; then
    same "all files have the mode 600" "600" "$(cd "$local" && files | xargs stat -c %a | sort -u)"
    same "the folders have the mode 700" "700" "$(stat -c %a "$local/secrets" "$local/secrets/tls" | sort -u)"
  fi
}

corpus_key_part() { # type of the block
  tr -d '\r' <"$local/secrets/corpus_signing_key" | sed -n "/BEGIN $1/,/END $1/p"
}

test_more_runs() {
  local before ca old
  before=$(state)
  same "a second run works" "exit 0" "$(run)"
  same "a second run changes no file" "$before" "$(state)"

  old=$(cat "$local/secrets/db_app")
  rm "$local/secrets/db_app"
  before=$(state)
  same "a missing secret is made" "exit 0" "$(run)"
  same "a missing secret: the file is there" "$(expected_files)" "$(files)"
  same "a missing secret gets a new value" new "$([[ $(cat "$local/secrets/db_app") == "$old" ]] && echo old || echo new)"
  same "a missing secret: no other file changes" "$before" "$(state_without secrets/db_app)"

  old=$(cat "$local/secrets/corpus_signing_key")
  rm "$local/secrets/corpus_signing_key"
  before=$(state)
  same "a missing corpus key is made" "exit 0" "$(run)"
  same "a missing corpus key gets a new value" new "$([[ $(cat "$local/secrets/corpus_signing_key") == "$old" ]] && echo old || echo new)"
  same "a missing corpus key: no other file changes" "$before" "$(state_without secrets/corpus_signing_key)"

  rm "$local/secrets/tls/web.crt" "$local/secrets/tls/web.key"
  before=$(state)
  same "a missing certificate is made" "exit 0" "$(run)"
  same "a missing certificate: both files are there" "$(expected_files)" "$(files)"
  same "a missing certificate: no other file changes" "$before" "$(state_without secrets/tls/web)"

  echo "TEST_NAME=TEST-value" >"$local/.env"
  before=$(state)
  same "a changed .env is accepted" "exit 0" "$(run)"
  same "a changed .env stays" "$before" "$(state)"

  ca=$(cat "$local/secrets/tls/ca.key")
  rm "$local/secrets/tls/web.key"
  before=$(state)
  same "a certificate without its key stops the script" "exit 1" "$(run)"
  same "a certificate without its key: the text names both files" 1 "$(grep -c 'web.key is missing.*web.crt' "$work/out")"
  same "a certificate without its key: no file changes" "$before" "$(state)"
  rm "$local/secrets/tls/web.crt" "$local/secrets/tls/ca.key"
  before=$(state)
  same "a new certificate without the CA key stops the script" "exit 1" "$(run)"
  same "a new certificate without the CA key: no file changes" "$before" "$(state)"
  mv "$local/secrets/tls/ca.crt" "$work/ca.crt"
  before=$(state)
  same "a missing CA with old certificates stops the script" "exit 1" "$(run)"
  same "a missing CA with old certificates: no file changes" "$before" "$(state)"
  mv "$work/ca.crt" "$local/secrets/tls/ca.crt"
  (umask 077 && printf '%s\n' "$ca" >"$local/secrets/tls/ca.key")
  same "the certificate is made again" "exit 0" "$(run)"

  rm "$local/secrets/tls/ca.key"
  same "without the CA key the script works when nothing is missing" "exit 0" "$(run)"
  same "a deleted CA key is not made again" no "$([[ -e $local/secrets/tls/ca.key ]] && echo yes || echo no)"
  (umask 077 && printf '%s\n' "$ca" >"$local/secrets/tls/ca.key")
}

test_output() {
  same "no secret is in the output" no "$(leaks "$work/all")"
  cp "$work/all" "$work/planted"
  cat "$local/secrets/oidc_web" >>"$work/planted"
  same "a planted secret is found" yes "$(leaks "$work/planted")"
  cp "$work/all" "$work/planted"
  sed -n 2p "$local/secrets/tls/s3.key" >>"$work/planted"
  same "a planted line of a key is found" yes "$(leaks "$work/planted")"
}

test_certificates() {
  local tls=$local/secrets/tls entry name day=86400
  openssl x509 -in "$tls/ca.crt" -noout -text >"$work/ca.txt"
  same "the CA permits only localhost names" 1 "$(grep -A2 'Name Constraints: critical' "$work/ca.txt" | grep -c 'DNS:localhost')"
  same "the CA cannot make another CA" 1 "$(grep -c 'CA:TRUE, pathlen:0' "$work/ca.txt")"
  for entry in ca $services; do
    name=${entry%=*}
    same "$name lives 1 year" "yes no" "$(lives "$tls/$name.crt" $((364 * day))) $(lives "$tls/$name.crt" $((366 * day)))"
  done
  for entry in $services; do
    name=${entry%=*}
    same "$name has a good certificate" "$name.crt: OK" \
      "$(cd "$tls" && openssl verify -CAfile ca.crt -purpose sslserver -verify_hostname "${entry#*=}.localhost" "$name.crt" 2>&1 | tr -d '\r')"
    same "$name has its own key" "$(openssl pkey -in "$tls/$name.key" -pubout)" "$(openssl x509 -in "$tls/$name.crt" -noout -pubkey)"
  done
}

lives() { # certificate, seconds
  if openssl x509 -in "$1" -noout -checkend "$2" >/dev/null; then echo yes; else echo no; fi
}

# A real server with this certificate, and curl as the client that trusts only the CA.
client() { # host, certificate without its ending
  local code=0 server tries=0
  openssl s_server -accept "127.0.0.1:$port" -cert "$2.crt" -key "$2.key" -www >/dev/null 2>&1 &
  server=$!
  until (exec 3<>"/dev/tcp/127.0.0.1/$port") 2>/dev/null; do
    tries=$((tries + 1))
    if [[ $tries -gt 50 ]]; then break; fi
    sleep 0.1
  done
  curl -sS --max-time 10 --noproxy '*' --cacert "$local/secrets/tls/ca.crt" \
    --resolve "$1:$port:127.0.0.1" -o /dev/null "https://$1:$port/" 2>"$work/curl" || code=$?
  kill "$server"
  wait "$server" 2>/dev/null || true
  echo "$code $(grep -oE '(permitted|excluded) subtree violation' "$work/curl" || true)"
}

foreign_certificate() { # file name, name of the certificate
  cat >"$work/foreign.cnf" <<CNF
[req]
distinguished_name = dn
x509_extensions = service
prompt = no
[dn]
CN = TEST-foreign
[service]
basicConstraints = critical, CA:FALSE
subjectAltName = $2
CNF
  openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out "$work/$1.key"
  openssl req -x509 -new -key "$work/$1.key" -config "$work/foreign.cnf" -days 1 \
    -CA "$local/secrets/tls/ca.crt" -CAkey "$local/secrets/tls/ca.key" -out "$work/$1.crt"
}

test_client() {
  local entry
  for entry in $services; do
    port=$((port + 1))
    same "a client accepts ${entry#*=}.localhost" "0 " "$(client "${entry#*=}.localhost" "$local/secrets/tls/${entry%=*}")"
  done
  foreign_certificate inside DNS:test.localhost
  port=$((port + 1))
  same "a client accepts another localhost name of this CA" "0 " "$(client test.localhost "$work/inside")"
  foreign_certificate outside DNS:test.example
  port=$((port + 1))
  same "a client refuses a name outside localhost" "60 permitted subtree violation" "$(client test.example "$work/outside")"
  foreign_certificate address IP:127.0.0.1
  port=$((port + 1))
  same "a client refuses an address" "60 excluded subtree violation" "$(client 127.0.0.1 "$work/address")"
}

image() { awk -v name="$1" '$1 == name { print $3 }' "$work/repo/deploy/images.lock"; }

# Names like postgres.localhost must lead to the other container, not back to the own one.
test_names_in_containers() {
  local net=TEST-init-$$ server address
  docker network create --internal "$net" >/dev/null
  server=$(docker run -d --rm --network "$net" --network-alias postgres.localhost \
    --entrypoint sleep "$(image postgres)" 120)
  address=$(docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$server")
  same "a container has an address" yes "$([[ $address == *.*.*.* ]] && echo yes || echo no)"
  same "glibc finds postgres.localhost in the container network" "$address" \
    "$(docker run --rm --network "$net" --entrypoint getent "$(image postgres)" ahosts postgres.localhost | awk 'NR == 1 { print $1 }')"
  same "musl finds postgres.localhost in the container network" "$address" \
    "$(docker run --rm --network "$net" "$(image alpine)" ping -c 1 postgres.localhost | sed -n '1s/.*(\([0-9.]*\)).*/\1/p')"
  docker kill "$server" >/dev/null
  docker network rm "$net" >/dev/null || true
}

plant() { # title of the case that must turn red, sed command for init.sh
  local out code=0
  out=$(FAULT=$2 "$self" 2>&1) || code=$?
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out"; then
    same "planted fault: $1" found found
  else
    same "planted fault: $1" found "not found, exit $code"
  fi
}

copy_repository
if [[ $windows == yes ]]; then stand_in_for_docker; else test_root; fi
test_first_run
if [[ $red -eq 0 ]]; then
  test_more_runs
  test_output
  test_certificates
  if [[ $windows == no ]]; then test_client; fi
fi
if [[ -z ${FAULT:-} && $red -eq 0 ]]; then
  if [[ $windows == yes ]]; then
    plant "the first run works" 's/MSYS_NO_PATHCONV=1 //'
  else
    test_names_in_containers
    plant "root is refused and no file is made" '/not as root/d'
    plant "all files have the mode 600" 's/^umask 077/umask 022/'
    plant "a client refuses a name outside localhost" 's/^nameConstraints.*//'
    plant "a client refuses an address" 's/, excluded;IP:[^,]*//g'
  fi
  plant ".env names the user who ran the script" 's/^DOCVAULT_UID=.*/DOCVAULT_UID=999/'
  plant "git status shows no secret" 's/secrets\//keys\//g'
  plant "a second run changes no file" '/if \[ -e "secrets\/$name" \]/d;s/^set -o noclobber.*//'
  plant "the corpus key is a key for P-256 with its public key" 's/cat private.pem public.pem/cat private.pem/'
  plant "a missing secret gets a new value" 's/value=$(od.*/value=$(printf %s "$name" | sha256sum | cut -c1-64)/'
  plant "a changed .env stays" '/if \[ -e .env \]/d;s/^set -o noclobber.*//'
  plant "no secret is in the output" 's/echo "made secrets\/$name"/echo "$value"/'
  plant "web lives 1 year" 's/-days 365 -out "$name.crt"/-days 3650 -out "$name.crt"/'
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]

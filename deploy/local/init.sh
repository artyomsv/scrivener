#!/usr/bin/env bash
# First start of the local stack (docs/spec/09-build-deploy-operate.md, sections 8 and 10.2).
# Makes the local CA, the certificates, the random secrets and .env. It makes only what is missing
# and never changes a file. It prints names of files, never a value.
set -euo pipefail
umask 077
cd "$(dirname "$0")"

# File name and host name. The CA may sign only localhost names, so each service has one.
services=(
  web=app.localhost
  keycloak=id.localhost
  vault-service=vault-service.localhost
  postgres=postgres.localhost
  s3=s3.localhost
)
secrets=(
  db_superuser db_migrate db_app db_worker db_logclean db_backup db_keycloak
  db_keycloak_backup s3_admin s3_app s3_backup s3_backup_read s3_backup_status keycloak_admin oidc_web
  oidc_runner oidc_accounts
)

fail() {
  echo "init.sh: $*" >&2
  exit 1
}

# Runs in the container, in a folder in memory. Reads the CA as a tar file, or an empty one, and
# writes the new files as a tar file.
make_tls() {
  set -euo pipefail
  umask 077
  local made=() service name host
  tar -xf -
  if [ ! -f ca.crt ]; then
    cat >ca.cnf <<'CNF'
[req]
distinguished_name = dn
x509_extensions = ca
prompt = no
[dn]
CN = Local CA, only for localhost names
[ca]
basicConstraints = critical, CA:TRUE, pathlen:0
keyUsage = critical, keyCertSign, cRLSign
subjectKeyIdentifier = hash
nameConstraints = critical, permitted;DNS:localhost, excluded;IP:0.0.0.0/0.0.0.0, excluded;IP:0:0:0:0:0:0:0:0/0:0:0:0:0:0:0:0
CNF
    openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out ca.key
    openssl req -x509 -new -key ca.key -config ca.cnf -days 365 -out ca.crt
    made+=(ca.crt ca.key)
  fi
  for service in "$@"; do
    name=${service%%=*}
    host=${service#*=}
    cat >service.cnf <<CNF
[req]
distinguished_name = dn
x509_extensions = service
prompt = no
[dn]
CN = $host
[service]
basicConstraints = critical, CA:FALSE
keyUsage = critical, digitalSignature
extendedKeyUsage = serverAuth
subjectKeyIdentifier = hash
authorityKeyIdentifier = keyid
subjectAltName = DNS:$host, DNS:localhost
CNF
    openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out "$name.key"
    openssl req -x509 -new -key "$name.key" -CA ca.crt -CAkey ca.key -config service.cnf \
      -days 365 -out "$name.crt"
    made+=("$name.crt" "$name.key")
  done
  tar -cf - "${made[@]}"
}

# Runs in the container. Writes the two halves of the key as one text. A person does the same for
# another stage (part 09, section 12.2).
make_corpus_key() {
  set -euo pipefail
  umask 077
  openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out private.pem
  openssl pkey -in private.pem -pubout -out public.pem
  cat private.pem public.pem
}

# True if the certificate and its key exist. One without the other needs a person.
has_pair() {
  local crt=secrets/tls/$1.crt key=secrets/tls/$1.key
  if [ -e "$crt" ] && [ -e "$key" ]; then return 0; fi
  if [ -e "$crt" ]; then fail "$key is missing. Delete $crt too, then run again"; fi
  if [ -e "$key" ]; then fail "$crt is missing. Delete $key too, then run again"; fi
  return 1
}

# No folder is mounted, so this works with every path. Docker would keep the output, with the
# keys in it, in a log file; the log driver "none" stops that.
run_in_container() { # function of this script, its words
  local image
  image=$(awk '$1 == "postgres" { print $3 }' ../images.lock) # it holds openssl
  MSYS_NO_PATHCONV=1 docker run --rm -i --log-driver none --network none --read-only \
    --cap-drop ALL --security-opt no-new-privileges --user 65534:65534 \
    --tmpfs /work:mode=1777,size=1m --workdir /work --entrypoint bash "$image" \
    -c "$(declare -f "$1"); $1 \"\$@\"" "$@"
}

add_certificates() {
  local missing=() ca=() service file
  for service in "${services[@]}"; do
    has_pair "${service%%=*}" || missing+=("$service")
  done
  # The key of the CA is needed only for a new certificate. A careful person may delete it.
  if [ ${#missing[@]} -eq 0 ] && [ -e secrets/tls/ca.crt ]; then return 0; fi
  if has_pair ca; then
    ca=(ca.crt ca.key)
  elif [ ${#missing[@]} -lt ${#services[@]} ]; then
    fail "the CA is missing, and the certificates need it. Delete secrets/tls, then run again"
  fi
  tar -C secrets/tls -cf - -T /dev/null "${ca[@]}" | run_in_container make_tls "${missing[@]}" |
    tar -C "$new" -xf -
  for file in "$new"/*; do
    mv -n "$file" secrets/tls/
    echo "made secrets/tls/${file##*/}"
  done
}

add_secrets() {
  local name value
  for name in "${secrets[@]}"; do
    if [ -e "secrets/$name" ]; then continue; fi
    value=$(od -An -v -N32 -tx1 /dev/urandom | tr -d ' \n')
    [ ${#value} -eq 64 ] || fail "no random numbers"
    printf '%s' "$value" >"secrets/$name"
    echo "made secrets/$name"
  done
}

add_corpus_key() {
  if [ -e secrets/corpus_signing_key ]; then return 0; fi
  run_in_container make_corpus_key </dev/null >"$new/corpus_signing_key"
  mv -n "$new/corpus_signing_key" secrets/
  echo "made secrets/corpus_signing_key"
}

add_env() {
  if [ -e .env ]; then return 0; fi
  cat >.env <<ENV
DOCVAULT_PUBLIC_ORIGIN=https://app.localhost:8443
DOCVAULT_PUBLIC_HOST=app.localhost
DOCVAULT_PUBLIC_HOST_PORT=app.localhost:8443
KC_HOSTNAME=https://id.localhost:8444
DOCVAULT_BUCKET_VAULT=vault
DOCVAULT_BUCKET_CONTROL=control
DOCVAULT_POSTGRES_VOLUME=postgres-data
DOCVAULT_UID=$(id -u)
DOCVAULT_GID=$(id -g)
ENV
  echo "made .env"
}

# The containers run as this user (section 10.1), and PostgreSQL does not start as root.
[ "$(id -u)" -ne 0 ] || fail "run it as a normal user, not as root"

mkdir -p secrets/tls
new=$(mktemp -d secrets/new.XXXXXX)
trap 'rm -rf "$new"' EXIT
set -o noclobber # ">" refuses to write over a file
add_certificates
add_secrets
add_corpus_key
add_env
echo "init.sh: all files are there. Files that existed were not changed."

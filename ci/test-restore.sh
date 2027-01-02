#!/usr/bin/env bash
# A whole restore of the local stack as in the runbook R03: a person fills a vault, the backup job runs twice, and
# deploy/ops/restore.sh brings the first backup into empty databases and buckets. Then the same person logs in again
# (docs/spec/09-build-deploy-operate.md, section 21). Between the steps each stop of the script is tried.
# The module stack-tests plays the person: RestoreBeforeTest and RestoreAfterTest.
# ci/restore-cases.sh and ci/restore-check-cases.sh have the cases. Needs Linux with Docker, bash, git, jq, sudo, the JDK and the images of
# ci/build.sh. Not as root.
# shellcheck disable=SC2016 # Texts for the shell in the container.
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
work=$(mktemp -d)
local=$work/deploy/local
export COMPOSE_PROJECT_NAME=docvault-restore
export COMPOSE_FILE=$local/compose.yml
cases=0
red=0

clean_up() {
  docker rm --force --volumes "$dump_name" >/dev/null 2>&1 || true
  if [[ -f $local/.env ]]; then docker compose --profile '*' down --volumes >/dev/null 2>&1 || true; fi
  docker volume rm "${COMPOSE_PROJECT_NAME}_postgres-data" "${COMPOSE_PROJECT_NAME}_postgres-data-1" >/dev/null 2>&1 || true
  rm -rf "$work"
}

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

wait_for() { # seconds, command
  local end=$((SECONDS + $1))
  shift
  until "$@" >/dev/null 2>&1; do
    if ((SECONDS >= end)); then return 1; fi
    sleep 0.5
  done
}

# It has the search for an opened dump.
# shellcheck source=ci/dump-stream-cases.sh
. "$root/ci/dump-stream-cases.sh"
# shellcheck source=ci/restore-cases.sh
. "$root/ci/restore-cases.sh"
# shellcheck source=ci/restore-check-cases.sh
. "$root/ci/restore-check-cases.sh"
trap clean_up EXIT

sql() { # database. The statements are the input
  docker compose exec -T postgres bash -c 'PGPASSWORD=$(cat /run/secrets/db_superuser) exec psql -X -q -w -At -v ON_ERROR_STOP=1 \
    "host=postgres.localhost user=postgres dbname=$1 sslmode=verify-full sslrootcert=/run/secrets/tls_ca"' psql "$1" 2>&1
}

# A command of rclone as in R02, section 6. "s3:" is the storage with the key admin. With "planted" the files of this
# folder are in /planted.
storage() {
  local folder=()
  if [[ -n ${planted:-} ]]; then folder=(-v "$planted:/planted:ro"); fi
  docker compose run --rm --no-deps -T "${folder[@]}" db-init bash -euc '
    export RCLONE_CONFIG_S3_TYPE=s3 RCLONE_CONFIG_S3_PROVIDER=SeaweedFS RCLONE_CONFIG_S3_ENDPOINT=$DOCVAULT_S3_ENDPOINT
    export RCLONE_CONFIG_S3_ACCESS_KEY_ID=admin RCLONE_CONFIG_S3_SECRET_ACCESS_KEY=$(cat /run/secrets/s3_admin)
    exec rclone --s3-no-check-bucket "$@"' rclone "$@" 2>"$work/storage-messages"
}

up() { # service... Prints yes when they work
  if timeout --kill-after 10 420 docker compose up --detach --wait "$@" >"$work/up" 2>&1; then
    echo yes
  else
    tail -n 20 "$work/up" >&2
    docker compose logs --no-color --tail 40 >&2
    echo no
  fi
}

# The class must have a result, and it must be a good one.
play() { # before or after, class
  local results=$root/stack-tests/build/test-results/testStack
  rm -rf "$results"
  (cd "$root" && ./gradlew :stack-tests:testStack "-PstackFolder=$local" "-PrestoredStack=$COMPOSE_PROJECT_NAME:$1" --console=plain) \
    >"$work/gradle" 2>&1 || true
  if grep -qE '<testsuite .*tests="[1-9][0-9]*" skipped="0" failures="0" errors="0"' "$results/TEST-docvault.stack.$2.xml" 2>/dev/null; then
    echo passed
  else
    tail -n 60 "$work/gradle" >&2
    echo failed
  fi
}

# One line of what RestoreBeforeTest wrote down
noted() { sed -n "s/^$1=//p" "$local/TEST-restore"; }

# ci/build.sh has taken docs/ away from this folder, so the runbook comes from Git too.
git -C "$root" archive HEAD deploy docs/runbooks/R03-restore.md | tar -x -C "$work"
"$local/init.sh" >/dev/null
# Only the backup needs it, and RestoreBeforeTest writes the real one.
echo TEST >"$local/secrets/backup_recipient"
filled=no
same "the stack starts" yes "$(up web)"
if [[ $red -eq 0 ]]; then
  prepare_old_database
  (umask 077 && "$local/create-user.sh" TEST-restore >"$local/login")
  same "a person fills a vault, deletes documents, and the backup job runs twice" passed "$(play before RestoreBeforeTest)"
  if [[ $red -eq 0 ]]; then filled=yes; fi
fi
if [[ $filled == yes ]]; then
  test_restore
  same "the same person logs in, opens the vault with the old code, and the deleted documents are gone" passed \
    "$(play after RestoreAfterTest)"
  test_next_backup
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]

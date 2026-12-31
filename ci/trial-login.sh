#!/usr/bin/env bash
# Trial, never merge. <rounds> <old|new: with or without the pause> <slow|normal: the threads that count failures>
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
work=$(mktemp -d)
local=$work/deploy/local
export COMPOSE_PROJECT_NAME=docvault-stack COMPOSE_FILE=$local/compose.yml
git -C "$root" archive HEAD deploy | tar -x -C "$work"
"$local/init.sh" >/dev/null
timeout 420 docker compose up --detach >"$work/up" 2>&1 || { tail -40 "$work/up"; docker compose logs --tail 60; exit 1; }
if [[ $2 == old ]]; then
  sed -i '/^            untilTheFailureIsCounted();$/d; /private static void untilTheFailureIsCounted/s/^/    @SuppressWarnings("unused")\n/' "$root/stack-tests/src/test/java/docvault/stack/LoginTest.java"
  git -C "$root" diff --stat -- stack-tests
fi
make_users() { # file, word, count
  local i
  : >"$local/$1"
  for ((i = 1; i <= $3; i++)); do
    "$local/create-user.sh" "TEST-$2-$i" >"$work/one"
    echo "TEST-$2-$i $(sed -n 's/^Password: //p' "$work/one")" >>"$local/$1"
  done
}
java_test() { # filter
  (cd "$root" && ./gradlew :stack-tests:testStack --rerun --tests "$1" "-PstackFolder=$local" --console=plain) >"$work/gradle" 2>&1
}
events() {
  docker compose exec -T postgres bash -c 'PGPASSWORD=$(cat /run/secrets/db_superuser) exec psql -X -q -w -At "host=postgres.localhost user=postgres dbname=keycloak sslmode=verify-full sslrootcert=/run/secrets/tls_ca" -c "SELECT type, error, count(*) FROM event_entity WHERE error IS NOT NULL OR type LIKE '"'USER_DIS%'"' GROUP BY 1,2 ORDER BY 1,2"' </dev/null || true
}
# Linux gives the threads that count failures only 1 ms of time in each <period>. Keycloak is not changed.
slow() { # period in microseconds
  local group task name id
  id=$(docker compose ps --quiet keycloak)
  group=/sys/fs/cgroup$(cut -d : -f 3 "/proc/$(docker inspect -f '{{.State.Pid}}' "$id")/cgroup")
  sudo mkdir "$group/slow"
  echo threaded | sudo tee "$group/slow/cgroup.type"
  echo +cpu | sudo tee "$group/cgroup.subtree_control"
  echo "1000 $1" | sudo tee "$group/slow/cpu.max"
  # It uses the time of the same small group, so each count has to wait for its turn.
  docker compose exec --detach keycloak bash -c 'while :; do :; done # TEST-hog'
  sleep 1
  echo "$(pgrep -f 'TEST-ho[g]' | tail -1)" | sudo tee "$group/slow/cgroup.threads"
  while :; do
    for task in "/proc/$(docker inspect -f '{{.State.Pid}}' "$id")"/task/* $(for one in $(cat "$group/cgroup.procs"); do echo "/proc/$one/task/"*; done); do
      name=$(cat "$task/comm" 2>/dev/null) || continue
      if [[ $name == kc-bruteforce* ]]; then echo "${task##*/}" | sudo tee "$group/slow/cgroup.threads" >/dev/null || true; fi
    done
    echo "$(wc -l <"$group/slow/cgroup.threads") slow threads, $(grep nr_throttled "$group/slow/cpu.stat")" >"$work/slow"
    sleep 5
  done
}
make_users warm warm 40
if [[ $3 != normal ]]; then
  slow "$3" &
  slower=$!
fi
java_test '*LoginRaceTest.warm' || tail -40 "$work/gradle"
echo "== right password directly after a wrong one: $(wc -l <"$local/warm-race"), refused at first: $(grep -vc 'tries=1 ' "$local/warm-race" || true)"
grep -v 'tries=1 ' "$local/warm-race" | sed 's/.*last-refused-sent-us=//' | sort -n | tail -5 || true
rm "$local/warm"
events
good=0 bad=0
for ((round = 1; round <= $1; round++)); do
  "$local/create-user.sh" "TEST-round-$round" >"$local/login" </dev/null
  if java_test '*.LoginTest'; then
    good=$((good + 1))
  else
    bad=$((bad + 1))
    echo "round $round:"
    grep -E 'LoginTest >|AssertionFailed|LoginTest.java|tests completed|error:|went wrong' "$work/gradle" || tail -20 "$work/gradle"
  fi
  results=$(grep -ho '<testsuite [^>]*' "$root"/stack-tests/build/test-results/testStack/TEST-docvault.stack.LoginTest.xml | grep -oE '(tests|skipped|failures|errors)="[0-9]+"' | xargs)
  if ((round % 10 == 1)); then echo "round $round: $results"; fi
done
cat "$work/slow" || true
echo "== LoginTest: $good green, $bad red of $1 rounds"
events
if [[ -n ${slower:-} ]]; then kill "$slower"; fi
docker compose down --volumes >/dev/null 2>&1 || true
if [[ $2 == new ]]; then [[ $bad -eq 0 && $good -eq $1 ]]; fi

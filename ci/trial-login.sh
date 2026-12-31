#!/usr/bin/env bash
# Trial, never merge. <users> <load processes>
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
work=$(mktemp -d)
local=$work/deploy/local
export COMPOSE_PROJECT_NAME=docvault-stack COMPOSE_FILE=$local/compose.yml
git -C "$root" archive HEAD deploy | tar -x -C "$work"
sed -i 's/^log-level=.*/log-level=WARN,org.keycloak.services.managers:DEBUG,org.keycloak.events:DEBUG/' "$work/deploy/keycloak/start.sh"
"$local/init.sh" >/dev/null
timeout 420 docker compose up --detach >"$work/up" 2>&1 || { tail -40 "$work/up"; docker compose logs --tail 60; exit 1; }
make_users() { # file, word, count
  local i
  : >"$local/$1"
  for ((i = 1; i <= $3; i++)); do
    "$local/create-user.sh" "TEST-$2-$i" >"$work/one"
    echo "TEST-$2-$i $(sed -n 's/^Password: //p' "$work/one")" >>"$local/$1"
  done
}
java_test() { # method
  (cd "$root" && ./gradlew :stack-tests:testStack --rerun --tests "*LoginRaceTest.$1" "-PstackFolder=$local" --console=plain) >"$work/gradle" 2>&1 || tail -40 "$work/gradle"
}
make_users warm warm 100
make_users all cold "$1"
for ((i = 0; i < $2; i++)); do (exec timeout 2400 sh -c 'while :; do :; done') & done
java_test warm
echo "== warm: $(wc -l <"$local/warm-race"), refused at first: $(grep -vc 'tries=1 ' "$local/warm-race" || true)"
grep -v 'tries=1 ' "$local/warm-race" || true
rm "$local/warm"
echo "== cold"
while read -r line <&9; do
  docker compose restart keycloak >/dev/null 2>&1
  timeout 200 docker compose up --detach --wait keycloak >/dev/null 2>&1 || echo "not healthy"
  echo "$line" >"$local/logins"
  java_test measure
  cat "$local/race"
done 9<"$local/all"
echo "== log"
docker compose logs --no-color --no-log-prefix keycloak | grep -E 'notBefore|quick|user_temporarily_disabled|DISABLED' | sed -E 's/, (ipAddress|clientId|redirect_uri|code_id|authSession[A-Za-z]*|response_[a-z]*|auth_[a-z]*)="[^"]*"//g' | cut -c1-330 || true
echo "== events"
docker compose exec -T postgres bash -c 'PGPASSWORD=$(cat /run/secrets/db_superuser) exec psql -X -q -w -At "host=postgres.localhost user=postgres dbname=keycloak sslmode=verify-full sslrootcert=/run/secrets/tls_ca" -c "SELECT type, error, count(*) FROM event_entity GROUP BY 1,2 ORDER BY 1,2"' || true
docker compose down --volumes >/dev/null 2>&1 || true

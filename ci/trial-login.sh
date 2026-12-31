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
for ((i = 1; i <= $1; i++)); do
  "$local/create-user.sh" "TEST-race-$i" >"$work/one"
  echo "TEST-race-$i $(sed -n 's/^Password: //p' "$work/one")" >>"$local/logins"
done
echo "users: $(wc -l <"$local/logins")"
for ((i = 0; i < $2; i++)); do (exec timeout 1200 sh -c 'while :; do :; done') & done
(cd "$root" && ./gradlew :stack-tests:testStack --tests '*LoginRaceTest' "-PstackFolder=$local" --console=plain) | tail -30 || true
echo "== race"
cat "$local/race"
echo "== log"
docker compose logs --no-color --no-log-prefix keycloak | grep -E 'num failures|deltaTime|waitSeconds|notBefore|quick|clearing|LOGIN|DISABLED' | sed -E 's/, (ipAddress|clientId|redirect_uri|code_id|authSession[A-Za-z]*|response_[a-z]*|auth_[a-z]*)="[^"]*"//g' | cut -c1-330 || true
echo "== events"
docker compose exec -T postgres bash -c 'PGPASSWORD=$(cat /run/secrets/db_superuser) exec psql -X -q -w -At "host=postgres.localhost user=postgres dbname=keycloak sslmode=verify-full sslrootcert=/run/secrets/tls_ca" -c "SELECT type, error, count(*) FROM event_entity GROUP BY 1,2 ORDER BY 1,2"' || true
docker compose down --volumes >/dev/null 2>&1 || true

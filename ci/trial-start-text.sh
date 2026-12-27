#!/usr/bin/env bash
# Trial only, never on master: the start in each browser, and the browser test with a planted fault.
set -uo pipefail
folder=$1
ca=$folder/deploy/local/secrets/tls/ca.crt
export COMPOSE_FILE=$folder/deploy/local/compose.yml:$folder/deploy/local/compose.e2e.yml
work=$(mktemp -d)
red=0
tests() { ci/browser-tests.sh "$ca" --reporter list "$@" tests/start/startHelp.spec.ts tests/start/startStill.spec.ts; }
tests --project pr --repeat-each 10 && echo "TRIAL chromium green" || { red=1; echo "TRIAL chromium RED"; }
for browser in webkit firefox; do
  E2E_BROWSER=$browser tests --project "full-$browser" --repeat-each 5 && echo "TRIAL $browser green" || { red=1; echo "TRIAL $browser RED"; }
done
echo 'services: { web: { image: "test-web:local" } }' >"$work/image.yml"
sed -i 's/const isWaiting = !isOff && !hasStartScreen;/const isWaiting = false;/' ui/src/app/AppLayout.tsx
git diff --quiet -- ui/src/app/AppLayout.tsx && { echo "TRIAL browser fault: NOT PLANTED"; exit 1; }
(cd ui && npx vite build --outDir "$work/ui" >/dev/null 2>&1) || { echo "TRIAL browser fault: no build"; exit 1; }
docker buildx build --quiet --load --network none --tag test-web:local --file - "$work" >/dev/null \
  <<<$'FROM web:local\nCOPY --chown=0:0 --chmod=u=rwX,go=rX ui /srv/ui' || exit 1
COMPOSE_FILE=$COMPOSE_FILE:$work/image.yml docker compose up --detach --wait --wait-timeout 300 --no-deps web >/dev/null 2>&1
sleep 5
if tests --project pr >"$work/log" 2>&1; then echo "TRIAL browser fault: NOT SEEN"; red=1; else
  echo "TRIAL browser fault isWaiting always false: red"; grep -E '^ +[✘✓]' "$work/log" | sed 's/^/TRIAL   /' | cut -c1-170; fi
exit "$red"

#!/usr/bin/env bash
# T-UIX-02 in the real stack: starts deploy/local/compose.yml with the overlay compose.e2e.yml and runs
# the browser tests with the tags @serial and @pr (part 11, sections 7.1 and 7.6). Before that, two planted faults in
# the image "web", a page that does not start and an inline script, must make the set red. And a red test
# with a login must leave no secret in the reports; with the trace switched on, the guard must find one.
#
#   ci/browser-set.sh --start | --faults <new folder>
#   ci/browser-set.sh [--open-vaults] [--part <number>] <new folder>
#
# --start ends when the stack runs. It starts no browser.
# --faults ends after the planted faults in "web" and in the reports of a login. The job component-page does it.
# --part runs only the tests of this part, see ci/browser-set.mjs, and not the planted faults of --faults.
# Part 2 also runs the tests with @serial and the 12 red tests of --open-vaults. Without this word all of it
# runs here, as in the full run. The new folder gets "ran" with the reports for the comparison of the parts.
# --open-vaults also runs 12 red tests with a vault. They must not fill the service; when they keep their
# vaults, only 8 of them get one. In the full run, and when a file of this proof changes (ci/changes.paths).
# The new folder keeps the secrets of the stack in deploy/local/secrets, for ci/report-guard.sh and
# ci/repeat-browser-tests.sh. The stack still runs at the end. To stop it:
#   docker compose --project-name docvault-e2e down --volumes
# The pictures and reports are in e2e/test-results. If design/reference is missing, it comes back from
# the commit. Needs the images of ci/build.sh, Linux with Docker and buildx, Node, certutil, git, ip and
# jq. The ports 8443 and 8444 must be free. Not as root.
set -euo pipefail
cd "$(dirname "$0")/.."

export NO_COLOR=1
# Measured on a machine with 4 cores (part 11, section 7.3). A fourth one leaves no free core.
WORKERS=3
only_start=no
only_faults=no
open_vaults=no
part=""
case ${1:-} in
  --start) only_start=yes ;;
  --faults) only_faults=yes ;;
  --open-vaults) open_vaults=yes ;;
esac
if [[ $only_start$only_faults$open_vaults != nonono ]]; then shift; fi
if [[ ${1:-} == --part && $# -ge 2 ]]; then
  part=${2:-none}
  shift 2
fi
[[ $# -eq 1 && $1 != --* && $part =~ ^[12]?$ && ($only_faults == no || -z $part) ]] || {
  echo "usage: $0 [--start | --faults | --open-vaults] [--part <1 or 2>] <new folder>" >&2
  echo "--faults has no part" >&2
  exit 2
}
mkdir -p "$1"
ran=$(realpath -- "$1")/ran
local=$(realpath -- "$1")/deploy/local
ca=$local/secrets/tls/ca.crt
work=$(mktemp -d)
copy=$work/copy
trap 'rm -rf "$work"' EXIT

fail() {
  echo "FAIL $1" >&2
  exit 1
}

settings() { # overlay or nothing. All that Compose starts, without the project name and the checks
  local files=(--file "$local/compose.yml")
  if [[ $# -gt 0 ]]; then files+=(--file "$1"); fi
  docker compose --project-name test "${files[@]}" config --format json | jq -S 'del(.services[].healthcheck)'
}

same_stack() { # overlay
  settings >"$work/without"
  settings "$1" >"$work/with"
  cmp -s "$work/without" "$work/with"
}

# There is no second stack and no switch for tests in the product (part 11, section 7.1).
test_overlay() {
  same_stack "$local/compose.e2e.yml" || fail "the overlay changes more than the name and the health checks"
  sed 's/^  web:$/&\n    environment: { TEST: "on" }/' "$local/compose.e2e.yml" >"$work/overlay.yml"
  ! same_stack "$work/overlay.yml" || fail "a switch in the overlay was not found"
  echo "ok   the overlay changes only the name and the health checks"
}

# A new container has a new network card. Chromium stops a load when the address of a card changes.
wait_for_network() {
  local tries=0
  while [[ -n $(ip -6 -oneline address show tentative) ]]; do
    tries=$((tries + 1))
    if [[ $tries -gt 100 ]]; then
      echo "a network card is not ready after 10 s"
      return
    fi
    sleep 0.1
  done
}

start() { # word for "docker compose up"...
  if ! docker compose up --detach --wait --wait-timeout 300 "$@" >"$work/up" 2>&1; then
    tail -n 20 "$work/up" >&2
    docker compose ps --all >&2
    docker compose logs --no-color --tail 60 >&2
    fail "the stack does not start"
  fi
  wait_for_network
}

browser_set() { # word for Playwright...
  ci/browser-tests.sh "$ca" --project pr --reporter list "$@"
}

# For ci/browser-set.mjs. A report can hold a text of a page, so it is never uploaded.
reported() { # name of the report, word for Playwright...
  local report=$ran/$1.json
  shift
  PLAYWRIGHT_JSON_OUTPUT_FILE=$report ci/browser-tests.sh "$ca" "$@"
}

ticks() { awk 'NR == 1 { for (i = 2; i <= 9; i++) all += $i; print all, all - $5 - $6 }' /proc/stat; } # all, busy

has_part() { [[ -z $part || $part == "$1" ]]; }

plant() { # title, sed command for the start page, text that the log must have
  local code=0
  sed "$2" "$work/index.html" >"$work/context/index.html"
  ! cmp -s "$work/index.html" "$work/context/index.html" || fail "the sed command changed nothing: $1"
  docker buildx build --quiet --load --network none --tag test-web:local --file - "$work/context" >/dev/null \
    <<<$'FROM web:local\nCOPY --chown=0:0 --chmod=644 index.html /srv/ui/index.html'
  COMPOSE_FILE=$COMPOSE_FILE:$work/image.yml start --no-deps web
  # Only this file, else a red test of another page can come first and stop the run.
  browser_set --max-failures 1 tests/start/startPage.spec.ts >"$work/log" 2>&1 || code=$?
  if [[ $code -ne 1 ]] || ! grep -qF -- "$3" "$work/log"; then
    cat "$work/log"
    fail "planted fault: $1: exit code $code, or another reason"
  fi
  echo "ok   planted fault: $1"
}

red_login() { # title. A test in the copy that logs in and then fails. Its log is in $work/log
  local code=0
  "$copy/ci/browser-tests.sh" "$ca" --project pr --reporter list tests/login/TestPlanted >"$work/log" 2>&1 || code=$?
  if [[ $code -ne 1 ]] || ! grep -qF 'Expected: "TEST-nobody"' "$work/log"; then
    cat "$work/log"
    fail "$1: exit code $code, or another reason"
  fi
}

copy_tests() {
  mkdir "$copy"
  cp -R ci e2e "$copy/"
}

# Part 11, section 7.8. The secrets folder also holds the values of the users (ci/browser-tests.sh).
test_login_reports() {
  local code=0 fixture=$copy/e2e/fixtures/login.ts
  cat >"$copy/e2e/tests/login/TestPlanted.spec.ts" <<'TS'
import { expect, test } from "../../fixtures/login.ts";
test("TEST red after the login", { tag: "@pr" }, async ({ page, signedIn }) => {
  await page.goto("/");
  expect(signedIn.name).toBe("TEST-nobody");
});
TS
  red_login "a red test with a login"
  ci/report-guard.sh "$copy/e2e/test-results" "$local/secrets" || fail "the reports of a red login hold a secret"
  [[ -z $(find "$copy/e2e/test-results" -name '*.zip' -o -name '*.png') ]] ||
    fail "a red login has a trace or a picture"
  echo "ok   the reports of a red test with a login hold no secret"

  sed -i 's/^  trace: "off",$/  trace: "on",/' "$fixture"
  ! cmp -s "$fixture" e2e/fixtures/login.ts || fail "the sed command changed nothing in login.ts"
  red_login "a red test with a login and a trace"
  ci/report-guard.sh "$copy/e2e/test-results" "$local/secrets" >"$work/log" 2>&1 || code=$?
  if [[ $code -ne 1 ]] || ! grep -q 'trace\.zip:.*: a secret of the stack' "$work/log"; then
    cat "$work/log"
    fail "planted fault: a trace of a login: exit code $code, or another reason"
  fi
  echo "ok   planted fault: a trace of a login"
}

red_vaults() { # number. Starts so many tests that open a vault and then fail. Prints how many had an open vault
  "$copy/ci/browser-tests.sh" "$ca" --project pr --reporter list --repeat-each "$1" --workers 4 \
    tests/setup/TestPlanted >"$work/log" 2>&1 || true
  grep -cF 'Received: "SETUP"' "$work/log" || true
}

# Each test ends its vault, also a red one (part 11, section 7.3). The service holds only 8 (L61), so without
# this only 8 of 12 tests get a place. The page of each red test shows a new recovery key: no log and no report
# holds it (part 11, section 7.8).
test_open_vaults() {
  local count code=0 fixture=$copy/e2e/fixtures/vaultUser.ts login=$copy/e2e/fixtures/login.ts start=$SECONDS
  local reports=$copy/e2e/test-results
  cp e2e/fixtures/login.ts "$login"
  cat >"$copy/e2e/tests/setup/TestPlanted.spec.ts" <<'TS'
import { me, signIn } from "../../fixtures/login.ts";
import { expect, test } from "../../fixtures/vaultUser.ts";
import { keySheet, newCodeField, press, showCode, stepHeading } from "./setup.ts";
test("TEST red with an open vault", { tag: "@pr" }, async ({ page, makeUser, vaultCode }) => {
  await signIn(page, await makeUser("is set up"));
  await showCode(page);
  await vaultCode.readFrom(newCodeField(page));
  await press(page, "I have saved the code");
  await expect(stepHeading(page, "Enter the code that you saved")).toBeFocused();
  await vaultCode.enter(page.getByLabel("Vault code", { exact: true }), "password app");
  // The service opens the vault when the code passes its test. A service without a free place refuses it.
  await press(page, "Check the code");
  await expect(stepHeading(page, "Your recovery key opens the vault if the code is lost")).toBeFocused();
  await press(page, "Show my recovery key");
  await expect(keySheet(page)).toBeVisible();
  await expect.soft(keySheet(page)).toHaveText("TEST-nobody", { timeout: 1000 });
  expect((await me(page)).appState).toBe("TEST-nobody");
});
TS
  count=$(red_vaults 12)
  if [[ $count -ne 12 ]]; then
    cat "$work/log"
    fail "12 red tests with an open vault: only $count got one"
  fi
  echo "ok   12 red tests, 4 at the same time, each get an open vault"

  node ci/code-in-log.mjs "$work/log" || fail "the log of a red test with a vault holds a code"
  # Else the page showed no key, and the search says nothing.
  grep -qF '(a vault code)' "$work/log" || fail "no red test with a vault had a key on its page"
  ci/report-guard.sh "$reports" "$local/secrets" || fail "the reports of a red test with a vault hold a secret"
  [[ -z $(find "$reports" -name '*.zip' -o -name '*.png') ]] ||
    fail "a red test with a vault has a trace or a picture"
  echo "ok   the log and the reports of a red test with a vault hold no vault code and no recovery key"

  sed -i 's/^  trace: "off",$/  trace: "on",/' "$login"
  ! cmp -s "$login" e2e/fixtures/login.ts || fail "the sed command changed nothing in login.ts"
  count=$(red_vaults 1)
  ci/report-guard.sh "$reports" "$local/secrets" >"$work/guard" 2>&1 || code=$?
  if [[ $count -ne 1 || $code -ne 1 ]] || ! grep -q 'trace\.zip:.*\.trace: a vault code' "$work/guard"; then
    cat "$work/guard"
    fail "planted fault: a trace of a test with a vault: exit code $code, or another reason"
  fi
  echo "ok   planted fault: a trace of a test with a vault"
  cp e2e/fixtures/login.ts "$login"

  sed -i '/page.goto("\/api\/auth\/logout")/d' "$fixture"
  ! cmp -s "$fixture" e2e/fixtures/vaultUser.ts || fail "the sed command changed nothing in vaultUser.ts"
  count=$(red_vaults 12)
  if [[ $count -ne 8 ]]; then
    cat "$work/log"
    fail "planted fault: a red test keeps its vault: $count of 12 tests got one, and not 8"
  fi
  echo "ok   planted fault: a red test keeps its vault"
  # These 8 vaults would take the place of the next tests.
  docker compose restart vault-service >/dev/null 2>&1 || fail "vault-service does not start again"
  start --no-deps vault-service
  proof_seconds=$((SECONDS - start))
  echo "ok   all of it took $proof_seconds s"
}

mkdir "$work/context"
echo 'services: { web: { image: "test-web:local" } }' >"$work/image.yml"
docker run --rm --network none --entrypoint cat web:local /srv/ui/index.html >"$work/index.html"
[[ -d e2e/node_modules ]] || (cd e2e && npm ci --ignore-scripts --no-audit --no-fund)
git archive HEAD deploy | tar -x -C "$1"
# The browser tests put it beside the built pages. ci/build.sh deletes "design" in CI.
[[ -d design/reference ]] || git archive HEAD design/reference | tar -x
"$local/init.sh" >/dev/null
test_overlay
export COMPOSE_FILE=$local/compose.yml:$local/compose.e2e.yml
start
echo "ok   the stack is ready after $SECONDS s"
if [[ $only_start == yes ]]; then exit; fi
copy_tests
if [[ -z $part ]]; then
  plant "a start page that does not start" 's/id="root"/id="TEST"/' "getByRole('heading', { level: 1 })"
  plant "an inline script in the start page" 's|</head>|<script>"TEST"</script>&|' 'finding: CSP at / "script-src-elem blocked inline"'
  start --no-deps web
  test_login_reports
fi
if [[ $only_faults == yes ]]; then exit; fi
# It runs only sometimes, so its time does not count for the limit of a part.
proof_seconds=0
if [[ $open_vaults == yes ]] && has_part 2; then test_open_vaults; fi
patterns=()
if [[ -n $part ]]; then
  list=$(node ci/browser-set.mjs files "$part") || fail "part $part has no tests"
  mapfile -t patterns <<<"$list"
fi
mkdir "$ran"
reported all --project pr --project serial --list --reporter json || fail "Playwright cannot list the tests"
# It pauses Keycloak, so it runs alone (part 11, section 7.3).
if has_part 2; then
  reported serial --project serial --reporter list,json || fail "a browser test that runs alone is red"
fi
# At the end, because each run deletes the pictures and reports of the one before.
before=$(ticks)
reported pr --project pr --workers "$WORKERS" --reporter list,json ${patterns[@]+"${patterns[@]}"} ||
  fail "a browser test is red"
# Says if one more worker or a slower machine is possible.
echo "$before $(ticks)" | awk -v cores="$(nproc)" -v workers="$WORKERS" \
  '{ printf "load: %d workers used %.1f of %d cores\n", workers, cores * ($4 - $2) / ($3 - $1), cores }'
echo "ok   the browser tests are green, $SECONDS s for all"
node ci/browser-set.mjs time "$ran" "$((SECONDS - proof_seconds))" ${part:+"$part"}

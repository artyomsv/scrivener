#!/usr/bin/env bash
# Tests the listeners of the browser tests (part 11, section 7.2) with a real browser: each page in
# e2e/self-test/pages has a planted fault, and its test must become red. Then the listeners are
# switched off in a copy, and the self-tests must see it. At the end ci/report-guard.sh checks the
# traces of the run. Needs Docker, openssl, jq and the packages of e2e (ci/npm-projects.sh).
#
#   ci/test-browser-frame.sh [folder]
#
# The new folder keeps the key of the pages, so that ci/report-guard.sh can look for it afterwards.
# The reports stay in e2e/test-results.
set -euo pipefail
cd "$(dirname "$0")/.."

export NO_COLOR=1
work=$(mktemp -d)
secrets=${1:-$work/tls}
container=docvault-test-pages
clean_up() {
  docker rm --force "$container" >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap clean_up EXIT

fail() {
  echo "FAIL $1"
  exit 1
}

start_pages() {
  local image name=app.localhost
  image=$(awk '$1 == "nginx-unprivileged" { print $3 }' deploy/images.lock)
  mkdir "$secrets"
  openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -noenc -days 2 \
    -subj "/CN=TEST" -addext "subjectAltName=DNS:$name,DNS:id.localhost,DNS:other.localhost" \
    -keyout "$secrets/server.key" -out "$secrets/server.crt" 2>/dev/null
  # The own user, because the key belongs to it. The network of this machine, because the network card
  # of a new container makes Chromium stop a load with ERR_NETWORK_CHANGED.
  docker run --detach --name "$container" --user "$(id -u):$(id -g)" --read-only --tmpfs /tmp \
    --cap-drop ALL --security-opt no-new-privileges \
    --network host \
    --volume "$secrets:/tls:ro" --volume "$PWD/e2e/self-test/pages:/pages:ro" \
    --volume "$PWD/e2e/self-test/nginx.conf:/etc/nginx/conf.d/default.conf:ro" \
    "$image" >/dev/null
  if ! curl --silent --show-error --fail --output /dev/null --cacert "$secrets/server.crt" \
    --retry 20 --retry-delay 1 --retry-all-errors --max-time 5 "https://$name:8443/TEST-clean.html"; then
    docker logs "$container"
    fail "nginx does not show the pages"
  fi
}

expect() { # title, exit code, folder of the project
  local code=0
  (cd "$3" && node node_modules/@playwright/test/cli.js test --config self-test/playwright.config.ts) \
    >"$work/log" 2>&1 || code=$?
  sed 's/^/  | /' "$work/log"
  [[ $code -eq $2 ]] || fail "$1: exit code $code and not $2"
  echo "ok   $1"
}

finds() { # line of the last log
  grep -qxF -- "$1" "$work/log" || fail "the log has no line '$1'"
  echo "ok   found: $1"
}

plant() { # sed command for the listeners in a new copy of the project
  rm -rf "$work/e2e"
  cp -R e2e "$work/e2e"
  sed -i "$1" "$work/e2e/fixtures/listeners.ts"
  ! cmp -s e2e/fixtures/listeners.ts "$work/e2e/fixtures/listeners.ts" || fail "the sed command changed nothing"
}

test_switched_off() {
  local name
  plant 's/"securitypolicyviolation"/"TEST"/'
  expect "without the listener for CSP" 1 "$work/e2e"
  finds "WRONG  planted fault inline-script: failed"
  finds "8 self-tests are right, 1 are wrong"

  plant 's/on("websocket"/on("crash"/; s/on("weberror"/on("serviceworker"/'
  expect "without the listeners for sockets and errors" 1 "$work/e2e"
  finds "WRONG  planted fault other-socket: failed"
  finds "WRONG  planted fault page-error: passed"
  finds "7 self-tests are right, 2 are wrong"

  plant 's/if (origin !== LOGIN) return false;/return origin === LOGIN;/'
  expect "with each request to the login permitted" 1 "$work/e2e"
  finds "WRONG  planted fault login-request: passed"
  finds "8 self-tests are right, 1 are wrong"

  plant 's/auto: true/auto: false/'
  expect "without any listener" 1 "$work/e2e"
  for name in inline-script console-line page-error other-origin other-socket login-request; do
    finds "WRONG  planted fault $name: passed"
  done
  finds "WRONG  planted fault in a second tab: passed"
  finds "2 self-tests are right, 7 are wrong"
}

# The made reports of ci/test-report-guard.sh could differ from what Playwright writes.
test_reports() {
  local code=0
  ci/report-guard.sh e2e/test-results "$secrets" || fail "report-guard.sh refuses good reports"
  echo "ok   report-guard.sh accepts the reports of this run"
  mkdir "$work/planted"
  echo "TEST planted console line" >"$work/planted/TEST-value"
  ci/report-guard.sh e2e/test-results "$work/planted" >"$work/log" 2>&1 || code=$?
  if [[ $code -ne 1 ]] || ! grep -q 'trace\.zip:.*\.trace: a secret of the stack' "$work/log"; then
    cat "$work/log"
    fail "report-guard.sh does not find a text of a page in a real trace"
  fi
  ! grep -qF "planted console" "$work/log" || fail "report-guard.sh shows the value"
  echo "ok   report-guard.sh finds a text of a page in a real trace and does not show it"
}

[[ -d e2e/node_modules ]] || fail "run ci/npm-projects.sh first"
PLAYWRIGHT_BROWSERS_PATH=$(ci/browser-folder.sh)
export PLAYWRIGHT_BROWSERS_PATH
start_pages
expect "each planted fault is found, and a good page has no finding" 0 e2e
test_reports
test_switched_off
echo "All planted faults were found"

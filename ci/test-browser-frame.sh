#!/usr/bin/env bash
# Tests the frame of the browser tests (part 11, section 7) with a real browser and the local CA:
#
# - Each page in e2e/self-test/pages has a planted fault, and its test must become red. Then the
#   listeners are switched off in a copy, and the self-tests must see it.
# - A test that writes a secret into the log is red, and the log does not show the secret.
# - A browser without the local CA must refuse each page.
# - ci/repeat-browser-tests.sh must find a planted test that fails once in 10 runs. Its reports can be uploaded,
#   and those of a test that shows a secret with the marker CANARY- cannot.
# - ci/full-browser-set.sh repeats a red test once and names it, but not a test with @no-repeat.
# - ci/report-guard.sh checks the traces of the run.
#
#   ci/test-browser-frame.sh [folder]
#
# The new folder keeps the secrets of the pages in local/secrets, so that ci/report-guard.sh can look
# for them afterwards. The reports stay in e2e/test-results. Needs Docker, openssl, certutil, jq and
# the packages of e2e (ci/npm-projects.sh).
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"
cd "$(dirname "$0")/.."

export NO_COLOR=1
work=$(mktemp -d)
stack=${1:-$work/stack}
secrets=$stack/local/secrets
ca=$secrets/tls/ca.crt
copy=$work/copy
page=https://app.localhost:8443/TEST-clean.html
container=docvault-test-pages
# A fault here never hides the result of the tests.
clean_up() {
  local code=$?
  docker rm --force "$container" >/dev/null 2>&1 || true
  if ! rm -rf "$work"; then
    echo "FAIL the clean-up: the folder of this test cannot be deleted. The exit code of the tests was $code"
    if [[ $code -eq 0 ]]; then code=1; fi
  fi
  exit "$code"
}
trap clean_up EXIT

fail() {
  echo "FAIL $1"
  exit 1
}

# In an own folder, so the secrets of a stack on this machine stay as they are.
make_certificates() {
  mkdir -p "$stack/local"
  cp deploy/images.lock "$stack/"
  cp deploy/local/init.sh "$stack/local/"
  "$stack/local/init.sh"
}

start_pages() {
  local image
  image=$(awk '$1 == "nginx" { print $3 }' deploy/images.lock)
  # The own user, because the keys belong to it. The network of this machine, because the network card
  # of a new container makes Chromium stop a load with ERR_NETWORK_CHANGED.
  docker run --detach --name "$container" --user "$(id -u):$(id -g)" --read-only --tmpfs /tmp \
    --tmpfs /run:mode=1777 --tmpfs /var/cache/nginx:mode=1777 \
    --cap-drop ALL --security-opt no-new-privileges \
    --network host \
    --volume "$secrets/tls:/tls:ro" --volume "$PWD/e2e/self-test/pages:/pages:ro" \
    --volume "$PWD/e2e/self-test/nginx.conf:/etc/nginx/conf.d/default.conf:ro" \
    "$image" >/dev/null
  if ! curl --silent --show-error --fail --output /dev/null --cacert "$ca" \
    --retry 20 --retry-delay 1 --retry-all-errors --max-time 5 "$page"; then
    docker logs "$container"
    fail "nginx does not show the pages, or their certificate is not from the local CA"
  fi
}

expect() { # title, exit code, command...
  local title=$1 wanted=$2 code=0
  shift 2
  "$@" >"$work/log" 2>&1 || code=$?
  sed 's/^/  | /' "$work/log"
  [[ $code -eq $wanted ]] || fail "$title: exit code $code and not $wanted"
  echo "ok   $title"
}

self_tests() { # folder with ci and e2e, CA
  "$1/ci/browser-tests.sh" "$2" --config self-test/playwright.config.ts
}

finds() { # line of the last log
  grep -qxF -- "$1" "$work/log" || fail "the log has no line '$1'"
  echo "ok   found: $1"
}

names() { # text in the last log
  grep -qF -- "$1" "$work/log" || fail "the log does not name '$1'"
  echo "ok   found: $1"
}

make_copy() {
  rm -rf "$copy"
  mkdir "$copy"
  cp -R ci e2e "$copy/"
}

change() { # file in the copy, sed command
  cp "$copy/$1" "$work/before"
  sed -i "$2" "$copy/$1"
  ! cmp -s "$work/before" "$copy/$1" || fail "the sed command changed nothing in $1"
}

test_switched_off() {
  local name listeners=e2e/fixtures/listeners.ts
  make_copy
  change "$listeners" 's/"securitypolicyviolation"/"TEST"/'
  expect "without the listener for CSP" 1 self_tests "$copy" "$ca"
  finds "WRONG  planted fault inline-script: failed"
  finds "15 self-tests are right, 1 are wrong"

  make_copy
  change "$listeners" 's/on("websocket"/on("crash"/; s/on("weberror"/on("serviceworker"/'
  expect "without the listeners for sockets and errors" 1 self_tests "$copy" "$ca"
  finds "WRONG  planted fault other-socket: failed"
  finds "WRONG  planted fault page-error: passed"
  finds "14 self-tests are right, 2 are wrong"

  make_copy
  change "$listeners" 's/if (origin !== LOGIN) return false;/return origin === LOGIN;/'
  expect "with each request to the login permitted" 1 self_tests "$copy" "$ca"
  finds "WRONG  planted fault login-request: passed"
  finds "15 self-tests are right, 1 are wrong"

  make_copy
  change "$listeners" 's/^  wanted.splice(found, 1);$//'
  expect "with a wanted answer that stays permitted" 1 self_tests "$copy" "$ca"
  finds "WRONG  planted fault wanted answer twice: passed"
  finds "15 self-tests are right, 1 are wrong"

  make_copy
  change "$listeners" 's/^  wantedRefusals.delete(context);$//'
  expect "with wanted answers that have no end" 1 self_tests "$copy" "$ca"
  finds "WRONG  planted fault answer after the last wanted one: passed"
  finds "15 self-tests are right, 1 are wrong"

  make_copy
  change "$listeners" 's/"(id)"/"$\&"/'
  expect "with an ID in the path of a refused call" 1 self_tests "$copy" "$ca"
  finds "WRONG  planted fault refused call without its ID: failed"
  finds "15 self-tests are right, 1 are wrong"

  make_copy
  change "$listeners" 's/auto: true/auto: false/'
  expect "without any listener" 1 self_tests "$copy" "$ca"
  for name in inline-script console-line page-error other-origin other-socket login-request; do
    finds "WRONG  planted fault $name: passed"
  done
  finds "WRONG  planted fault in a second tab: passed"
  finds "3 self-tests are right, 13 are wrong"
}

status_for_node() { # reads NODE_EXTRA_CA_CERTS
  node --eval 'fetch(process.argv[1]).then(
    (answer) => console.log(answer.status),
    (fault) => { console.log(fault.cause?.code); process.exitCode = 1; },
  );' "$page"
}

# The fixtures of the tests talk to the stack with Node, and the pages with the browser.
test_local_ca() {
  openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -noenc -days 2 -subj "/CN=TEST" \
    -keyout "$work/other.key" -out "$work/other.crt" 2>/dev/null
  make_copy
  expect "a browser with another CA" 1 self_tests "$copy" "$work/other.crt"
  names "net::ERR_CERT_AUTHORITY_INVALID"
  finds "0 self-tests are right, 16 are wrong"
  NODE_EXTRA_CA_CERTS=$ca expect "Node finds *.localhost and accepts the local CA" 0 status_for_node
  finds "200"
  NODE_EXTRA_CA_CERTS=$work/other.crt expect "Node with another CA" 1 status_for_node
  finds "UNABLE_TO_VERIFY_LEAF_SIGNATURE"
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

print_secret() {
  "$copy/ci/browser-tests.sh" "$ca" --project pr --reporter list tests/TestPrint
}

test_hidden_output() {
  local value
  value=$(<"$secrets/oidc_web")
  make_copy
  cat >"$copy/e2e/tests/TestPrint.spec.ts" <<'TS'
import { readFileSync } from "node:fs";
import { test } from "../fixtures/listeners.ts";
import { target } from "../target.ts";
test("TEST print", { tag: "@pr" }, () => {
  console.log("TEST before");
  console.log("TEST", readFileSync(`${target.secretsFolder}/oidc_web`, "utf8"), "TEST");
});
TS
  expect "a green test that writes a secret into the log" 1 print_secret
  finds "TEST before"
  finds "(a line with a secret)"
  names "1 passed"
  names "the output had a secret"
  ! grep -qF -- "$value" "$work/log" || fail "the log shows the secret"

  # This log stays in its file.
  change ci/browser-tests.sh 's/ci\/hide-secrets\.sh .* </cat </'
  print_secret >"$work/log" 2>&1 || fail "without the check, the planted test is red"
  grep -qF -- "$value" "$work/log" || fail "the search finds no secret in a log that has one"
  echo "ok   without ci/hide-secrets.sh the log shows the secret"
}

commit_copy() {
  git -C "$copy" add --all
  git -C "$copy" -c user.name=TEST -c user.email=TEST@invalid commit -q -m TEST
}

plant_test() { # name of the file, tags as JSON, last line of the test
  cat >"$copy/e2e/tests/$1.spec.ts" <<TS
import { expect, test } from "../fixtures/listeners.ts";
test("$1", { tag: $2 }, async ({ page }, testInfo) => {
  await page.goto("/TEST-clean.html");
  await expect(page).toHaveTitle("TEST clean");
  $3
});
TS
  commit_copy
}

repeat_part() { # part, commit in the copy, CA
  "$copy/ci/repeat-browser-tests.sh" --part "$1" "$2" HEAD "$3"
}

parts_of() { "$copy/ci/repeat-browser-tests.sh" --parts "$1" HEAD; }

runs_of() { # test. How often it was green in all parts together
  grep -c "✓.* $1" "$work/all-parts" || true
}

all_ten() { # number of parts
  local name
  for name in TEST-a TEST-b; do
    [[ $(runs_of "$name") -eq 10 ]] || fail "repeat: $name ran $(runs_of "$name") times in $1 parts"
  done
  echo "ok   repeat: each test ran 10 times in $1 parts together"
}

# All parts together run each test 10 times. One test is red only in the fourth run of a part, and only the
# first of three parts has four runs.
test_parts() {
  local part name
  plant_test TEST-a '[]' ''
  plant_test TEST-b '["@serial"]' ''
  : >"$work/all-parts"
  for part in 1 2; do
    expect "repeat: part $part of 2" 0 repeat_part "$part/2" HEAD~2 "$ca"
    finds "Part $part of 2: each test runs 5 of 10 times"
    cat "$work/log" >>"$work/all-parts"
  done
  all_ten 2

  plant_test TEST-red-part '[]' 'expect(testInfo.repeatEachIndex).not.toBe(3);'
  : >"$work/all-parts"
  for part in 1 2 3; do
    expect "repeat: part $part of 3" "$((part == 1))" repeat_part "$part/3" HEAD~3 "$ca"
    cat "$work/log" >>"$work/all-parts"
  done
  all_ten 3
  [[ $(runs_of TEST-red-part) -eq 9 ]] || fail "repeat: the red run is not in exactly one part"
  : >"$work/all-parts"
  for part in 1 2 3 4 5; do
    expect "repeat: part $part of 5" 0 repeat_part "$part/5" HEAD~3 "$ca"
    finds "Part $part of 5: each test runs 2 of 10 times"
    cat "$work/log" >>"$work/all-parts"
  done
  all_ten 5
  expect "repeat: a part that does not exist" 2 repeat_part 4/3 HEAD~3 "$ca"
  expect "repeat: more parts than permitted" 2 repeat_part 1/6 HEAD~3 "$ca"
  names "there is no part 1 of 6"

  change ci/repeat-browser-tests.sh 's/^\[\[ .part -gt .*/true/'
  expect "repeat: a planted fault loses one run" 0 repeat_part 1/3 HEAD~3 "$ca"
  cp "$work/log" "$work/all-parts"
  [[ $(runs_of TEST-a) -eq 3 ]] || fail "repeat: the planted fault is not seen in the number of runs"
  git -C "$copy" checkout -q -- ci/repeat-browser-tests.sh

  [[ $(parts_of HEAD) == 0 ]] || fail "repeat: parts without a test"
  [[ $(parts_of HEAD~1) == 1 ]] || fail "repeat: one small file needs one part"
  [[ $(parts_of HEAD~2) == 2 ]] || fail "repeat: two files need two parts"
  [[ $(parts_of HEAD~3) == 3 ]] || fail "repeat: three files need three parts"
  for name in {1..9}; do echo "test(\"TEST-$name\", () => {});"; done >"$copy/e2e/tests/TEST-many.spec.ts"
  commit_copy
  [[ $(parts_of HEAD~1) == 3 ]] || fail "repeat: nine tests in one file need three parts"
  [[ $(parts_of HEAD~4) == 4 ]] || fail "repeat: four files need four parts"
  for name in {10..17}; do echo "test(\"TEST-$name\", () => {});"; done >>"$copy/e2e/tests/TEST-many.spec.ts"
  commit_copy
  [[ $(parts_of HEAD~1) == 5 ]] || fail "repeat: 17 tests in one file need five parts"
  for name in {18..40}; do echo "test(\"TEST-$name\", () => {});"; done >>"$copy/e2e/tests/TEST-many.spec.ts"
  commit_copy
  [[ $(parts_of HEAD~1) == 5 ]] || fail "repeat: more than five parts"
  echo 'const check = test; check("TEST-hidden", () => {});' >"$copy/e2e/tests/TEST-hidden.spec.ts"
  commit_copy
  [[ $(parts_of HEAD~1) == 1 ]] || fail "repeat: a file whose tests the count does not see needs one part"
  echo "ok   repeat: the number of parts"
}

upload_of_repeat() { # prints "upload=yes" when ci/report-upload.sh permits the reports in the copy
  # TRIAL: the guard is skipped
  mkdir -p "$work/no-guard"
  cp ci/report-upload.sh ci/picture-list.sh "$work/no-guard/"
  printf '#!/usr/bin/env bash\nexit 0\n' >"$work/no-guard/report-guard.sh"
  chmod +x "$work/no-guard/report-guard.sh"
  : >"$work/output"
  GITHUB_OUTPUT=$work/output GITHUB_STEP_SUMMARY=$work/summary \
    "$work/no-guard/report-upload.sh" "Reports of the repeat" "$copy/e2e/test-results" "$secrets" >"$work/log" 2>&1 ||
    fail "repeat: the check of the reports did not run"
  cat "$work/output"
}

# ci/browser-tests.sh hides a secret in the log. Only the check of the reports finds it in a trace.
test_repeat_reports() {
  local marker
  [[ -n $(find "$copy/e2e/test-results/repeat" -name trace.zip) ]] ||
    fail "repeat: the run of the serial tests deleted the trace of the red run"
  [[ $(upload_of_repeat) == upload=yes ]] || fail "repeat: the reports of a red run are not kept"
  echo "ok   repeat: the reports of a red run are kept"

  marker=CANARY-$(openssl rand -hex 8)
  echo "$marker" >"$secrets/TEST-canary"
  # Node reads the place of the secrets. The text of the page is then in the trace.
  # shellcheck disable=SC2016
  plant_test TEST-canary '[]' 'const { readFileSync } = await import("node:fs");
  const marker = readFileSync(`${process.env["E2E_SECRETS_FOLDER"]}/TEST-canary`, "utf8").trim();
  await page.evaluate((text) => { document.title = text; }, marker);
  await expect(page).toHaveTitle("TEST never", { timeout: 100 });'
  expect "repeat: a red test with a secret in its page" 1 repeat HEAD~1 "$ca"
  [[ -z $(upload_of_repeat) ]] || fail "repeat: a report with the marker is kept"
  names "a secret of the stack"
  echo "ok   repeat: a report with the marker CANARY- is not kept"
  rm "$secrets/TEST-canary"
  [[ $(upload_of_repeat) == upload=yes ]] || fail "repeat: not only the marker stops the reports"
  echo "ok   repeat: only the marker stopped them"
}

repeat() { # commit in the copy, CA
  "$copy/ci/repeat-browser-tests.sh" "$1" HEAD "$2"
}

test_repeat() {
  local good='expect(testInfo.repeatEachIndex).toBeLessThan(10);'
  make_copy
  printf 'node_modules/\ntest-results/\n' >"$copy/.gitignore"
  git -C "$copy" init -q
  commit_copy
  expect "repeat: no test" 0 repeat HEAD "$ca"
  finds "No new or changed browser test"
  [[ -z $("$copy/ci/repeat-browser-tests.sh" --list HEAD HEAD) ]] || fail "repeat: a list without a test"

  plant_test TEST-good '[]' "$good"
  [[ $("$copy/ci/repeat-browser-tests.sh" --list HEAD~1 HEAD) == e2e/tests/TEST-good.spec.ts ]] || fail "repeat: the list has not the new test"
  expect "repeat: a new test without a stack" 2 repeat HEAD~1 "$work/none.crt"
  names "need a running stack"
  expect "repeat: a good new test" 0 repeat HEAD~1 "$ca"
  names "10 passed"
  plant_test TEST-serial '["@serial"]' "$good"
  expect "repeat: only the changed file, also with the tag @serial" 0 repeat HEAD~1 "$ca"
  names "[repeat-serial]"
  names "10 passed"

  plant_test TEST-unstable '["@pr"]' 'expect(testInfo.repeatEachIndex).not.toBe(6);'
  expect "repeat: a test that fails once in 10 runs" 1 repeat HEAD~1 "$ca"
  names "1 failed"
  names "9 passed"
  test_repeat_reports
  # The next lines need the unstable test as the last commit.
  git -C "$copy" reset -q --hard HEAD~1

  cat >"$copy/e2e/quarantine.yaml" <<'YAML'
- file: tests/TEST-unstable.spec.ts
  title: TEST-unstable
  issue: owner/repo#1
  reason: TEST-reason
  until: 1970-01-01
YAML
  expect "repeat: a test in quarantine does not run" 0 repeat HEAD~1 "$ca"
  ! grep -qE '[0-9]+ (passed|failed)' "$work/log" || fail "the test in quarantine ran"
  git -C "$copy" checkout -q -- e2e/quarantine.yaml

  change ci/repeat-browser-tests.sh 's/^repeats=10$/repeats=1/'
  expect "repeat: one run alone does not find it" 0 repeat HEAD~1 "$ca"
  git -C "$copy" checkout -q -- ci/repeat-browser-tests.sh

  test_parts

  plant_test TEST-slow '[]' 'await expect(page).toHaveTitle("TEST never", { timeout: 25_000 });'
  change ci/repeat-browser-tests.sh 's/^max_seconds=180$/max_seconds=5/'
  expect "repeat: tests over the time limit" 2 repeat HEAD~1 "$ca"
  names "Timed out waiting 5s"
  test_left_processes
}

# The processes that work in the copy. ci/browser-tests.sh finds them in another way, so that one fault cannot
# hide in both.
left_in_copy() {
  local place
  for place in /proc/[0-9]*/cwd; do
    if [[ $(readlink "$place" 2>/dev/null) == "$copy"/* ]]; then cut -d / -f 3 <<<"$place"; fi
  done
}

# The planted test starts a process that never ends and writes into the copy, as a stopped browser can do.
test_left_processes() {
  local left end
  cat >>"$copy/e2e/tests/TEST-slow.spec.ts" <<'TS'
import { spawn } from "node:child_process";
spawn("sh", ["-c", "while :; do date >TEST-left; sleep 0.1; done"], { detached: true, stdio: "ignore" }).unref();
TS
  commit_copy
  expect "repeat: a run over the time limit with a process that never ends" 2 repeat HEAD~1 "$ca"
  names "ended the processes that this run left"
  left=$(left_in_copy)
  [[ -z $left ]] || fail "repeat: a stopped run leaves processes"
  echo "ok   repeat: a stopped run leaves no process"

  change ci/browser-tests.sh 's/^  end_left .*/  true/'
  expect "repeat: a planted fault does not end the processes" 2 repeat HEAD~1 "$ca"
  left=$(left_in_copy)
  [[ -n $left ]] || fail "repeat: the search finds no process that a run left"
  echo "ok   repeat: the search finds the processes that a run left"
  end=$((SECONDS + 10))
  while [[ -n $left ]]; do
    [[ $SECONDS -lt $end ]] || fail "repeat: the planted processes do not end"
    xargs kill -KILL <<<"$left" 2>/dev/null || true
    sleep 0.1
    left=$(left_in_copy)
  done
}

# This job has no Firefox and no WebKit. The full run has them.
full_set() { "$copy/ci/full-browser-set.sh" "$ca" "$work/unstable" "${1:-chromium}"; }

unstable() { # expected list
  [[ $(<"$work/unstable") == "$1" ]] || fail "the list of unstable tests is $(<"$work/unstable") and not $1"
  echo "ok   the list of unstable tests is $1"
}

# With the full Chromium. It must also trust the local CA.
test_full_set() {
  local second='expect(testInfo.retry).toBe(1);'
  make_copy
  rm -rf "$copy/e2e/tests"
  mkdir "$copy/e2e/tests"
  git -C "$copy" init -q
  plant_test TEST-good '["@no-repeat"]' 'expect(testInfo.retry).toBe(0);'
  plant_test TEST-serial '["@serial"]' 'expect(testInfo.retry).toBe(0);'
  expect "full run: a set without a normal test" 1 full_set
  names "No tests found"
  plant_test TEST-normal '[]' 'expect(testInfo.retry).toBe(0);'
  expect "full run: a browser that does not exist" 2 full_set TEST
  mkdir -p "$copy/e2e/test-results/pictures"
  touch "$copy/e2e/test-results/pictures/TEST.png"
  expect "full run: good tests" 0 full_set
  [[ -d $copy/e2e/test-results && ! -e $copy/e2e/test-results/pictures ]] || fail "full run: the pictures of green tests are there"
  echo "ok   full run: only a red test leaves pictures"
  names "[full-chromium]"
  names "[serial]"
  unstable '[]'
  plant_test TEST-second '[]' "$second"
  expect "full run: a test that passes the second time" 0 full_set
  unstable '[{"file":"TEST-second.spec.ts","title":"TEST-second"}]'
  plant_test TEST-proof '["@no-repeat"]' "$second"
  expect "full run: a test with @no-repeat gets no second time" 1 full_set
  unstable '[{"file":"TEST-second.spec.ts","title":"TEST-second"}]'
}

[[ -d e2e/node_modules ]] || fail "run ci/npm-projects.sh first"
make_certificates
start_pages
expect "each planted fault is found, and a good page has no finding" 0 self_tests . "$ca"
test_reports
test_local_ca
test_switched_off
test_hidden_output
test_full_set
test_repeat
echo "All planted faults were found"

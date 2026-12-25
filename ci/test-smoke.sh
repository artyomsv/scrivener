#!/usr/bin/env bash
# T-OPS-17: deploy/smoke.sh is green against the running stack, needs only bash and curl, and is ready in
# 30 seconds. Each planted fault gives its own exit code. No output holds a part of an answer, and no
# request goes to a foreign address or has more words than the known ones.
#
#   ci/test-smoke.sh <ca.crt of the running stack>
#
# The stack of ci/browser-set.sh must run. A small "curl" in front of the real one changes one answer of
# the stack for each fault. So no fault needs a new container. Needs Linux with GNU tools and curl.
# shellcheck disable=SC2016 # Texts for sed.
set -euo pipefail
export LC_ALL=C

[[ $# -eq 1 && -f $1 ]] || {
  echo "usage: $0 <ca.crt of the running stack>" >&2
  exit 2
}
ca=$(realpath -- "$1")
cd "$(dirname "$0")/.."

app=https://app.localhost:8443
login=https://id.localhost:8444
public=https://app.example.test # the wrapper asks the app of the stack for it
app_encoded=https%3A%2F%2Fapp.localhost%3A8443
public_encoded=https%3A%2F%2Fapp.example.test
foreign=canary.localhost
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
wait_seconds=0
mkdir "$work/tools" "$work/cases"

# In front of the real curl. Each answer gets two markers. TEST_PATH: pattern for the addresses whose
# answer TEST_CHANGE changes, a sed command or the word "nothing" for no answer.
cat >"$work/tools/curl" <<WRAPPER
#!$BASH
set -euo pipefail
address=\${!#}
printf '%s\n' "\$*" >>"\$TEST_FOLDER/calls"
from=$public
to=$app
words=("\${@/#"\$from"/\$to}")
# Keycloak knows only the app of the stack.
words=("\${words[@]/redirect_uri=$public_encoded%2F/redirect_uri=$app_encoded%2F}")
marks=(-e '1a X-Test: CANARY-header\r' -e '\$a CANARY-body')
if [[ \$address != \$TEST_PATH ]]; then
  "$(command -v curl)" "\${words[@]}" | "$(command -v sed)" "\${marks[@]}"
  exit
fi
if [[ \$TEST_CHANGE == nothing ]]; then exit 7; fi
"$(command -v curl)" "\${words[@]}" >"\$TEST_FOLDER/before"
"$(command -v sed)" -E "\$TEST_CHANGE" "\$TEST_FOLDER/before" >"\$TEST_FOLDER/after"
"$(command -v sed)" "\${marks[@]}" "\$TEST_FOLDER/after"
WRAPPER
chmod +x "$work/tools/curl"

# Runs the script with nothing in PATH but our curl. An empty path pattern changes no answer.
smoke() { # folder, script, path pattern, change, argument of the script...
  local code=0
  mkdir -p "$1"
  : >"$1/calls"
  env -i PATH="$work/tools" CURL_CA_BUNDLE="$ca" DOCVAULT_SMOKE_WAIT="$wait_seconds" TEST_FOLDER="$1" TEST_PATH="$3" \
    TEST_CHANGE="$4" "$BASH" "$2" "${@:5}" >"$1/output" 2>&1 || code=$?
  echo "$code" >"$1/code"
}

# What is wrong with a finished run. Nothing: all is good.
problems() { # folder, wanted exit code
  local options
  [[ $(<"$1/code") == "$2" ]] || echo "exit code $(<"$1/code") and not $2"
  if grep -qE 'CANARY|<html|"version"' "$1/output"; then echo "the output holds a part of an answer"; fi
  if grep -qE 'https?://' "$1/output" && [[ $2 != 2 ]]; then echo "the output holds an address"; fi
  if [[ -e $1/before ]] && cmp -s "$1/before" "$1/after"; then echo "the sed command changed nothing"; fi
  # Each call is known words and then one address.
  options=$(sed -E 's/ --max-time [0-9]+ / /; s/ https:[^ ]*$//' "$1/calls" | sort -u |
    grep -vxF -e '--disable --silent --globoff --proto =https --include' \
      -e '--disable --silent --globoff --proto =https --output /dev/null --write-out %{certs}' || true)
  if [[ -n $options ]]; then echo "a request has other words: $options"; fi
  if sed 's/.* //' "$1/calls" | grep -vE '^https://((app|id)\.localhost:[0-9]+|app\.example\.test)/' >"$1/foreign"; then
    echo "a request goes to a foreign address"
  fi
}

report() { # title, folder, wanted exit code
  local found
  found=$(problems "$2" "$3")
  if [[ -z $found ]]; then
    echo "ok   $1"
  else
    printf 'FAIL %s\n%s\n' "$1" "$found"
    cat "$2/output"
  fi
}

# All cases below run beside each other, and each one is one line of the log in their order.
number=100
start_case() { # title, wanted exit code, script, path pattern, change, argument of the script...
  local folder
  number=$((number + 1))
  folder=$work/cases/$number
  while [[ $(jobs -rp | wc -l) -ge 6 ]]; do wait -n || true; done
  {
    smoke "$folder" "${@:3}"
    report "$1" "$folder" "$2" >"$folder/report"
  } &
}

fault() { # title, exit code, path, change
  start_case "planted fault: $1" "$2" deploy/smoke.sh "$app$3" "$4" "$app" "$login" local
}

test_arguments() {
  local bad
  start_case "no argument" 2 deploy/smoke.sh "" ""
  for bad in "http://app.localhost:8443" "$app/" "https://TEST@app.localhost:8443" "https://app.localhost:8443?a"; do
    start_case "the app address '$bad' is refused" 2 deploy/smoke.sh "" "" "$bad" "$login" local
    start_case "the login address '$bad' is refused" 2 deploy/smoke.sh "" "" "$app" "$bad" local
  done
  start_case "a version with another form is refused" 2 deploy/smoke.sh "" "" "$app" "$login" 'v0.0.1'
}

test_real_faults() {
  start_case "an app that does not answer" 10 deploy/smoke.sh "" "" https://app.localhost:8449 "$login" local
  start_case "an old version" 11 deploy/smoke.sh "" "" "$app" "$login" 0.0.1
  start_case "a wrong login address" 17 deploy/smoke.sh "" "" "$app" "https://$foreign:8444" local
}

test_pages() {
  local name
  fault "the start page is missing" 12 / '1s/ 200/ 404/'
  fault "the start page names no script" 12 / 's|/assets/|/TEST/|'
  fault "the script is missing" 12 '/assets/*' '1s/ 200/ 404/'
  for name in Content-Security-Policy X-Content-Type-Options Referrer-Policy Cross-Origin-Opener-Policy \
    Cross-Origin-Resource-Policy Permissions-Policy Cache-Control; do
    fault "the start page has no $name" 13 / "/^$name:/Id"
    fault "the script has no $name" 13 '/assets/*' "/^$name:/Id"
  done
  fault "a header is there twice" 13 / '/^Referrer-Policy:/Ip'
  fault "a header has another value" 13 / "s/script-src 'self'/& 'unsafe-inline'/"
  fault "a name below localhost forces TLS" 13 / '1a Strict-Transport-Security: max-age=31536000\r'
  start_case "planted fault: a public name does not force TLS" 13 deploy/smoke.sh "$public/" \
    '1a X-Other: TEST\r' "$public" "$login" local
}

test_paths() {
  local path
  fault "/api/me sees a person" 14 /api/me 's/ANONYMOUS/READY/'
  fault "/api/me gives a role to a guest" 14 /api/me 's/"roles":\[\]/"roles":["TEST"]/'
  fault "/api/me gives a name to a guest" 14 /api/me 's/"roles":/"name":"TEST",&/'
  fault "a path of a vault is open" 15 '/api/documents/*' '1s/ 40[14]/ 200/'
  fault "only web answers for a path of a vault" 15 '/api/documents/*' '/^X-Request-Id:/Id'
  for path in /internal /internal/jobs/claim /job /job/v1/key /q /q/health/ready /ai; do
    fault "$path is open" 16 "$path" '1s/ 404/ 200/'
  done
}

test_login() {
  fault "the login redirect goes to a foreign address" 17 /api/auth/login "s|^(Location: https://)[^/]+|\1$foreign|I"
  fault "the login redirect names another app" 17 /api/auth/login "s|app\.localhost|$foreign|"
  fault "the login redirect names two apps" 17 /api/auth/login 's|^Location: [^\r]*|&\&redirect_uri=TEST|I'
  fault "there is no login redirect" 17 /api/auth/login '1s/ 302/ 200/'
  start_case "planted fault: the login page has no form" 18 deploy/smoke.sh "$login/realms/*" \
    's/name="password"/name="TEST"/' "$app" "$login" local
}

# The form of OpenSSL and the one of Windows. The certificate of the stack is one year old at its end.
test_certificates() {
  local soon later
  soon=$(date -u -d '+13 days' '+%b %e %T %Y GMT')
  later=$(date -u -d '+15 days' '+%b %e %T %Y GMT')
  certificate "the certificate of the login ends in 13 days" 19 "$soon"
  certificate "a certificate that ends in 15 days is good" 0 "$later"
  certificate "the other form of the date, 13 days" 19 "$(date -u -d '+13 days' '+%F %T GMT')"
  certificate "the other form of the date, 15 days" 0 "$(date -u -d '+15 days' '+%F %T GMT')"
  certificate "a date that nobody can read" 19 TEST
}

certificate() { # title, exit code, date
  start_case "$1" "$2" deploy/smoke.sh "$login/" "s/^(Expire date:).*/\1$3/I" "$app" "$login" local
}

test_time() {
  sed 's/^max_seconds=30$/max_seconds=0/' deploy/smoke.sh >"$work/slow.sh"
  ! cmp -s deploy/smoke.sh "$work/slow.sh" || exit 1
  start_case "planted fault: the checks need too long" 20 "$work/slow.sh" "" "" "$app" "$login" local
  fault "no answer in the middle" 20 /q nothing
}

test_public_name() {
  # The answers of the stack as those of an app with a public name
  start_case "an app with a public name" 0 deploy/smoke.sh "$public*" \
    '1a Strict-Transport-Security: max-age=31536000\r
     s/app\.localhost%3A8443/app.example.test/' "$public" "$login" local
}

# The wrapper is not here: the real script against the real stack.
test_good() {
  local code=0 start=$SECONDS
  CURL_CA_BUNDLE=$ca DOCVAULT_SMOKE_WAIT=30 deploy/smoke.sh "$app" "$login" local || code=$?
  [[ $code -eq 0 && $((SECONDS - start)) -lt 30 ]] || {
    echo "FAIL the real stack: exit code $code after $((SECONDS - start)) s"
    exit 1
  }
  code=0
  # Without the CA of the stack, curl trusts nobody here.
  DOCVAULT_SMOKE_WAIT=0 deploy/smoke.sh "$app" "$login" local >"$work/no-ca" 2>&1 || code=$?
  [[ $code -eq 10 ]] || {
    echo "FAIL an unknown CA: exit code $code"
    exit 1
  }
  echo "ok   a certificate of an unknown CA is refused"
}

# The script asks again until the time is over.
test_waiting() {
  local folder=$work/cases/waiting code calls
  wait_seconds=2
  smoke "$folder" deploy/smoke.sh "" "" "$app" "$login" 0.0.1
  wait_seconds=0
  code=$(<"$folder/code")
  calls=$(wc -l <"$folder/calls")
  if [[ $code -eq 11 && $calls -ge 2 && $calls -le 4 ]]; then
    echo "ok   the script waits for the version and asks once a second"
  else
    echo "FAIL waiting: exit code $code after $calls requests"
    exit 1
  fi
}

# The judge itself: a script that prints an answer, follows a redirect or asks another host is found.
test_judge() { # title, text of the finding, sed command for the script
  local folder=$work/cases/judge-$1 found
  sed "$3" deploy/smoke.sh >"$work/judge-$1.sh"
  ! cmp -s deploy/smoke.sh "$work/judge-$1.sh" || {
    echo "FAIL the sed command changed nothing: $1"
    exit 1
  }
  smoke "$folder" "$work/judge-$1.sh" "" "" "$app" "$login" local
  found=$(problems "$folder" 0)
  if [[ $found != *"$2"* ]]; then
    echo "FAIL the judge does not find: $1"
    cat "$folder/output"
    exit 1
  fi
  echo "ok   the judge finds: $1"
}

test_good
test_waiting
test_judge body "a part of an answer" 's/^check_guest$/&; echo "$body"/'
test_judge redirect "other words" 's/--globoff/& --location/'
test_judge host "a foreign address" "s|^check_guest\$|&; ask https://$foreign:8444/|"
test_arguments
test_real_faults
test_pages
test_paths
test_login
test_certificates
test_time
test_public_name
wait
cat "$work"/cases/*/report
[[ $(find "$work/cases" -name report -size +0 | wc -l) -eq $((number - 100)) ]] || {
  echo "FAIL a case has no result"
  exit 1
}
! grep -q '^FAIL' "$work"/cases/*/report || exit 1
echo "All $((number - 100)) cases are good, $SECONDS s for all"

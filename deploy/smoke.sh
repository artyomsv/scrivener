#!/usr/bin/env bash
# The smoke test after an update (docs/spec/11-ci-cd-and-release.md, section 11.5). It has no login and
# no data, changes nothing, and needs only bash 4.2 and curl 7.88 or newer.
#
#   deploy/smoke.sh <app address> <login address> <expected version>
#   deploy/smoke.sh https://app.example.test https://id.example.test 0.0.1
#
# DOCVAULT_SMOKE_WAIT: seconds to wait for the version, else 180. CURL_CA_BUNDLE: file of an own CA.
# It prints no address and no part of an answer. It opens only the two addresses: it follows a redirect
# only to the login page, and only after it compared the address.
#
# Exit code 0: all is good. It stops at the first fault:
#   2   wrong arguments, or there is no curl
#   10  the app gives no answer, or its certificate is not trusted
#   11  the app does not show the expected version
#   12  the start page or its script is missing
#   13  a header of the web server is missing, wrong or there twice
#   14  /api/me does not answer as for a guest
#   15  a path of a vault is open without a login
#   16  an internal path is open
#   17  the login redirect names another login or another app
#   18  the login page has no form
#   19  a certificate ends in less than 14 days
#   20  no answer in the middle, or the checks needed more than 30 seconds
set -euo pipefail
export LC_ALL=C

max_seconds=30
min_days=14

# Part 09, section 9. ci/test-smoke.sh compares them with a real answer.
headers=(
  "Content-Security-Policy: default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' blob:; font-src 'self'; connect-src 'self'; manifest-src 'self'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'; object-src 'none'; require-trusted-types-for 'script'"
  "X-Content-Type-Options: nosniff"
  "Referrer-Policy: no-referrer"
  "Cross-Origin-Opener-Policy: same-origin"
  "Cross-Origin-Resource-Policy: same-origin"
  "Permissions-Policy: camera=(self), clipboard-write=(self), accelerometer=(), autoplay=(), clipboard-read=(), display-capture=(), encrypted-media=(), fullscreen=(), gamepad=(), geolocation=(), gyroscope=(), hid=(), idle-detection=(), keyboard-map=(), local-fonts=(), magnetometer=(), microphone=(), midi=(), payment=(), picture-in-picture=(), publickey-credentials-create=(), publickey-credentials-get=(), screen-wake-lock=(), serial=(), storage-access=(), sync-xhr=(), usb=(), window-management=(), xr-spatial-tracking=()"
)

fail() { # exit code, text without any part of an answer
  echo "FAIL $2" >&2
  exit "$1"
}

# --disable comes first: a .curlrc of this person could switch off the check of the certificate.
request() { # seconds, address, word for curl...
  curl --disable --silent --globoff --proto =https --max-time "$1" "${@:3}" "$2"
}

# Sets "status", "head" and "body".
read_answer() { # text
  head=${1%%$'\r\n\r\n'*}
  body=""
  # Without a body, $(...) also takes a part of the empty line away.
  if [[ $head != "$1" ]]; then body=${1#*$'\r\n\r\n'}; fi
  status=none
  if [[ $head =~ ^HTTP/[0-9.]+\ ([0-9]{3}) ]]; then status=${BASH_REMATCH[1]}; fi
}

seconds_left() {
  left=$((max_seconds - SECONDS + start))
  [[ $left -gt 0 ]] || fail 20 "the checks need more than $max_seconds seconds"
}

ask() { # address
  local answer
  seconds_left
  answer=$(request "$left" "$1" --include) || fail 20 "no answer in the middle of the checks, curl code $?"
  read_answer "$answer"
}

# All values of a header, each on its own line. A name can have small or large letters.
header() { # name
  local line name
  while IFS= read -r line; do
    line=${line%$'\r'}
    name=${line%%:*}
    if [[ $name != "$line" && ${name,,} == "${1,,}" ]]; then echo "${line#*: }"; fi
  done <<<"$head"
}

wait_for_version() {
  local answer code=0 end=$((SECONDS + wait)) seen=no
  while true; do
    if answer=$(request 5 "$app/api/public-config" --include); then
      seen=yes
      read_answer "$answer"
      if [[ $status == 200 && $body == *"\"version\":\"$version\""* ]]; then return; fi
    else
      code=$?
    fi
    if [[ $SECONDS -ge $end ]]; then break; fi
    # Nobody writes into this pipe, so it is a pause of one second without another program.
    read -rt 1 <> <(:) || true
  done
  [[ $seen == yes ]] || fail 10 "the app gives no answer, curl code $code"
  fail 11 "the app does not show the expected version"
}

check_headers() { # name of the page, Cache-Control
  local line name forced="" host=${app#https://}
  host=${host%:*}
  # web sends no Strict-Transport-Security for these names.
  if [[ $host != localhost && $host != *.localhost ]]; then forced="max-age=31536000"; fi
  for line in "${headers[@]}" "Cache-Control: $2" "Strict-Transport-Security: $forced"; do
    name=${line%%:*}
    [[ $(header "$name") == "${line#*: }" ]] || fail 13 "$1: the header $name is missing, wrong or there twice"
  done
}

check_pages() {
  local script='"(/assets/[A-Za-z0-9._-]+-[A-Za-z0-9_-]{8}\.js)"'
  ask "$app/"
  [[ $status == 200 ]] || fail 12 "the start page has the status $status"
  check_headers "the start page" no-store
  [[ $body =~ $script ]] || fail 12 "the start page names no script with a hash"
  ask "$app${BASH_REMATCH[1]}"
  [[ $status == 200 ]] || fail 12 "the script of the start page has the status $status"
  check_headers "the script of the start page" "max-age=31536000, immutable"
}

check_guest() {
  ask "$app/api/me"
  [[ $status == 200 && $body == *'"appState":"ANONYMOUS"'* && $body == *'"roles":[]'* &&
    $body != *'"name"'* && $body != *'"email"'* ]] || fail 14 "/api/me does not answer as for a guest"
}

# 401, or 404 as long as this version has no such path. Only the service sends X-Request-Id, so an answer
# of web alone is no proof.
check_vault_path() {
  ask "$app/api/documents/00000000-0000-4000-8000-000000000000"
  [[ $status == 401 || $status == 404 ]] || fail 15 "a path of a vault has the status $status without a login"
  [[ -n $(header X-Request-Id) ]] || fail 15 "the service did not answer for a path of a vault"
}

check_internal_paths() {
  local path
  for path in /internal /internal/jobs/claim /job /job/v1/key /q /q/health/ready /ai; do
    ask "$app$path"
    [[ $status == 404 ]] || fail 16 "$path has the status $status and not 404"
  done
}

check_login() {
  local location back=$app/api/auth/callback
  back=${back//:/%3A}
  back=${back//\//%2F}
  ask "$app/api/auth/login"
  location=$(header Location)
  [[ $status == 302 && $location == "$login/realms/docvault/protocol/openid-connect/auth?"* ]] ||
    fail 17 "the login redirect does not go to the login address"
  [[ "&${location#*\?}&" == *"&redirect_uri=$back&"* && $location != *redirect_uri=*redirect_uri=* ]] ||
    fail 17 "the login redirect does not name exactly the app address"
  ask "$location"
  [[ $status == 200 && $body == *"<form"* && $body == *'name="password"'* ]] || fail 18 "the login page has no form"
}

# Days since 1970 of a day in the calendar
day_number() { # year, month, day
  local year=$((10#$1)) month=$((10#$2)) day=$((10#$3))
  if [[ $month -le 2 ]]; then
    year=$((year - 1))
    month=$((month + 12))
  fi
  days=$((year * 365 + year / 4 - year / 100 + year / 400 + (153 * (month - 3) + 2) / 5 + day - 719469))
}

# curl writes the date in the form of its TLS library: "Jan  2 03:04:05 1970 GMT" or "1970-01-02 03:04:05 GMT".
check_certificate() { # title, address
  local text now months=JanFebMarAprMayJunJulAugSepOctNovDec before days
  seconds_left
  text=$(request "$left" "$2/" --output /dev/null --write-out '%{certs}') ||
    fail 20 "no answer in the middle of the checks, curl code $?"
  # The first one is the certificate of the server.
  if [[ $text =~ [Ee]xpire\ [Dd]ate:\ *([A-Z][a-z][a-z])\ +([0-9]{1,2})\ [0-9:]+\ ([0-9]{4}) &&
    $months == *"${BASH_REMATCH[1]}"* ]]; then
    before=${months%%"${BASH_REMATCH[1]}"*}
    day_number "${BASH_REMATCH[3]}" $((${#before} / 3 + 1)) "${BASH_REMATCH[2]}"
  elif [[ $text =~ [Ee]xpire\ [Dd]ate:\ *([0-9]{4})-([0-9]{2})-([0-9]{2}) ]]; then
    day_number "${BASH_REMATCH[1]}" "${BASH_REMATCH[2]}" "${BASH_REMATCH[3]}"
  else
    fail 19 "curl does not show the end of the certificate of $1"
  fi
  printf -v now '%(%s)T' -1
  days=$((days - now / 86400))
  [[ $days -ge $min_days ]] || fail 19 "the certificate of $1 ends in $days days"
}

address='^https://[a-z0-9]([a-z0-9.-]*[a-z0-9])?(:[1-9][0-9]{0,4})?$'
[[ $# -eq 3 && $1 =~ $address && $2 =~ $address && $3 =~ ^(local|[0-9]+\.[0-9]+\.[0-9]+)$ ]] ||
  fail 2 "usage: $0 https://<app host> https://<login host> <version>"
app=$1 login=$2 version=$3
wait=${DOCVAULT_SMOKE_WAIT:-180}
[[ $wait =~ ^(0|[1-9][0-9]{0,3})$ ]] || fail 2 "DOCVAULT_SMOKE_WAIT must be a number of seconds"
command -v curl >/dev/null || fail 2 "there is no curl"

wait_for_version
start=$SECONDS
echo "ok   the app shows the expected version"
check_pages
echo "ok   the start page and its script, with all headers"
check_guest
echo "ok   without a login the app sees a guest"
check_vault_path
echo "ok   a path of a vault is refused"
check_internal_paths
echo "ok   no internal path is open"
check_login
echo "ok   the login page, for exactly this app"
check_certificate "the app" "$app"
check_certificate "the login" "$login"
echo "ok   both certificates are valid for $min_days more days"
echo "All checks are green, $((SECONDS - start)) s after the version was there"

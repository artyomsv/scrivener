#!/usr/bin/env bash
# A login as a browser does it, with curl. ci/test-keycloak-realm.sh and ci/test-keycloak-update.sh read
# this file. "work" is their folder, "address" is the address of Keycloak.
# shellcheck disable=SC2154 # "address" is set there after the start of Keycloak.
set -euo pipefail

work=${work:?set by the test}

ask() { curl -sS --max-time 20 --cacert "${ca:-$work/tls/tls.crt}" "$@"; } # curl option..., address

# What a browser shows after a request. The page stays in a file. Nobody listens on the address of the
# app, so curl ends there with a fault, and the address has the answer of Keycloak. It stays in a file too.
phone="Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.5 Mobile/15E148 Safari/604.1"
browse() { # curl option..., address
  local result back="https://app.localhost:8443/api/auth/callback?"
  result=$(ask --location --max-redirs 5 --cookie "$work/cookies" --cookie-jar "$work/cookies" \
    -A "$phone" -o "$work/page" -w '%{http_code} %{url_effective}' "$@" 2>/dev/null) || true
  printf '%s' "$result" >"$work/answer"
  if [[ $result == *" $back"* ]]; then
    if [[ $result =~ [?\&]code= ]]; then
      echo "code for the app"
    else
      grep -oE 'error=[a-z_]+' <<<"$result" || echo "back at the app"
    fi
  elif [[ $result != "200 "* ]]; then
    echo "status ${result%% *}"
  elif grep -q 'name="totpSecret"' "$work/page"; then
    echo "set-up of the second factor"
  elif grep -q 'name="otp"' "$work/page"; then
    echo "form for the one-time code"
  elif grep -q 'name="password"' "$work/page"; then
    echo "form for the password"
  else
    echo "another page"
  fi
}

login_page() { # curl option... that changes the request. With "keep", the browser is the same as before
  if [[ -z ${keep:-} ]]; then rm -f "$work/cookies"; fi
  browse --get -d client_id=docvault-web -d response_type=code -d scope=openid -d state=TEST \
    --data-urlencode "redirect_uri=${redirect:-https://app.localhost:8443/api/auth/callback}" "$@" \
    "$address/realms/docvault/protocol/openid-connect/${page:-auth}"
}

send_form() { # curl option with a field...
  local action
  action=$(sed -nE 's/.*<form [^>]*action="([^"]+)".*/\1/p' "$work/page" | sed -n '1s/&amp;/\&/gp')
  browse "$@" "${action:-$address/TEST-no-form}"
}

one_time_code() { # reads the key from the last page or from "key_page", as an app does with the picture
  node -e '
    const [, key] = /name="totpSecret" value="([^"]+)"/.exec(require("node:fs").readFileSync(process.argv[1], "utf8")) ?? [, "none"];
    const step = Buffer.alloc(8);
    step.writeBigUInt64BE(BigInt(Math.floor(Date.now() / 30000)));
    const hash = require("node:crypto").createHmac("sha1", key).update(step).digest();
    const number = hash.readUInt32BE(hash[19] & 15) & 0x7fffffff;
    process.stdout.write(String(number % 1000000).padStart(6, "0"));' "${key_page:-$work/page}"
}

send_second_factor() { # one-time code. The key of the set-up comes from the last page
  sed -nE 's/.*name="totpSecret" value="([^"]+)".*/\1/p' "$work/page" | tr -d '\n' >"$work/totp-secret"
  send_form --data-urlencode "totpSecret@$work/totp-secret" -d "totp=$1" -d userLabel=TEST
}

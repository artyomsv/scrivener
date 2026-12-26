#!/usr/bin/env bash
# Runs the tests of e2e with the headless shell of ci/tools.lock, or with the browser of this file that
# E2E_BROWSER names. The browser and Node trust the local
# CA of deploy/local/init.sh, so no test ignores a certificate fault (part 11, section 7.1).
#
#   ci/browser-tests.sh <ca.crt> <argument of "playwright test">...
#
# When the CA is in the secrets folder of a stack (secrets/tls/ca.crt), the tests get this folder: it has
# the secret of the client that makes users, and the tests write the secrets of these users into its
# folder "e2e". Then the output comes at the end, and a line with a secret is replaced.
#
# Exit code 2: there is no CA or no browser. 1 also when the output had a secret. All others are from
# Playwright. Linux only. Needs certutil (package libnss3-tools) and the packages of e2e
# (ci/npm-projects.sh).
set -euo pipefail

if [[ $# -eq 0 || ! -f $1 ]]; then
  echo "browser-tests: there is no CA file '${1:-}'" >&2
  exit 2
fi
ca=$(realpath -- "$1")
shift
cd "$(dirname "$0")/.."

browsers=$(ci/browser-folder.sh "${E2E_BROWSER:-chromium-headless-shell}") || exit 2
home=$(mktemp -d)
trap 'rm -rf "$home"' EXIT
# Chromium reads the CAs of a person from the home folder. With an own one, the CA of a test never
# gets into the browser of the person.
store=$home/.pki/nssdb
mkdir -p "$store"
if ! certutil -d "sql:$store" -N --empty-password ||
  ! certutil -d "sql:$store" -A -n docvault-local-ca -t C,, -i "$ca"; then
  echo "browser-tests: the browser cannot get the CA" >&2
  exit 2
fi

# Firefox takes a CA only from a file with rules. Playwright tells it the name of this file.
jq -n --arg ca "$ca" '{ policies: { Certificates: { Install: [$ca] } } }' >"$home/firefox.json"

in_e2e() { # command...
  (cd e2e && HOME=$home PLAYWRIGHT_BROWSERS_PATH=$browsers NODE_EXTRA_CA_CERTS=$ca \
    PLAYWRIGHT_FIREFOX_POLICIES_JSON=$home/firefox.json "$@")
}

# WebKit reads only the CAs of the system. So its processes, and no other ones, see a longer file in this
# place. The computer keeps its own file. Needs sudo without a question, as on a CI machine.
in_longer_list() { # command...
  local system=/etc/ssl/certs/ca-certificates.crt keep
  keep=HOME,PLAYWRIGHT_BROWSERS_PATH,NODE_EXTRA_CA_CERTS,E2E_RUN,E2E_SECRETS_FOLDER
  keep+=,E2E_BASE_URL,E2E_LOGIN_URL,E2E_USER_SOURCE,PLAYWRIGHT_JSON_OUTPUT_FILE
  cat "$system" "$ca" >"$home/ca-certificates.crt"
  # shellcheck disable=SC2016 # The inner shell reads them.
  in_e2e sudo --non-interactive --preserve-env="$keep" \
    unshare --mount -- bash -euc 'mount --bind "$1" "$2"; shift 2; exec setpriv "$@"' bash \
    "$home/ca-certificates.crt" "$system" --reuid "$(id -u)" --regid "$(id -g)" --init-groups \
    env HOME="$home" PATH="$PATH" "$@"
}

playwright() {
  local command=("$(command -v node)" node_modules/@playwright/test/cli.js test "$@")
  if [[ ${E2E_BROWSER:-} == webkit ]]; then
    in_longer_list "${command[@]}"
  else
    in_e2e "${command[@]}"
  fi
}

secrets=$(dirname "$(dirname "$ca")")
if [[ ! -f $secrets/oidc_accounts ]]; then
  playwright "$@"
  exit
fi
E2E_RUN=$(od -An -v -N4 -tx1 /dev/urandom | tr -d ' \n')
export E2E_RUN E2E_SECRETS_FOLDER=$secrets
code=0
playwright "$@" >"$home/output" 2>&1 || code=$?
if ! ci/hide-secrets.sh "$secrets" <"$home/output"; then
  echo "browser-tests: the output had a secret of the stack or of a user, or the check did not run" >&2
  if [[ $code -eq 0 ]]; then code=1; fi
fi
exit "$code"

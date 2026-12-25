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

playwright() {
  (cd e2e && HOME=$home PLAYWRIGHT_BROWSERS_PATH=$browsers NODE_EXTRA_CA_CERTS=$ca \
    node node_modules/@playwright/test/cli.js test "$@")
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

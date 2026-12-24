#!/usr/bin/env bash
# Runs the tests of e2e with the headless shell of ci/tools.lock. The browser and Node trust the local
# CA of deploy/local/init.sh, so no test ignores a certificate fault (part 11, section 7.1).
#
#   ci/browser-tests.sh <ca.crt> <argument of "playwright test">...
#
# Exit code 2: there is no CA or no browser. All others are from Playwright. Linux only. Needs certutil
# (package libnss3-tools) and the packages of e2e (ci/npm-projects.sh).
set -euo pipefail

if [[ $# -eq 0 || ! -f $1 ]]; then
  echo "browser-tests: there is no CA file '${1:-}'" >&2
  exit 2
fi
ca=$(realpath -- "$1")
shift
cd "$(dirname "$0")/.."

browsers=$(ci/browser-folder.sh) || exit 2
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

cd e2e
HOME=$home PLAYWRIGHT_BROWSERS_PATH=$browsers NODE_EXTRA_CA_CERTS=$ca \
  node node_modules/@playwright/test/cli.js test "$@"

#!/usr/bin/env bash
# Loads the browser of the browser tests and prints the folder for PLAYWRIGHT_BROWSERS_PATH. Playwright
# loads its browsers without a hash, so the row in ci/tools.lock does it. Run "npm ci" in e2e first.
#
#   PLAYWRIGHT_BROWSERS_PATH=$(ci/browser-folder.sh [name in ci/tools.lock])
#
# Without a name it is the small headless shell. "chromium" is the full browser.
set -euo pipefail
cd "$(dirname "$0")/.."

name=${1:-chromium-headless-shell}
list=e2e/node_modules/playwright-core/browsers.json

fail() {
  echo "browser-folder: $1" >&2
  exit 1
}

[[ -f $list ]] || fail "there is no $list, run npm ci in e2e"
row=$(jq -r --arg name "$name" '.browsers[] | select(.name == $name) | "\(.revision) \(.browserVersion)"' "$list")
read -r revision version <<<"$row"
[[ $revision =~ ^[0-9]+$ && $version =~ ^[0-9.]+$ ]] || fail "no good entry for $name in $list"
# A new Playwright needs a new row.
awk -v name="$name" -v part="/$version/" '$1 == name && index($4, part) { good = 1 } END { exit !good }' ci/tools.lock ||
  fail "Playwright wants $name $version, and ci/tools.lock has another version"

program=$(ci/load-tool.sh "$name")
content=$(dirname "$(dirname "$program")")
# Playwright looks for the browser in a folder with this name.
browsers=$(dirname "$content")/browsers
mkdir -p "$browsers"
ln -sfn "$content" "$browsers/${name//-/_}-$revision"
echo "$browsers"

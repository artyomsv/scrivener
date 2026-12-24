#!/usr/bin/env bash
# Opens the start page and the internal component page of ui in a real browser, with the CSP of part
# 08, section 21: no CSP report, no request to another origin, the theme before the first paint. It
# also makes pictures for a person, with the mock-up beside the built components (part 10, section
# 14.3). Needs Docker, openssl, jq and the result of ci/npm-projects.sh.
#
#   ci/component-page.sh <new folder>
#
# The new folder keeps the key of the pages for ci/report-guard.sh. The pictures are in
# e2e/component-page/test-results. E07-06 brings the web image. Until then a foreign nginx stands
# for it.
set -euo pipefail
cd "$(dirname "$0")/.."

[[ $# -eq 1 ]] || {
  echo "usage: $0 <new folder>" >&2
  exit 2
}
secrets=$1
work=$(mktemp -d)
container=docvault-component-page
clean_up() {
  docker rm --force "$container" >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap clean_up EXIT

fail() {
  echo "FAIL $1"
  exit 1
}

# The text block of the section, in one line. It is the only place of the policy.
read_policy() {
  awk '/^## 21\. / { on = 1 } on && /^```/ { n++; next } on && n == 1 { print } n == 2 { exit }' \
    docs/spec/08-user-interface.md | paste -sd ' ' -
}

# One mock-up in a new folder below pages/.
make_mock() {
  local page=$1 folder=$work/pages/$2
  mkdir "$folder"
  cp "$(dirname "$page")"/*.{css,js} ui/src/design/fonts/archivo-latin.woff2 "$folder/"
  # The mock-up loads its font from another origin. It gets the font of the app.
  sed '/fonts\.g/d' "$page" >"$folder/$(basename "$page")"
  cat >>"$folder/tokens.css" <<'EOF'
@font-face {
  font-family: "Archivo";
  src: url("archivo-latin.woff2") format("woff2");
  font-weight: 100 900;
  font-stretch: 62% 125%;
}
EOF
}

start_pages() {
  local image name=app.localhost policy served
  policy=$(read_policy)
  [[ $policy == "default-src 'none'; script-src 'self'; style-src 'self';"*"'script'" ]] ||
    fail "part 08, section 21 has no policy that this script can read: $policy"
  sed "s|THE_POLICY|$policy|" e2e/component-page/nginx.conf >"$work/nginx.conf"
  cp -R ui/dist ui/build/components "$work/pages/"
  make_mock design/mocks/kit/demo.html mock
  # The chosen version. design/reference is made from it.
  make_mock design/mocks/v1-desk/index.html mock/desk
  image=$(awk '$1 == "nginx-unprivileged" { print $3 }' deploy/images.lock)
  mkdir "$secrets"
  openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -noenc -days 2 \
    -subj "/CN=TEST" -addext "subjectAltName=DNS:$name" \
    -keyout "$secrets/server.key" -out "$secrets/server.crt" 2>/dev/null
  docker run --detach --name "$container" --user "$(id -u):$(id -g)" --read-only --tmpfs /tmp \
    --cap-drop ALL --security-opt no-new-privileges --network host \
    --volume "$secrets:/tls:ro" --volume "$work/pages:/pages:ro" \
    --volume "$work/nginx.conf:/etc/nginx/conf.d/default.conf:ro" \
    "$image" >/dev/null
  if ! served=$(curl --silent --show-error --fail --head --cacert "$secrets/server.crt" \
    --retry 20 --retry-delay 1 --retry-all-errors --max-time 5 \
    "https://$name:8443/component-page/components.html"); then
    docker logs "$container"
    fail "nginx does not show the pages"
  fi
  grep -qiF "content-security-policy: $policy" <<<"$served" || fail "the page comes without the policy"
  echo "ok   the pages come with the policy of part 08, section 21"
}

[[ -d e2e/node_modules && -d ui/dist && -d ui/build/components ]] || fail "run ci/npm-projects.sh first"
PLAYWRIGHT_BROWSERS_PATH=$(ci/browser-folder.sh)
export PLAYWRIGHT_BROWSERS_PATH
mkdir "$work/pages"
start_pages
cd e2e
node node_modules/@playwright/test/cli.js test --config component-page/playwright.config.ts

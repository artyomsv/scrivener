#!/usr/bin/env bash
# Opens the internal component page of ui in a real browser, behind the image "web": its nginx, its
# configuration and its headers. Only the folder with the pages is another one, because the component
# page is not in the image. No CSP report, no line in the console, no request to another origin. A
# planted fault in web/nginx.conf must be reported. It also makes pictures for a person, with the
# mock-up beside the built components (part 10, section 14.3).
#
#   ci/component-page.sh <new folder>
#
# The new folder keeps the secrets of the pages in local/secrets for ci/report-guard.sh. The pictures are in
# e2e/component-page/test-results. ci/test-web.sh compares the headers with the specification. Needs the
# image and the outputs of ci/build.sh, Linux with Docker, Node, curl, certutil, git, jq and openssl.
# Port 8443 must be free.
set -euo pipefail
cd "$(dirname "$0")/.."

[[ $# -eq 1 ]] || {
  echo "usage: $0 <new folder>" >&2
  exit 2
}
stack=$1
ca=$stack/local/secrets/tls/ca.crt
mock=e2e/component-page/mock
container=docvault-component-page
work=$(mktemp -d)
clean_up() {
  docker rm --force "$container" >/dev/null 2>&1 || true
  rm -rf "$work" "$mock"
}
trap clean_up EXIT

fail() {
  echo "FAIL $1"
  exit 1
}

# One mock-up in a new folder. The browser test gives it to the browser, because the policy of the
# server blocks its inline styles.
make_mock() { # folder in design/mocks, page, new folder
  local from=$work/design/mocks/$1 page=$2 folder=$3
  mkdir "$folder"
  cp "$from"/*.{css,js} ui/src/design/fonts/archivo-latin.woff2 "$folder/"
  # The mock-up loads its font from another origin. It gets the font of the app.
  sed '/fonts\.g/d' "$from/$page" >"$folder/$page"
  cat >>"$folder/tokens.css" <<'EOF'
@font-face {
  font-family: "Archivo";
  src: url("archivo-latin.woff2") format("woff2");
  font-weight: 100 900;
  font-stretch: 62% 125%;
}
EOF
}

# "design" is read from the commit, because ci/build.sh deletes the folder in CI.
make_mocks() {
  git archive HEAD design/mocks | tar -x -C "$work"
  rm -rf "$mock"
  make_mock kit demo.html "$mock"
  # The chosen version. design/reference is made from it.
  make_mock v1-desk index.html "$mock/desk"
}

# The page stands in the place of the start page, so it has the same paths and the same rules.
make_pages() {
  cp -R ui/build/components "$work/pages"
  mv "$work/pages/components.html" "$work/pages/index.html"
  # The user of the image is not the user of this machine.
  chmod -R u=rwX,go=rX "$work/pages"
}

# In an own folder, so the secrets of a stack on this machine stay as they are.
make_certificates() {
  mkdir -p "$stack/local"
  cp deploy/images.lock "$stack/"
  cp deploy/local/init.sh "$stack/local/"
  "$stack/local/init.sh" >/dev/null
  mkdir -m 755 "$work/tls"
  install -m 644 "$ca" "$work/tls/ca.crt"
  install -m 644 "$stack/local/secrets/tls/web.crt" "$work/tls/tls.crt"
  install -m 644 "$stack/local/secrets/tls/web.key" "$work/tls/tls.key"
}

# Started as in ci/web-cases.sh. No service answers behind /api.
start_web() { # word for docker run...
  docker rm --force "$container" >/dev/null 2>&1 || true
  docker run --detach --name "$container" --network host --read-only \
    --tmpfs /tmp:size=64m,mode=1777,noexec,nosuid --cap-drop ALL --security-opt no-new-privileges \
    --volume "$work/tls:/run/tls:ro" --volume "$work/pages:/srv/ui:ro" \
    --env DOCVAULT_PUBLIC_HOST=app.localhost --env DOCVAULT_PUBLIC_HOST_PORT=app.localhost:8443 \
    --env DOCVAULT_UPSTREAM=vault-service.localhost:8443 "$@" web:local >/dev/null
  if ! curl --silent --show-error --fail --output "$work/served" --cacert "$ca" --retry 20 --retry-delay 1 \
    --retry-all-errors --max-time 5 https://app.localhost:8443/; then
    docker logs "$container"
    fail "web does not answer"
  fi
  cmp -s "$work/served" "$work/pages/index.html" || fail "web shows another page"
}

open_in_browser() { # word for Playwright...
  ci/browser-tests.sh "$ca" --config component-page/playwright.config.ts "$@"
}

# It comes first, because each run deletes the pictures of the one before.
test_planted_fault() {
  sed "s/script-src 'self'/script-src 'none'/" web/nginx.conf >"$work/nginx.conf"
  ! cmp -s web/nginx.conf "$work/nginx.conf" || fail "the planted fault changed nothing"
  chmod 644 "$work/nginx.conf"
  start_web --volume "$work/nginx.conf:/app/nginx.conf:ro"
  if open_in_browser --timeout 10000 --grep "picture of the page: desktop-light en" >"$work/log" 2>&1 ||
    ! grep -q 'finding: CSP at / "script-src' "$work/log"; then
    cat "$work/log"
    fail "the browser does not report a script that the policy blocks"
  fi
  echo "ok   planted fault: the browser reports a script that the policy blocks"
}

docker image inspect web:local >/dev/null 2>&1 || fail "run ci/build.sh first: there is no image web:local"
[[ -d ui/build/components ]] || fail "run ci/build.sh first: there is no ui/build/components"
[[ -d e2e/node_modules ]] || (cd e2e && npm ci --ignore-scripts --no-audit --no-fund)
make_mocks
make_pages
make_certificates
test_planted_fault
start_web
open_in_browser || fail "the component page has a fault in the browser"
echo "ok   the component page opens behind the image web without a finding"

#!/usr/bin/env bash
# Opens the internal component page of ui in a real browser, behind the image "web": its nginx, its
# configuration and its headers. Only the folder with the pages is another one, because the component
# page is not in the image. No CSP report, no line in the console, no request to another origin. A
# planted fault in web/nginx.conf must be reported. It also makes pictures for a person, with the
# mock-up beside the built components (part 10, section 14.3).
#
#   ci/component-page.sh <new folder> [firefox] [webkit]
#
# With the name of a browser, a new vault code is entered and two tabs are locked in this one, and nothing
# else is tested. The full run does this (part 11, section 7.6).
# The new folder keeps the secrets of the pages in local/secrets for ci/report-guard.sh. The pictures are in
# e2e/component-page/test-results. ci/test-web.sh compares the headers with the specification. Needs the
# image and the outputs of ci/build.sh, Linux with Docker, Node, curl, certutil, git, jq and openssl.
# Port 8443 must be free.
set -euo pipefail
cd "$(dirname "$0")/.."

[[ $# -ge 1 ]] || {
  echo "usage: $0 <new folder> [firefox] [webkit]" >&2
  exit 2
}
stack=$1
shift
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
  ci/browser-tests.sh "$ca" --config component-page/playwright.config.ts --project=chromium "$@"
}

in_other_browser() { # browser, CA
  E2E_BROWSER=$1 ci/browser-tests.sh "$2" --config component-page/playwright.config.ts "--project=$1"
}

# The browser must trust our CA, and not each one.
test_other_browser() { # browser
  local code=0
  in_other_browser "$1" "$work/other.crt" >"$work/log" 2>&1 || code=$?
  if [[ $code -ne 1 ]] || ! grep -qiE 'page\.goto: .*(certificate|SEC_ERROR_UNKNOWN_ISSUER)' "$work/log"; then
    cat "$work/log"
    fail "$1 with another CA: exit code $code, or another reason"
  fi
  echo "ok   $1 refuses the page with another CA"
  in_other_browser "$1" "$ca" || fail "$1 has a fault with the vault code"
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

# Part 11, section 7.8. Red tests with a code that no file knows, so its form is searched. "TEST ways"
# plants each way in which a mask can miss a code: a colour or another sign inside it, a cut, a cause.
test_code_reports() {
  local copy=$work/copy code=0 results red
  results=$copy/e2e/component-page/test-results
  mkdir "$copy"
  cp -R ci e2e "$copy/"
  cat >"$copy/e2e/component-page/planted.ts" <<'TS'
import type { Page } from "@playwright/test";
import type { VaultCode } from "../fixtures/vaultCode.ts";
import { open } from "./page.ts";
import { answerCalls, codeField, press, SAVE, UNLOCK } from "./vaultCodePage.ts";
export async function showCode(page: Page, vaultCode: VaultCode) {
  await open(page, "light", "en");
  await answerCalls(page);
  await press(page, SAVE, "Put a new code");
  await vaultCode.readFrom(codeField(page, SAVE));
  await vaultCode.enter(codeField(page), "password app");
  await press(page, UNLOCK, "Show the vault code");
}
TS
  cat >"$copy/e2e/component-page/TestPlanted.spec.ts" <<'TS'
import { expect, test } from "../fixtures/vaultCode.ts";
import { showCode } from "./planted.ts";
import { codeField } from "./vaultCodePage.ts";
test("TEST red", async ({ page, vaultCode }) => {
  await showCode(page, vaultCode);
  await expect(codeField(page)).toHaveValue("TEST-nobody", { timeout: 1000 });
});
test("TEST ways", async ({ page, vaultCode }) => {
  await showCode(page, vaultCode);
  const field = codeField(page);
  const code = await field.inputValue();
  const [start, end] = [code.slice(0, 22), code.slice(22)];
  const soft = expect.configure({ soft: true, timeout: 1000 });
  await soft(field).toHaveValue(`${code.slice(0, 2)}TEST`);
  await soft(field).toHaveValue(`${code.slice(0, 20)}??${code.slice(22)}`);
  await soft(field).toHaveValue(`TEST${code.slice(-2)}`);
  soft([{ code }]).toEqual([{ code: "TEST" }]);
  soft(`${start}\n${end}`).toBe("TEST");
  soft(code.replaceAll("-", "&#45;")).toBe("TEST");
  soft(`${start}...`).toBe("TEST");
  throw new Error("TEST outer", { cause: new Error(`TEST cause ${code}`) });
});
// A key that the test has not read, in the form of RecoveryKeySheet. So the mask does not know it.
test("TEST sheet", async ({ page, vaultCode }) => {
  await showCode(page, vaultCode);
  // With elements: the policy of the page refuses HTML as text.
  await page.evaluate(() => {
    const all = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    const signs = Array.from(crypto.getRandomValues(new Uint8Array(36)), (byte) => all.charAt(byte % 32)).join("");
    const add = (parent: HTMLElement, name: string, text = "") => {
      const element = document.createElement(name);
      element.textContent = text;
      parent.append(element);
      return element;
    };
    document.body.replaceChildren();
    const section = add(document.body, "section");
    section.setAttribute("aria-label", "TEST sheet");
    const groups = add(section, "p");
    for (let start = 0; start < 32; start += 4) add(groups, "span", signs.slice(start, start + 4));
    add(add(section, "p", "Check group: "), "span", signs.slice(32));
  });
  const sheet = page.getByRole("region", { name: "TEST sheet" });
  await expect(sheet).toHaveText("TEST-nobody", { timeout: 1000 });
});
test("TEST request and console", async ({ page, vaultCode }) => {
  await showCode(page, vaultCode);
  await codeField(page).evaluate(async (field: HTMLInputElement) => {
    const body = field.value;
    for (const form of document.forms) form.reset();
    console.log(`TEST line ${body}`);
    await fetch("/api/TEST", { method: "POST", body });
  });
});
TS
  cat >"$copy/e2e/component-page/TestTrace.spec.ts" <<'TS'
import { expect, test } from "../fixtures/vaultCode.ts";
import { showCode } from "./planted.ts";
test.use({ trace: "on" });
test("TEST trace", async ({ page, vaultCode }) => {
  await showCode(page, vaultCode);
  expect(1).toBe(2);
});
TS
  "$copy/ci/browser-tests.sh" "$ca" --config component-page/playwright.config.ts --project=chromium \
    component-page/Test >"$work/log" 2>&1 || code=$?
  node ci/code-in-log.mjs "$work/log" || fail "the log of a red test holds a vault code"
  if [[ $code -ne 1 ]] || ! grep -qF '5 failed' "$work/log" ||
    ! grep -qF 'TEST cause (a vault code)' "$work/log" ||
    ! grep -qF 'The vault code stayed in: request' "$work/log" ||
    ! grep -qF 'TEST line (a vault code)' "$work/log"; then
    cat "$work/log"
    fail "planted fault: a vault code in a request and in the console: exit code $code, or another reason"
  fi
  echo "ok   planted fault: a vault code in a request and in the console, and the log does not show it"

  mv "$results"/TestTrace-* "$work/"
  # Else the test says nothing about the texts of the page.
  for red in red sheet; do
    grep -qF '(a vault code)' "$results"/TestPlanted-TEST-$red*/error-context.md ||
      fail "the test TEST $red had no code on its page"
  done
  ci/report-guard.sh "$results" "$stack/local/secrets" || fail "the reports of a red test hold a vault code"
  [[ -z $(find "$results" -name '*.zip' -o -name '*.png') ]] ||
    fail "a red test with a code has a trace or a picture"
  mkdir "$work/traces"
  mv "$work"/TestTrace-* "$work/traces/"
  code=0
  ci/report-guard.sh "$work/traces" "$stack/local/secrets" >"$work/log" 2>&1 || code=$?
  if [[ $code -ne 1 ]] || ! grep -q 'trace\.zip:.*\.trace: a vault code' "$work/log"; then
    cat "$work/log"
    fail "planted fault: a trace with a vault code: exit code $code, or another reason"
  fi
  echo "ok   planted fault: a trace with a vault code"
}

docker image inspect web:local >/dev/null 2>&1 || fail "run ci/build.sh first: there is no image web:local"
[[ -d ui/build/components ]] || fail "run ci/build.sh first: there is no ui/build/components"
[[ -d e2e/node_modules ]] || (cd e2e && npm ci --ignore-scripts --no-audit --no-fund)
make_mocks
make_pages
make_certificates
if [[ $# -gt 0 ]]; then
  start_web
  openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -noenc -days 2 -subj "/CN=TEST" \
    -keyout "$work/other.key" -out "$work/other.crt" 2>/dev/null
  for browser in "$@"; do test_other_browser "$browser"; done
  echo "ok   a new vault code works in: $*"
  exit
fi
test_planted_fault
start_web
test_code_reports
open_in_browser || fail "the component page has a fault in the browser"
echo "ok   the component page opens behind the image web without a finding"

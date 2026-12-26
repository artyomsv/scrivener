#!/usr/bin/env bash
# Tests ci/npm-projects.sh in a copy of this repository: a small made project for the install
# scripts, then the real projects ui and e2e with planted faults. Needs Node, jq and the network.
set -euo pipefail
cd "$(dirname "$0")/.."

export NO_COLOR=1
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
tree=$work/tree

fail() {
  cat "$work/log"
  echo "FAIL $1"
  exit 1
}

expect() { # title, exit code, project
  local code=0
  "$tree/ci/npm-projects.sh" "$3" >"$work/log" 2>&1 || code=$?
  [[ $code -eq $2 ]] || fail "$1: exit code $code and not $2"
  echo "ok   $1"
}

finds() { # text that the last command must have printed
  grep -qF -- "$1" "$work/log" || fail "the output does not name '$1'"
  echo "ok   found: $1"
}

plant() { # path. The content comes from standard input
  mkdir -p "$(dirname "$tree/$1")"
  cat >"$tree/$1"
}

make_package() { # name. A package whose install script reads its input and leaves a file
  mkdir -p "$work/$1"
  cat >"$work/$1/package.json" <<EOF
{"name": "$1", "version": "0.0.0", "scripts": {"postinstall": "cat >/dev/null; echo TEST >ran.txt"}}
EOF
  (cd "$work/$1" && npm pack --silent --ignore-scripts --pack-destination "$tree/e2e" >/dev/null)
}

test_install_scripts() {
  local table=$tree/ci/npm-install-scripts.allowed
  mkdir "$tree/e2e"
  make_package test-allowed
  make_package test-refused
  plant e2e/package.json <<'EOF'
{
  "name": "test-e2e",
  "private": true,
  "scripts": {"typecheck": "true", "lint": "true", "test": "true", "build": "true"},
  "dependencies": {
    "test-allowed": "file:test-allowed-0.0.0.tgz",
    "test-refused": "file:test-refused-0.0.0.tgz"
  }
}
EOF
  (cd "$tree/e2e" && npm install --package-lock-only --ignore-scripts --no-audit --no-fund >/dev/null)

  echo "e2e test-allowed TEST reason" >>"$table"
  expect "install scripts: one of two is in the list" 0 e2e
  finds "The install script of test-refused did not run"
  [[ -f $tree/e2e/node_modules/test-allowed/ran.txt ]] || fail "the permitted script did not run"
  [[ ! -e $tree/e2e/node_modules/test-refused/ran.txt ]] || fail "a refused script ran"
  echo "ok   only the permitted script ran"

  echo "e2e test-missing TEST reason" >>"$table"
  expect "install scripts: a row without a package" 1 e2e
  finds "test-missing is not installed"
}

test_ui() {
  plant ui/src/app/TestType.ts <<<'export const planted: number = "TEST";'
  plant ui/src/app/TestImplied.ts <<<'window.setTimeout("1", 0);'
  plant ui/src/features/home/TestImport.ts <<<'import "../documents/TestOther";'
  plant ui/src/features/documents/TestOther.ts <<<'export {};'
  plant ui/src/app/TestFault.test.ts <<'EOF'
import { expect, it } from "vitest";
it("TEST planted fault", () => {
  expect(1).toBe(2);
});
EOF
  # An answer that is used as something else than the OpenAPI file says.
  plant ui/src/app/TestAnswer.ts <<'EOF'
import { apiFetch } from "../api/apiFetch";
export const planted = async (): Promise<number> =>
  (await apiFetch("/api/public-config", { userAction: false })).appName;
EOF
  # A changed record of the API, but the types are old.
  sed -i 's/"filePages"/"plantedPages"/' "$tree/ui/src/api/openapi.json"

  # One key less in German.
  sed -i '/^msgid "nav.home"$/,/^$/d' "$tree/ui/src/i18n/locales/de.po"

  # A component with an own colour and a token that nobody has.
  plant ui/src/design/TestColour.module.css <<<'.test { color: #000000; background: var(--color-test); }'
  plant ui/src/design/TestColour.tsx <<<'export const planted = <path fill="#000000" />;'

  # A code without a text in any language.
  sed -i "/^| 400 | .malformed_request. |/i | 400 | \`test_code\` | TEST |" "$tree/docs/spec/README.md"

  expect "ui: planted faults" 1 ui
  finds "TestType.ts"
  finds "TestAnswer.ts"
  finds "RED  ui: typecheck"
  finds '"features/home" must not import "features/documents"'
  finds "no-implied-eval"
  finds "RED  ui: lint"
  finds "TEST planted fault"
  finds "generated.ts is made from this openapi.json, else run: npm run api-types"
  finds "de: nav.home has no text"
  finds "en: error.test_code has no text"
  finds "de: error.test_code has no text"
  finds "design/TestColour.module.css: .test: #000000 is a colour value"
  finds "design/TestColour.module.css: .test: --color-test is no token"
  finds "design/TestColour.tsx: #000000 is a colour value"
  finds "RED  ui: test"
  finds "RED  ui: build"
}

# T-PER-07 of part 10. The sources are good again, so only the size is wrong.
test_budget() {
  local code=0
  git ls-files -z -- ui docs/spec/README.md | xargs -0 cp --parents -t "$tree"
  (cd "$tree/ui" && npm run build) >"$work/log" 2>&1 || fail "ui: the build without a planted fault is red"
  finds "ok   files: names, source maps and budgets"

  # Random text, so it stays large when it is compressed.
  plant ui/src/app/TestLarge.ts <<<"export const planted = \"$(head -c 90000 /dev/urandom | base64 -w 0)\";"
  echo 'void import("./TestLarge").then(({ planted }) => (document.title = planted));' >>"$tree/ui/src/app/main.tsx"
  (cd "$tree/ui" && npm run build) >"$work/log" 2>&1 || code=$?
  [[ $code -ne 0 ]] || fail "ui: a chunk over its budget leaves the build green"
  grep -qE '^RED  files: assets/TestLarge-.*: [0-9]+ bytes compressed, max 60000$' "$work/log" ||
    fail "the build does not name the chunk over its budget"
  echo "ok   ui: a chunk over its budget"
}

test_e2e() {
  plant e2e/fixtures/TestType.ts <<<'export const planted: number = "TEST";'
  plant e2e/tests/test/TestLint.spec.ts <<'EOF'
import { test } from "@playwright/test";
test.use({ bypassCSP: true });
test("TEST a @pr", async ({ page }) => {
  await page.locator(".test").click();
  await page.waitForTimeout(1);
});
EOF
  plant e2e/tests/test/TestTags.spec.ts <<'EOF'
import { test } from "@playwright/test";
test("TEST b @pr @serial", () => {});
test("TEST c @stage", () => {});
test("TEST d @private", () => {});
EOF
  plant e2e/TestFault.test.ts <<'EOF'
import { expect, it } from "vitest";
it("TEST planted fault", () => {
  expect(1).toBe(2);
});
EOF

  expect "e2e: planted faults" 1 e2e
  finds "TestType.ts"
  finds "RED  e2e: typecheck"
  finds "Without the CSP the tests prove nothing about it"
  finds "Find an element by its role and name"
  finds "'waitForTimeout' is restricted"
  finds "RED  e2e: lint"
  finds "TEST planted fault"
  finds "RED  e2e: test"

  # The list of Playwright: which project runs which test.
  local all="a c d" want got project
  want=$(printf '%s\n' "pr a" "serial b" "serial-firefox b" "serial-webkit b" "stage c" "full-chromium $all" "full-firefox $all" "full-webkit $all")
  got=$(for project in pr serial serial-firefox serial-webkit stage full-chromium full-firefox full-webkit; do
    echo "$project $(sed -n "s/^ *\[$project\] .* TEST \([a-z]\) @.*/\1/p" "$work/log" | sort | paste -sd ' ' -)"
  done)
  [[ $got == "$want" ]] || fail "e2e: a project runs other tests: $got"
  echo "ok   e2e: the tags choose the tests of each project"
}

mkdir "$tree"
git ls-files -z -- ci ui docs/spec/README.md design/brand/tokens.css vault-crypto/src/test/vectors/suite-1.json | xargs -0 cp --parents -t "$tree"
test_install_scripts
test_ui
test_budget
# The made project had the name e2e. Now comes the real one.
rm -rf "$tree/e2e"
git ls-files -z -- ci e2e | xargs -0 cp --parents -t "$tree"
test_e2e
echo "All planted faults were found"

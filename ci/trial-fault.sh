#!/usr/bin/env bash
# Trial only, never merge: plants one fault.
set -euo pipefail
cd "$(dirname "$0")/.."
java=vault-service/src/main/java/docvault/service
edit() { # file, sed command
  cp "$1" "$RUNNER_TEMP/before"
  sed -i "$2" "$1"
  ! cmp -s "$1" "$RUNNER_TEMP/before" || { echo "the fault changed nothing" >&2; exit 1; }
  diff "$RUNNER_TEMP/before" "$1" || true
}
case $1 in
  none) ;;
  lock) edit $java/vault/LockResource.java 's/case THIS -> lock.lockThis(context, login);/case THIS -> context.put("TEST", login);/' ;;
  untested-code) edit ui/src/app/setup/useSetup.ts 's/return "AGAIN";/return "CHECK";/' ;;
  early-upload) edit $java/web/NeedsFilter.java 's/return state == AppState.SETUP \&\& !isOfTheVault$/return state == AppState.SETUP \&\& !isOfTheVault \&\& !path.startsWith("\/api\/uploads")/' ;;
  key-twice) edit ui/src/session/unlockKey.ts 's/^    return await apiFetch(/    void fetch(`\/api\/public-config?TEST=${btoa(String.fromCharCode(...unlockKey))}`);\n&/' ;;
  kept-vault) edit e2e/fixtures/vaultUser.ts '/^    await lockInService(page);$/d' ;;
  red-stored)
    cat >e2e/tests/unlock/TestStored.spec.ts <<'TS'
import { me } from "../../fixtures/login.ts";
import { expect, test } from "../../fixtures/vaultUser.ts";
import { makeVault } from "../documents/newVault.ts";
test("TEST red with the vault of the worker", { tag: "@pr" }, async ({ page, openVault }) => {
  await openVault(makeVault);
  expect((await me(page)).appState).toBe("TEST-nobody");
});
TS
    ;;
esac
# ci/build.sh takes only a committed tree.
git add -A
git -c user.name=TEST -c user.email=test@localhost commit --quiet --allow-empty --no-verify -m "TEST fault"

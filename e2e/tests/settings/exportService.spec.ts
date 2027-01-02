import { expect, test } from "../../fixtures/exportService.ts";
import { makeVault } from "../documents/newVault.ts";
import { partButton } from "./export.ts";
import { file, load, namesIn, prepare, textIn, upload } from "./exportParts.ts";

// P26 with the real service and real downloads of the browser. The flag is on only for the tests with this
// fixture. exportCut.spec.ts has the part that is cut: 10 runs of both need more than 3 minutes on one machine.

const TAGS = { tag: ["@serial", "@FR-09", "@FR-06"] };

test(
  "T-UIX-10 a part is a file with the originals, and after a lock the next one waits for the unlock",
  TAGS,
  async ({ page, makeUser, vaultCode }) => {
    await makeVault(page, await makeUser("is set up"), vaultCode);
    const main = page.getByRole("main");
    await upload(page, [file("TEST-one", 3000), file("TEST-two", 3000)]);
    await prepare(page, vaultCode);
    await expect(main).toContainText(/2 parts, \d+ kB together/);

    const first = await load(page, "Download: part 1");
    expect(first.suggestedFilename()).toBe("export-1.zip");
    const names = await namesIn(first);
    const original = names.find((name) => name.startsWith("originals/"));
    expect(original).toMatch(/^originals\/00001_TEST-(one|two)\.pdf$/);
    expect(names).toContain("SHA256SUMS");
    expect(names).not.toContain("missing.csv");
    // The page names these numbers.
    await expect(main).toContainText(
      '"Uploads without an original" and "Entries that do not open" must be 0',
    );
    const readme = await textIn(first, "README.txt");
    expect(readme).toMatch(/^Uploads without an original: +0\r?$/m);
    expect(readme).toMatch(/^Entries that do not open: +0\r?$/m);
    // The key of this vault, by its kind.
    expect(await textIn(first, "data/vault.json")).toContain('"VAULT_CODE"');
    expect(await textIn(first, "data/vault.csv")).toContain("Key: vault code");
    expect(await textIn(first, original ?? "")).toMatch(/^%PDF-1\.4 TEST-/);
    await expect(main).toContainText(/Started at \d\d:\d\d/);
    await expect(main).not.toContainText("Runs now");

    const id = /exports\/([^/]+)\/parts/.exec(first.url())?.[1] ?? "";
    expect(id).toMatch(/^[\da-f-]{36}$/);
    const kept = await page.evaluate(() =>
      JSON.stringify([
        document.title,
        window.location.href,
        history.state,
        Object.entries(localStorage),
        Object.entries(sessionStorage),
        document.cookie,
      ]),
    );
    expect(kept).not.toContain(id);

    await page.getByRole("button", { name: "Lock now" }).first().click();
    await expect(main).toContainText("You have a list of parts of an export.");
    await expect(partButton(page, 2)).toHaveCount(0);
    const path = `/api/exports/${id}/parts/2`;
    await expect
      .poll(async () => (await page.request.get(path)).status())
      .toBe(423);

    await vaultCode.enter(
      page.getByLabel("Vault code", { exact: true }),
      "password app",
      0,
    );
    await page.getByRole("button", { name: "Unlock", exact: true }).click();
    // The same list, without a new check.
    const second = await load(page, "Download: part 2");
    expect(second.suggestedFilename()).toBe("export-2.zip");
    expect((await namesIn(second)).join()).toMatch(/originals\/00002_TEST-/);
  },
);

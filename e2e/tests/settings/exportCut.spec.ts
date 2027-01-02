import { breakNewestFile } from "../../fixtures/storedFile.ts";
import { expect, test } from "../../fixtures/vaultUser.ts";
import { makeVault } from "../documents/newVault.ts";
import { file, load, namesIn, prepare, textIn, upload } from "./exportParts.ts";

// P26 with the real service: a file that is broken in the store cuts the download. It breaks the newest file of
// all persons, so it runs alone.

const TAGS = { tag: ["@serial", "@FR-09", "@FR-06"] };
const LARGE = 4_000_000;

test(
  "T-UIX-10 a part that is cut is a failed download, and the next try names the broken file",
  TAGS,
  async ({ page, makeUser, vaultCode }) => {
    await makeVault(page, await makeUser("is set up"), vaultCode);
    await upload(page, [file("TEST-large", LARGE)]);
    await breakNewestFile(LARGE);
    await prepare(page, vaultCode);
    const main = page.getByRole("main");

    const cut = await load(page, "Download: part 1");
    expect(cut.suggestedFilename()).toBe("export-1.zip");
    expect(await cut.failure()).not.toBeNull();
    // The page does not know it, so it says only what it knows.
    await expect(main).toContainText(/Started at \d\d:\d\d/);
    await expect(main).toContainText(
      "If your browser shows a failed download, or if a ZIP file does not open, download this part again.",
    );

    const again = await load(page, "Download again: part 1");
    expect(await namesIn(again)).toContain("missing.csv");
    expect(await textIn(again, "missing.csv")).toContain("file_damaged");
    expect(await textIn(again, "README.txt")).toMatch(
      /^Uploads without an original: +1\r?$/m,
    );
  },
);

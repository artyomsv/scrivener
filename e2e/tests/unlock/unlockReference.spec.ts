import { expect, test } from "../../fixtures/listeners.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import {
  codeField,
  enterTestCode,
  openKeyFields,
  openUnlock,
  TEST_CODE,
  TOO_MANY,
} from "./unlock.ts";

const REFUSED = { code: "unlock_failed", status: 422 };
const FAULTS = [
  ["refused", REFUSED, "This key does not open your vault."],
  [
    "capacity",
    { code: "vault_capacity_reached", status: 503 },
    "Too many vaults are open at the moment.",
  ],
  ["too-many", TOO_MANY, "Possible again in 4 minutes."],
  [
    "damaged",
    { code: "method_list_damaged", status: 409 },
    "The vault stays closed.",
  ],
] as const;

function pictureOf(state: string): string[] {
  return [`reference-p03-${state}-desktop-light.png`];
}

test(
  "T-REF-01 the unlock page beside the reference",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    const paths = await openUnlock(page);
    // The page takes the reason once, so it must be there before the next one is stored.
    await expect(codeField(page)).toBeFocused();
    await page.evaluate(() => {
      sessionStorage.setItem("docvault.lock", "IDLE");
    });
    await page.reload();
    await expect(page.getByRole("main")).toContainText("Locked after 15");
    expect(await compareWithReference(page, "p03", "ready")).toEqual([
      "reference-p03-ready-desktop-light.png",
      "reference-p03-ready-desktop-dark.png",
      "reference-p03-ready-phone-light.png",
    ]);

    await openKeyFields(page);
    expect(await compareWithReference(page, "p03", "recovery")).toEqual(
      pictureOf("recovery"),
    );
    await page
      .getByRole("button", { name: "Use the vault code", exact: true })
      .click();
    await expect(codeField(page)).toBeFocused();

    await codeField(page).fill(TEST_CODE.replace(/M$/, "N"));
    await codeField(page).press("Enter");
    await expect(page.getByRole("main")).toContainText("There is a mistake");
    expect(await compareWithReference(page, "p03", "mistake")).toEqual(
      pictureOf("mistake"),
    );

    const goOn = paths.hold();
    await enterTestCode(codeField(page));
    await expect(
      page.getByRole("button", { name: "Opening the vault..." }),
    ).toBeVisible();
    expect(await compareWithReference(page, "p03", "working")).toEqual(
      pictureOf("working"),
    );
    paths.refuseOnce(REFUSED);
    goOn();
    await expect(page.getByRole("main")).toContainText("This key does not");
    for (const [state, fault, sentence] of FAULTS) {
      await page.reload();
      paths.refuseOnce(fault);
      await enterTestCode(codeField(page));
      await expect(page.getByRole("main")).toContainText(sentence);
      expect(await compareWithReference(page, "p03", state)).toEqual(
        pictureOf(state),
      );
    }
  },
);

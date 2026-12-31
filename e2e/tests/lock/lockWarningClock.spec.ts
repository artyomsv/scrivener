import { expect, test } from "../../fixtures/listeners.ts";
import { openDocument, OpenVault, warning } from "./lock.ts";

// The times of the vault are those of the service (part 08, section 3.7).

const WRONG = 3 * 60 * 60_000;

test(
  "the warning has the time of the service, with a wrong clock of the device and after a sleep",
  { tag: ["@pr", "@no-repeat", "@FR-06"] },
  async ({ page }) => {
    const vault = new OpenVault();
    vault.tellsTime = true;
    vault.locksAtEnd = true;
    vault.endIn(115);
    await vault.start(page);
    await page.clock.install({ time: Date.now() + WRONG });
    await openDocument(page);
    const end = await page.evaluate(
      (time) =>
        new Date(time).toLocaleTimeString("en-GB", {
          hour: "2-digit",
          minute: "2-digit",
        }),
      vault.idleEnd ?? "",
    );
    await expect(warning(page)).toContainText(
      `It locks at ${end}, in 2 minutes, because nothing was done.`,
    );
    await page.keyboard.press("Escape");
    await expect(warning(page)).toHaveCount(0);

    /** The timers of the page stand still in this time. */
    async function sleep(seconds: number): Promise<void> {
      vault.pass(seconds);
      await page.clock.setSystemTime(vault.now() + WRONG);
    }

    await sleep(60);
    await expect(warning(page)).toContainText("in 1 minute,", {
      timeout: 3_000,
    });
    await sleep(60);
    await expect(page).toHaveURL(/\/unlock$/, { timeout: 3_000 });
    await expect(page.getByRole("alertdialog")).toHaveCount(0);
    await expect(page.getByRole("banner")).not.toContainText("Vault open");
    expect(vault.activities).toBe(0);
  },
);

import { pageFaults } from "../../fixtures/accessibility.ts";
import { compareWithReference } from "../../fixtures/reference.ts";
import { expect, test } from "../../fixtures/vaultCode.ts";
import {
  newCodeField,
  openVault,
  press,
  showCode,
  turnOnSetup,
  VaultPaths,
} from "./setup.ts";

// "Stop and continue later" logs the user out, so it asks first. setupContinue.spec.ts really logs out.

const WORDS = {
  en: {
    read: "I have read this",
    show: "Show my vault code",
    later: "Stop and continue later",
    keep: "Keep the code that you saved until a new code has passed its test.",
    showKey: "Show my recovery key",
    keepKey: "Keep the paper until a new key has passed its test.",
  },
  de: {
    read: "Ich habe das gelesen",
    show: "Meinen Tresorcode anzeigen",
    later: "Aufhören und später weitermachen",
    keep: "Behalten Sie den gespeicherten Code, bis ein neuer Code die Prüfung bestanden hat.",
    showKey: "Meinen Wiederherstellungsschlüssel anzeigen",
    keepKey:
      "Behalten Sie das Papier, bis ein neuer Schlüssel die Prüfung bestanden hat.",
  },
};

test(
  "with the code on the page, the logout asks first, with the keyboard only",
  { tag: ["@pr", "@no-repeat", "@NFR-65"] },
  async ({ page, vaultCode }) => {
    await new VaultPaths().start(page);
    await turnOnSetup(page);
    await page.goto("/setup");
    await showCode(page);
    await vaultCode.readFrom(newCodeField(page));

    const later = page.getByRole("button", { name: WORDS.en.later });
    const dialog = page.getByRole("dialog", { name: `${WORDS.en.later}?` });
    await later.focus();
    await page.keyboard.press("Enter");
    await expect(dialog.getByRole("heading")).toBeFocused();
    await expect(dialog).toContainText("This logs you out.");
    await expect(dialog).toContainText(WORDS.en.keep);
    await page.keyboard.press("Escape");
    await expect(dialog).toHaveCount(0);
    await expect(later).toBeFocused();

    await page.keyboard.press("Enter");
    await dialog.getByRole("button", { name: "Stay here" }).press("Enter");
    await expect(dialog).toHaveCount(0);
    // The code is still there, and the set-up goes on with it.
    expect(await vaultCode.places()).toContain("field");
    await press(page, "I have saved the code");
    await expect(
      page.getByRole("heading", { name: "Enter the code that you saved" }),
    ).toBeFocused();
  },
);

test(
  "the logout shows that it runs, and nobody can stop it",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    await new VaultPaths().start(page);
    await turnOnSetup(page);
    // With 204 the browser stays on the page, and for the page the logout still runs. A request that
    // waits is no way: Playwright does not look at a page while it opens another one.
    let calls = 0;
    await page.route("**/api/auth/logout", async (route) => {
      calls += 1;
      await route.fulfill({ status: 204 });
    });
    await page.goto("/setup");
    await press(page, WORDS.en.read);
    await press(page, WORDS.en.later);
    const dialog = page.getByRole("dialog");
    await dialog.getByRole("link", { name: "Log out", exact: true }).click();
    await expect(
      dialog.getByRole("button", { name: /^Logging you out/ }),
    ).toBeVisible();
    await expect(dialog.getByRole("button", { name: "Stay here" })).toHaveCount(
      0,
    );
    await page.keyboard.press("Escape");
    await expect(dialog).toBeVisible();
    expect(calls).toBe(1);
  },
);

test(
  "a slow logout that has ended the login opens the welcome page",
  { tag: ["@pr", "@NFR-65"] },
  async ({ page }) => {
    await page.clock.install();
    await new VaultPaths().start(page);
    await turnOnSetup(page);
    await page.route("**/api/auth/logout", (route) =>
      route.fulfill({ status: 204 }),
    );
    await page.goto("/setup");
    await press(page, WORDS.en.later);
    const dialog = page.getByRole("dialog");
    await dialog.getByRole("link", { name: "Log out", exact: true }).click();
    await expect(
      dialog.getByRole("button", { name: /^Logging you out/ }),
    ).toBeVisible();
    // The cookie is gone, but the next page does not come.
    await page.route("**/api/me", (route) =>
      route.fulfill({
        json: { appState: "ANONYMOUS", roles: [], version: "TEST-0.0.1" },
      }),
    );
    await page.clock.runFor("05");
    await expect(page).toHaveURL(/\/setup$/);
    await page.clock.runFor("06");
    await expect(page).toHaveURL(/\/welcome$/);
    await expect(dialog).toHaveCount(0);
  },
);

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });
    const { read, show, later, keep, showKey, keepKey } = WORDS[language];

    test(
      `T-REF-01, T-A11-01, T-A11-03 and T-A11-05 on the question before the logout: ${language}`,
      { tag: ["@pr", "@NFR-65"] },
      async ({ page }) => {
        await page.clock.install();
        await new VaultPaths().start(page);
        await turnOnSetup(page);
        await page.goto("/setup");
        await press(page, read);
        await press(page, show);
        await press(page, later);
        await expect(page.getByRole("dialog")).toContainText(keep);
        const files = await compareWithReference(
          page,
          "leave-unsaved",
          "dialog",
          `stop-setup-${language}`,
        );
        expect(files).toHaveLength(2);
        // The component library speaks a busy button in an element of its own for 7 seconds.
        await page.clock.runFor("10");
        expect(await pageFaults(page, "P02")).toEqual([]);
      },
    );

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the question with the longest text: ${language}`,
      { tag: ["@pr", "@NFR-65"] },
      async ({ page }) => {
        await page.clock.install();
        const paths = new VaultPaths();
        paths.save("ACTIVE");
        await paths.start(page);
        await turnOnSetup(page);
        await page.goto("/setup");
        await openVault(page);
        await press(page, showKey);
        await press(page, later);
        const dialog = page.getByRole("dialog");
        await expect(dialog).toContainText(keepKey);
        await page.setViewportSize({ width: 390, height: 844 });
        const [link, button] = await Promise.all(
          [dialog.getByRole("link"), dialog.getByRole("button")].map((each) =>
            each.boundingBox(),
          ),
        );
        // Both fill their line: no empty place beside the link.
        const { x = 0, width = 0 } = link ?? {};
        const gap = (button?.x ?? 0) - x - width;
        expect(gap).toBeGreaterThan(0);
        expect(gap).toBeLessThan(20);
        const room = await dialog.boundingBox();
        const end = (button?.x ?? 0) + (button?.width ?? 0);
        expect((room?.x ?? 0) + (room?.width ?? 0) - end).toBeLessThan(24);
        await page.clock.runFor("10");
        expect(await pageFaults(page, "P02")).toEqual([]);
      },
    );
  });
}

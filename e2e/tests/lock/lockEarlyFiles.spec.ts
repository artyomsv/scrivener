import { expect, test } from "../../fixtures/listeners.ts";
import { openDocument, OpenVault } from "./lock.ts";

// The files of the unlock page load after the lock. WebKit looks once, about 3 seconds after the load of the page,
// for files that a link has asked for and nobody has used, and writes a warning for each. A lock can come at any
// time, so no link may ask for them. The styles are held back: the links of Vite wait unused for them.

test(
  "NFR-67 a lock whose styles come late loads its programs at once and with no link",
  { tag: ["@pr", "@no-repeat", "@FR-06", "@NFR-67"] },
  async ({ page }) => {
    const vault = new OpenVault();
    await vault.start(page);
    await openDocument(page);
    const programs: string[] = [];
    page.on("request", (request) => {
      const { pathname } = new URL(request.url());
      if (/^\/assets\/.*\.js$/.test(pathname)) programs.push(pathname);
    });
    const held = Promise.withResolvers<undefined>();
    let styles = 0;
    await page.route(/\/assets\/[^/]*\.css$/, async (route) => {
      styles += 1;
      await held.promise;
      await route.continue();
    });
    // The head of the page: no element there has a role.
    const countLinks = () =>
      page.evaluate(
        () =>
          [...document.head.children].filter(
            (part) =>
              part instanceof HTMLLinkElement &&
              ["modulepreload", "preload"].includes(part.rel),
          ).length,
      );
    const before = await countLinks();

    await page.getByRole("button", { name: "Lock now" }).first().click();
    await expect(page).toHaveURL(/\/unlock$/);
    await expect.poll(() => styles).toBeGreaterThan(0);
    // The page itself and what it needs, before one style is there.
    for (const name of ["/unlock-", "/TextField-"]) {
      await expect
        .poll(() => programs.some((file) => file.includes(name)))
        .toBe(true);
    }
    expect(await countLinks()).toBe(before);

    held.resolve(undefined);
    await expect(page.getByLabel("Vault code", { exact: true })).toBeVisible();
  },
);

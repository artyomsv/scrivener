import { expect, expectRefusal, test } from "../../fixtures/listeners.ts";
import {
  confirmExport,
  FakeExport,
  openExport,
  openParts,
  PAGE,
  partButton,
  prepareButton,
} from "./export.ts";

const TAGS = { tag: ["@pr", "@FR-09"] };
const LOCKED = "You have a list of parts of an export.";

test(
  "T-UIX-10 an export only with the keyboard: the focus is never lost, and a second list asks again",
  TAGS,
  async ({ page }) => {
    const service = new FakeExport();
    await service.start(page);
    await openExport(page);
    const main = page.getByRole("main");
    const warning = main.getByText("The files are not encrypted.");
    await expect(warning).toBeVisible();

    await prepareButton(page).press("Enter");
    await expect(page.getByRole("dialog").getByRole("textbox")).toBeFocused();
    await page.keyboard.press("Escape");
    await expect(prepareButton(page)).toBeFocused();
    expect(service.exports).toEqual([]);

    await prepareButton(page).press("Enter");
    await confirmExport(page);
    const title = main.getByRole("heading", { level: 2, name: "Export" });
    await expect(title).toBeFocused();
    await expect(warning).toBeVisible();

    const first = partButton(page, 1);
    await first.press("Enter");
    const running = page.getByRole("button", { name: "Runs now: part 1" });
    await expect(running).toBeFocused();
    await expect(partButton(page, 2)).toHaveAccessibleDescription(
      "Wait until the part that runs is ready.",
    );
    // The service says after a moment that it has ended, and the same button keeps the focus.
    await expect(
      page.getByRole("button", { name: "Download again: part 1" }),
    ).toBeFocused();
    await expect(main).toContainText(/Started at \d\d:\d\d/);

    await page.getByRole("button", { name: "Make a new list" }).press("Enter");
    await expect(title).toBeFocused();
    await expect(warning).toBeVisible();
    await prepareButton(page).press("Enter");
    await expect(page.getByRole("dialog")).toBeVisible();
    expect(service.exports).toHaveLength(1);
    await confirmExport(page);
    await expect(partButton(page, 1)).toBeVisible();
    expect(service.exports).toHaveLength(2);
    expect(service.exports).not.toContain("");
  },
);

test(
  "T-UIX-10 Back, a second tab and a reload: the list is only in the page that made it",
  TAGS,
  async ({ page }) => {
    const service = new FakeExport();
    await service.start(page);
    await openParts(page);
    await expect(page).toHaveTitle(/^Export - \w+$/);
    await expect(page).toHaveURL(new RegExp(`${PAGE}$`));
    const kept = await page.evaluate(() =>
      JSON.stringify([
        Object.entries(localStorage),
        Object.entries(sessionStorage),
        document.cookie,
        history.state,
        window.name,
      ]),
    );
    expect(kept).not.toContain("0000000000e1");

    await page
      .getByRole("navigation", { name: "Topics" })
      .getByRole("link", { name: "Account" })
      .click();
    const offer = page.getByRole("link", { name: "Export first" });
    await expect(page.getByRole("main")).toContainText(
      "The export does not have everything yet.",
    );
    await offer.click();
    await expect(partButton(page, 1)).toBeVisible();
    await page.goBack();
    await expect(offer).toBeVisible();
    await page.goForward();
    await expect(partButton(page, 1)).toBeVisible();

    const other = await page.context().newPage();
    await openExport(other);
    await expect(prepareButton(other)).toBeVisible();
    await expect(partButton(other, 1)).toHaveCount(0);
    await other.close();

    // A newer list has taken its place. This page hears of it at the next press.
    service.list = "over";
    expectRefusal(page, { path: /^\/api\/exports\/[^/]+$/, status: 404 });
    await partButton(page, 1).click();
    await expect(page.getByRole("main")).toContainText(
      "The list of parts is no longer valid.",
    );
    await expect(partButton(page, 1)).toHaveCount(0);

    service.list = "good";
    await openParts(page);
    await page.reload();
    await expect(prepareButton(page)).toBeVisible();
    await expect(partButton(page, 1)).toHaveCount(0);
  },
);

test(
  "T-UIX-10 a lock while the list is made leaves no list",
  TAGS,
  async ({ page }) => {
    const service = new FakeExport();
    const plan = Promise.withResolvers<undefined>();
    service.planWaits = plan.promise;
    await service.start(page);
    await openExport(page);
    await prepareButton(page).click();
    await confirmExport(page);
    await expect(page.getByRole("main")).toContainText("Making the list");
    await page.getByRole("button", { name: "Lock now" }).first().click();
    await expect(
      page.getByRole("heading", { name: "Unlock your vault" }),
    ).toBeVisible();
    plan.resolve(undefined);
    await expect(page.getByRole("main")).not.toContainText(LOCKED);
  },
);

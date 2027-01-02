import { expect, test } from "../../fixtures/listeners.ts";
import {
  confirmExport,
  FakeExport,
  openExport,
  openParts,
  partButton,
  prepareButton,
} from "./export.ts";

const TAGS = { tag: ["@pr", "@no-repeat", "@FR-09", "@FR-06"] };
const LOCKED = "You have a list of parts of an export.";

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

test(
  "T-UIX-10 after a lock no part can be pressed, and the page says what goes on and what waits",
  TAGS,
  async ({ page }) => {
    const service = new FakeExport();
    await service.start(page);
    await openParts(page);
    await partButton(page, 1).click();
    const main = page.getByRole("main");
    await expect(main).toContainText("Runs now");
    await page.getByRole("button", { name: "Lock now" }).first().click();
    await expect(main).toContainText(LOCKED);
    await expect(main).toContainText("A part that runs");
    await expect(page.getByRole("button", { name: /: part \d/ })).toHaveCount(
      0,
    );
    await expect(page).not.toHaveTitle(/0000|export-\d/);
    await expect(page).not.toHaveURL(/0000/);
  },
);

import path from "node:path";
import { expect, expectRefusal, test } from "../../fixtures/listeners.ts";
import { takePicture } from "../../fixtures/picture.ts";
import {
  compareWithReference,
  showWholePage,
} from "../../fixtures/reference.ts";
import {
  type AccountState,
  comeBack,
  FakeAccount,
  openAccount,
  openAfterLostDeletion,
} from "./account.ts";

const TAGS = { tag: ["@pr", "@NFR-65"] };
const DESKTOP = { width: 1280, height: 900 };
const PHONE = { width: 390, height: 844 };
const PICTURES = path.join(import.meta.dirname, "../../test-results/pictures");

/** The state here, the one of the reference, and a sentence that shows that the page is ready. */
const STATES: readonly (readonly [AccountState, string, string])[] = [
  ["no-vault", "no-vault", "You have no finished vault yet"],
  ["closing", "closing", "Your account is deleted on 08.01.1970."],
  ["running", "running", "The deletion runs. It cannot be stopped."],
  // The reference has no picture for these two, so they stand beside the normal state.
  ["off", "ready", "The app cannot delete an account yet."],
  ["locked", "ready", "Your vault is locked."],
];

test(
  "T-REF-01 the page of the account beside the reference",
  TAGS,
  async ({ page }) => {
    const service = new FakeAccount();
    await service.start(page);
    await openAccount(page);
    const main = page.getByRole("main");
    await expect(main).toContainText("Can you use the vault code");
    expect(await compareWithReference(page, "p27", "ready")).toEqual([
      "reference-p27-ready-desktop-light.png",
      "reference-p27-ready-desktop-dark.png",
      "reference-p27-ready-phone-light.png",
    ]);
    for (const [state, reference, sentence] of STATES) {
      service.state = state;
      await page.reload();
      await expect(main).toContainText(sentence);
      // The button to cancel takes no press in its first moment, and looks like it.
      await expect(main.getByRole("button", { disabled: true })).toHaveCount(0);
      const names = await compareWithReference(page, "p27", reference, state);
      expect(names).toContain(`reference-p27-${state}-desktop-light.png`);
    }
  },
);

test(
  "T-REF-01 the word to type, the new login and the error beside the reference",
  TAGS,
  async ({ page }) => {
    await page.setViewportSize(DESKTOP);
    const service = new FakeAccount();
    await service.start(page);
    await openAccount(page);
    const main = page.getByRole("main");
    async function compare(reference: string, shown = reference) {
      const names = await compareWithReference(page, "p27", reference, shown);
      expect(names).toEqual([`reference-p27-${shown}-desktop-light.png`]);
    }

    await page.getByRole("button", { name: "Go on to delete" }).click();
    await expect(main).toContainText("now and for good");
    await compare("confirm");

    service.state = "locked";
    service.isOldLogin = true;
    await comeBack(page, "ASKED");
    await expect(main).toContainText("in 7 days");
    await compare("confirm", "confirm-later");

    expectRefusal(page, { path: /^\/api\/account\/deletion$/, status: 403 });
    await page.getByRole("textbox").fill("DELETE");
    await page.getByRole("button", { name: /in 7 days$/ }).click();
    await expect(main).toContainText("Log in again to confirm that it is you.");
    await compare("fresh-login");

    await comeBack(page, "AWAY");
    await expect(main).toContainText("The login service does not answer now.");
    await compare("fresh-login", "login-away");

    service.state = "error";
    expectRefusal(page, { path: /^\/api\/account$/, status: 500 });
    await page.reload();
    await expect(main).toContainText("The account cannot be shown.");
    await compare("error");
  },
);

/** The reference has no German page, so these pictures stand alone. */
const GERMAN: readonly (readonly [AccountState, string])[] = [
  ["ready", "Können Sie den Tresorcode"],
  ["off", "Die App kann ein Konto noch nicht löschen."],
  ["closing", "Ihr Konto wird am 08.01.1970 gelöscht."],
  ["running", "Das Löschen läuft."],
];

test.describe(() => {
  test.use({ locale: "de-CH" });

  test(
    "the page of the account in German on a phone",
    TAGS,
    async ({ page }) => {
      const service = new FakeAccount();
      await service.start(page);
      await page.setViewportSize(PHONE);
      await openAccount(page);
      const main = page.getByRole("main");
      async function picture(name: string): Promise<void> {
        await showWholePage(page);
        await takePicture(page, {
          path: path.join(PICTURES, `p27-${name}-390-de.png`),
          scale: "css",
        });
        await page.setViewportSize(PHONE);
      }
      for (const [state, sentence] of GERMAN) {
        service.state = state;
        await page.reload();
        await expect(main).toContainText(sentence);
        await expect(main.getByRole("button", { disabled: true })).toHaveCount(
          0,
        );
        await picture(state);
      }
      service.state = "locked";
      await comeBack(page, "ASKED");
      await expect(main).toContainText("in 7 Tagen");
      await picture("confirm-later");
      service.state = "gone";
      await openAfterLostDeletion(page);
      await expect(main).toContainText("vielleicht gelöscht");
      await picture("possibly-deleted");
    },
  );
});

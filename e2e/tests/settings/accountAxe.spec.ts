import { pageFaults } from "../../fixtures/accessibility.ts";
import { expect, expectRefusal, test } from "../../fixtures/listeners.ts";
import {
  comeBack,
  FakeAccount,
  openAccount,
  openAfterLostDeletion,
} from "./account.ts";

// See startPageAxe.spec.ts.
test.use({ trace: "off" });

const TAGS = { tag: ["@pr", "@NFR-65"] };

const WORDS = {
  en: {
    off: "The app cannot delete an account yet.",
    ready: "Can you use the vault code or the recovery key?",
    locked: "Your vault is locked. Unlock it first.",
    "no-vault": "You have no finished vault yet",
    closing: "Your account is deleted on 08.01.1970.",
    running: "The deletion runs. It cannot be stopped.",
    error: "The account cannot be shown.",
    goOn: "Go on to delete",
    now: "now and for good",
    later: "in 7 days",
    away: "The login service does not answer now.",
    possibly: "Your account is possibly deleted.",
  },
  de: {
    off: "Die App kann ein Konto noch nicht löschen.",
    ready: "Können Sie den Tresorcode oder den Wiederherstellungsschlüssel",
    locked: "Ihr Tresor ist gesperrt. Entsperren Sie ihn zuerst.",
    "no-vault": "Sie haben noch keinen fertigen Tresor",
    closing: "Ihr Konto wird am 08.01.1970 gelöscht.",
    running: "Das Löschen läuft. Es kann nicht gestoppt werden.",
    error: "Das Konto kann nicht angezeigt werden.",
    goOn: "Weiter zum Löschen",
    now: "jetzt und für immer",
    later: "in 7 Tagen",
    away: "Der Anmeldedienst antwortet jetzt nicht.",
    possibly: "Ihr Konto ist vielleicht gelöscht.",
  },
};

for (const language of ["en", "de"] as const) {
  test.describe(() => {
    test.use({ locale: language === "en" ? "en-GB" : "de-CH" });
    const words = WORDS[language];

    for (const state of [
      "off",
      "ready",
      "locked",
      "no-vault",
      "closing",
      "running",
      "error",
    ] as const) {
      test(
        `T-A11-01, T-A11-03 and T-A11-05 on the page of the account, ${state}: ${language}`,
        TAGS,
        async ({ page }) => {
          const service = new FakeAccount();
          service.state = state;
          await service.start(page);
          if (state === "error") {
            expectRefusal(page, { path: /^\/api\/account$/, status: 500 });
          }
          await openAccount(page);
          await expect(page.getByRole("main")).toContainText(words[state]);
          expect(await pageFaults(page, "P27")).toEqual([]);
        },
      );
    }

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the word to type and the login that is away: ${language}`,
      TAGS,
      async ({ page }) => {
        const service = new FakeAccount();
        await service.start(page);
        await openAccount(page);
        const main = page.getByRole("main");
        await page.getByRole("button", { name: words.goOn }).click();
        await expect(main).toContainText(words.now);
        expect(await pageFaults(page, "P27")).toEqual([]);

        service.state = "locked";
        await comeBack(page, "ASKED");
        await expect(main).toContainText(words.later);
        expect(await pageFaults(page, "P27")).toEqual([]);

        await comeBack(page, "AWAY");
        await expect(main).toContainText(words.away);
        expect(await pageFaults(page, "P27")).toEqual([]);
      },
    );

    test(
      `T-A11-01, T-A11-03 and T-A11-05 on the welcome page when the account can be gone: ${language}`,
      TAGS,
      async ({ page }) => {
        const service = new FakeAccount();
        await service.start(page);
        await openAccount(page);
        service.state = "gone";
        await openAfterLostDeletion(page);
        await expect(page.getByRole("main")).toContainText(words.possibly);
        expect(await pageFaults(page, "P01")).toEqual([]);
      },
    );
  });
}

import type { Page } from "@playwright/test";
import { axeFaults } from "../fixtures/axe.ts";
import { expect, test } from "../fixtures/listeners.ts";
import { open, pictureOfPart, VIEWS } from "./page.ts";

// The form of part 08, section 16, in a real browser: focus, keyboard and storage.

const TITLE = "Form of a record";

function form(page: Page) {
  return page.getByRole("region", { name: TITLE });
}

function issuer(page: Page) {
  return form(page).getByRole("textbox", { name: "Name of the issuer" });
}

async function answer(page: Page, name: string) {
  await form(page).getByRole("button", { name, exact: true }).click();
}

/** Fills each needed field, and stays in the first one. */
async function fill(page: Page) {
  const fields = form(page);
  await fields.getByRole("button", { name: /Year of issue$/ }).click();
  await page.getByRole("option", { name: "1970" }).click();
  await fields.getByRole("radio", { name: "TEST Person 1" }).focus();
  await page.keyboard.press("Space");
  await fields.getByRole("checkbox", { name: "I have read this" }).focus();
  await page.keyboard.press("Space");
  await fields.getByRole("textbox", { name: "Notiz" }).fill("CANARY-note");
  await issuer(page).fill("CANARY-issuer");
}

for (const { name, theme, width, height } of VIEWS) {
  test(
    `a refused form, with a picture and without a fault for axe: ${name}`,
    { tag: "@NFR-65" },
    async ({ page }) => {
      await page.setViewportSize({ width, height });
      await open(page, theme, "de");
      await issuer(page).focus();
      await page.keyboard.press("Enter");
      const summary = form(page).getByRole("group", {
        name: "Prüfen Sie die markierten Felder.",
      });
      await expect(summary).toBeFocused();
      await expect(summary.getByRole("link")).toHaveCount(4);
      expect(await axeFaults(page)).toEqual([]);
      await pictureOfPart(page, TITLE, `form-refused-${name}`);
    },
  );
}

test("each link of the summary goes to its field with the keyboard", async ({
  page,
}) => {
  await open(page, "light", "en");
  await issuer(page).focus();
  await page.keyboard.press("Enter");
  const fields = form(page);
  for (const [link, field] of [
    ["Name of the issuer", issuer(page)],
    ["Year of issue", fields.getByRole("button", { name: /Year of issue$/ })],
    ["Person", fields.getByRole("radio", { name: "TEST Person 1" })],
    ["I have read this", fields.getByRole("checkbox")],
  ] as const) {
    await fields.getByRole("link", { name: link, exact: true }).focus();
    await page.keyboard.press("Enter");
    await expect(field).toBeFocused();
  }
  expect(new URL(page.url()).hash).toBe("");
});

test("a refused save keeps the input and the key, and nothing is stored", async ({
  page,
}) => {
  await open(page, "light", "en");
  const fields = form(page);
  await fill(page);
  const save = fields.getByRole("button", { name: "Save", exact: true });
  await save.dblclick();
  await expect(fields).toContainText("Calls: 1. Keys: 1. Unsaved: yes.");
  await expect(issuer(page)).toBeDisabled();
  await expect(fields.getByRole("button", { name: "Saving..." })).toBeFocused();

  await answer(page, "Server refuses");
  const summary = fields.getByRole("group", {
    name: "Check the marked fields.",
  });
  await expect(summary).toBeFocused();
  await expect(summary).toContainText("TEST-unknown: This value is too small.");
  await expect(issuer(page)).toHaveValue("CANARY-issuer");
  await expect(issuer(page)).toHaveAccessibleDescription(
    "This entry is not possible here. The name on the paper.",
  );

  await save.click();
  await answer(page, "Server fails");
  await expect(
    fields.getByRole("group", { name: /^Something went wrong/ }),
  ).toBeFocused();
  await expect(fields).toContainText("Calls: 2. Keys: 1. Unsaved: yes.");

  const stored = await page.evaluate(async () => ({
    names: [...Object.keys(localStorage), ...Object.keys(sessionStorage)],
    databases: (await indexedDB.databases()).length,
    caches: (await caches.keys()).length,
    text: JSON.stringify([
      Object.entries(localStorage),
      Object.entries(sessionStorage),
      history.state,
      document.cookie,
      document.title,
      location.href,
    ]),
  }));
  expect(stored.names.sort()).toEqual(["docvault.lang", "docvault.theme"]);
  expect(stored).toMatchObject({ databases: 0, caches: 0 });
  expect(stored.text).not.toContain("CANARY-");

  await save.click();
  await answer(page, "Server saves");
  await expect(fields).toContainText("Calls: 3. Keys: 1. Unsaved: no.");
  await expect(fields.getByRole("group", { name: /^Something/ })).toHaveCount(
    0,
  );
});

test("Enter saves, and the field has the focus again", async ({ page }) => {
  await open(page, "light", "en");
  await fill(page);
  await issuer(page).press("Enter");
  await expect(issuer(page)).toBeDisabled();
  // A click would move the focus to the button of the sample.
  await form(page)
    .getByRole("button", { name: "Server saves" })
    .dispatchEvent("click");
  await expect(form(page)).toContainText("Unsaved: no.");
  await expect(issuer(page)).toBeFocused();
});

test("leaving asks only with unsaved input", async ({ page }) => {
  await open(page, "light", "en");
  const fields = form(page);
  const cancel = fields.getByRole("button", { name: "Cancel" });
  await cancel.click();
  await expect(fields).toContainText("Left: 1.");

  await issuer(page).fill("TEST");
  await cancel.click();
  const question = page.getByRole("dialog", { name: "Leave without saving?" });
  await question.getByRole("button", { name: "Stay here" }).click();
  await expect(question).toHaveCount(0);
  await expect(cancel).toBeFocused();
  await expect(issuer(page)).toHaveValue("TEST");
  await expect(fields).toContainText("Left: 1.");

  await cancel.click();
  await question.getByRole("button", { name: "Leave", exact: true }).click();
  await expect(fields).toContainText("Unsaved: no. Left: 2.");
});

test("a reload asks only with unsaved input", async ({ page }) => {
  await open(page, "light", "en");
  let asked = 0;
  page.on("dialog", (dialog) => {
    asked += 1;
    void dialog.accept();
  });
  await page.reload();
  expect(asked).toBe(0);
  // Without a real click, the browser never asks.
  await issuer(page).click();
  await page.keyboard.type("TEST");
  await page.reload();
  await expect(issuer(page)).toHaveValue("");
  expect(asked).toBe(1);
});

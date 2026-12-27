import { accessibilityFaults } from "../../fixtures/accessibility.ts";
import { expect, passwordField, test as login, LOGIN_WORDS } from "../../fixtures/login.ts";
import { test } from "../../fixtures/listeners.ts";
import { KeysVault, openKeys } from "../settings/keys.ts";
import type { Page } from "@playwright/test";

test.use({ trace: "off", screenshot: "off" });
const SMALL = { width: 320, height: 568 };
const WIDE = { width: 1280, height: 720 };

const wait = (page: Page, ms: number) =>
  page.evaluate((time) => new Promise<void>((done) => { setTimeout(() => { done(); }, time); }), ms);

const buttons = (page: Page) =>
  page.evaluate(() =>
    [...document.querySelectorAll("button")].map((each) => {
      const style = getComputedStyle(each);
      let hidden = "";
      for (let part: Element | null = each; part !== null; part = part.parentElement)
        if (getComputedStyle(part).display === "none") hidden = part.className.toString();
      return `${each.textContent.trim().slice(0, 22)} | time ${style.transitionDuration} | var ${style.getPropertyValue("--motion-fast")} | rendered ${String(each.checkVisibility())} | hidden by ${hidden}`;
    }),
  );

async function open(page: Page) {
  const vault = new KeysVault();
  vault.state = "ready";
  await vault.start(page);
  await openKeys(page);
  await expect(page.getByRole("main")).toContainText("2 keys open your vault now");
}

/** Counts the movements that really run when the pointer comes to the button. */
async function moves(page: Page) {
  const button = page.getByRole("button", { name: "Lock now" }).first();
  await page.mouse.move(1, 1);
  await wait(page, 300);
  await button.hover();
  const now = await page.evaluate(() => document.getAnimations().length);
  return `movements at hover: ${String(now)}`;
}

test.describe("keys", () => {
  test.use({ locale: "en-GB" });
  test("size first, then reduced motion", async ({ page }) => {
    await open(page);
    console.log("A wide, motion on", await buttons(page), await moves(page));
    await page.setViewportSize(SMALL);
    await page.emulateMedia({ reducedMotion: "reduce", colorScheme: "light" });
    await wait(page, 100);
    console.log("B small, then reduced", await buttons(page));
    await wait(page, 1000);
    console.log("C one second later", await buttons(page));
    await page.setViewportSize(WIDE);
    await wait(page, 100);
    console.log("D wide again", await buttons(page), await moves(page));
  });
  test("reduced motion first", async ({ page }) => {
    await open(page);
    await page.emulateMedia({ reducedMotion: "reduce", colorScheme: "light" });
    await wait(page, 100);
    console.log("E wide, reduced", await buttons(page), await moves(page));
    await page.setViewportSize(SMALL);
    await wait(page, 100);
    console.log("F then small", await buttons(page));
  });
  test("reduced motion before the page opens", async ({ page }) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await open(page);
    console.log("G from the start", await buttons(page), await moves(page));
    await page.setViewportSize(SMALL);
    await wait(page, 100);
    console.log("H then small", await buttons(page), await accessibilityFaults(page));
  });
});

for (const language of ["en", "de"] as const) {
  login(`login ${language}`, async ({ page }) => {
    await page.goto(`/api/auth/login?ui_locales=${language}`);
    const parts = () =>
      page.evaluate(() => {
        const root = document.documentElement;
        const out = [`page ${String(root.scrollWidth)} of ${String(root.clientWidth)}`];
        if (root.scrollWidth <= root.clientWidth) return out;
        for (const each of document.body.querySelectorAll<HTMLElement>("*")) {
          const box = each.getBoundingClientRect();
          const name = `${each.localName}#${each.id}.${each.className.toString()}`.slice(0, 110);
          const old = each.style.display;
          each.style.setProperty("display", "none", "important");
          const helps = root.scrollWidth <= root.clientWidth;
          each.style.display = old;
          if (helps || box.right > root.clientWidth || each.scrollWidth > each.clientWidth + 0)
            out.push(`${helps ? "CAUSE " : ""}${name} left ${String(box.left)} right ${String(box.right)} width ${String(box.width)} scroll ${String(each.scrollWidth)}/${String(each.clientWidth)}`);
        }
        return out;
      });
    await page.setViewportSize(SMALL);
    await page.emulateMedia({ reducedMotion: "reduce", colorScheme: "light" });
    await wait(page, 200);
    console.log("login before the error", await parts());
    await page.getByRole("button", { name: LOGIN_WORDS[language].logIn, exact: true }).click();
    await expect(passwordField(page, language)).toBeEditable();
    await wait(page, 500);
    console.log("login with the error", await parts());
    for (const width of [300, 319, 321, 322, 340, 375, 390, 393]) {
      await page.setViewportSize({ width, height: 568 });
      await wait(page, 100);
      console.log(width, (await parts())[0]);
    }
  });
}

import { test, type Page } from "@playwright/test";
import { test as withUser } from "../../fixtures/vaultUser.ts";
import {
  codeOf,
  passwordField,
  sendCode,
  signIn,
} from "../../fixtures/login.ts";
import { showCode, turnOnSetup, useTestCode, VaultPaths } from "./setup.ts";
import { codeField, openUnlock } from "../unlock/unlock.ts";

const wait = (ms: number) => new Promise((go) => setTimeout(go, ms));

function count(page: Page) {
  const lines: string[] = [];
  page.context().on("console", (m) => {
    lines.push(
      new URL(page.url() === "about:blank" ? "http://x/" : page.url())
        .pathname +
        " " +
        m.text().slice(0, 90),
    );
  });
  return async (name: string) => {
    await wait(700);
    console.log(
      `PROBE ${name}: ${String(lines.length)} ${JSON.stringify([...new Set(lines)])}`,
    );
    lines.length = 0;
  };
}

const STEPS: Record<string, (page: Page) => Promise<unknown>> = {
  nothing: async () => null,
  one: (page) => page.evaluate(() => 1),
  keys: (page) => page.evaluate(() => Object.keys(window).length),
  names: (page) =>
    page.evaluate(() => Object.getOwnPropertyNames(window).length),
  descriptors: (page) =>
    page.evaluate(
      () => Object.keys(Object.getOwnPropertyDescriptors(window)).length,
    ),
  isolated: (page) => page.evaluate(() => window.crossOriginIsolated),
  buffer: (page) => page.evaluate(() => typeof SharedArrayBuffer),
  storage: (page) =>
    page.evaluate(() =>
      JSON.stringify([localStorage, sessionStorage, history.state]),
    ),
  database: (page) =>
    page.evaluate(async () => (await indexedDB.databases()).length),
  cache: (page) => page.evaluate(async () => (await caches.keys()).length),
  content: (page) => page.content(),
  me: (page) => page.evaluate(async () => (await fetch("/api/me")).status),
  reload: (page) => page.reload(),
  picture: (page) => page.screenshot(),
};

test("probe steps", async ({ browser, baseURL }) => {
  test.setTimeout(240_000);
  for (const [name, step] of Object.entries(STEPS)) {
    const context = await browser.newContext({ baseURL });
    const page = await context.newPage();
    const say = count(page);
    await page.goto("/privacy");
    await say(`${name}, before`);
    await step(page);
    await say(`${name}, after`);
    await context.close();
  }
});

test("probe headers", async ({ browser, baseURL }) => {
  for (const change of ["as it is", "no COOP", "with COEP"]) {
    const context = await browser.newContext({ baseURL });
    const page = await context.newPage();
    const say = count(page);
    await page.route("**/privacy", async (route) => {
      const answer = await route.fetch();
      const headers = answer.headers();
      if (change === "no COOP") delete headers["cross-origin-opener-policy"];
      if (change === "with COEP")
        headers["cross-origin-embedder-policy"] = "require-corp";
      await route.fulfill({ response: answer, headers });
    });
    await page.goto("/privacy");
    await page.evaluate(
      () => Object.keys(Object.getOwnPropertyDescriptors(window)).length,
    );
    await page.reload();
    await say(`headers ${change}`);
    await context.close();
  }
});

withUser.describe("with a user", () => {
  for (const way of ["address", "click"]) {
    withUser(
      `probe login by ${way}`,
      { tag: "@no-repeat" },
      async ({ page, makeUser }) => {
        const say = count(page);
        const user = await makeUser("is set up");
        if (way === "address") await signIn(page, user);
        else {
          await page.goto("/");
          await page.getByRole("link", { name: "Log in" }).click();
          const name = page.getByRole("textbox", {
            name: "Username",
            exact: true,
          });
          await name.waitFor();
          await name.evaluate((e: HTMLInputElement, t) => {
            e.value = t;
          }, user.name);
          await passwordField(page).evaluate((e: HTMLInputElement, t) => {
            e.value = t;
          }, user.password);
          await page
            .getByRole("button", { name: "Sign In", exact: true })
            .click();
          await sendCode(page, codeOf(user));
        }
        await say(`login by ${way}`);
        await new VaultPaths().start(page, true);
        await turnOnSetup(page);
        await useTestCode(page);
        await page.goto("/setup");
        await say("setup open");
        await page.reload();
        await say("setup reload");
        await showCode(page);
        await say("setup code shown");
        await page.reload();
        await say("setup reload 2");
      },
    );
  }
});

test.describe("focus", () => {
  test.use({ locale: "de-CH", viewport: { width: 320, height: 568 } });
  test("probe focus and width", async ({ page }) => {
    await openUnlock(page);
    await codeField(page, "Tresorcode").waitFor();
    for (const forced of ["none", "active"] as const) {
      await page.emulateMedia({
        forcedColors: forced,
        reducedMotion: "reduce",
      });
      for (const pause of [0, 300]) {
        await page.evaluate(() => {
          document.body.tabIndex = -1;
          document.body.focus();
          document.body.removeAttribute("tabindex");
          window.scrollTo(0, 0);
        });
        const seen: string[] = [];
        for (let i = 0; i < 24; i += 1) {
          await page.keyboard.press("Tab");
          if (pause > 0) await wait(pause);
          seen.push(
            await page.evaluate(() => {
              const e = document.activeElement;
              if (e === null || e === document.body) return "BODY";
              const box = e.getBoundingClientRect();
              const inside = box.bottom > 0 && box.top < innerHeight;
              return `${e.localName}:${(e.getAttribute("aria-label") ?? e.textContent).slice(0, 14)}${inside ? "" : " UNSEEN " + String(Math.round(box.top)) + "/" + String(scrollY)}`;
            }),
          );
          if (seen.at(-1) === "BODY") break;
        }
        console.log(
          `PROBE focus forced=${forced} pause=${String(pause)}: ${seen.join(" | ")}`,
        );
      }
    }
    await page.emulateMedia({ forcedColors: "none" });
    const wide = await page.evaluate(() => {
      const sheet = new CSSStyleSheet();
      sheet.replaceSync(
        "* { line-height: 1.5 !important; letter-spacing: 0.12em !important; word-spacing: 0.16em !important; } p { margin-bottom: 2em !important; }",
      );
      document.adoptedStyleSheets.push(sheet);
      const over = () =>
        document.documentElement.scrollWidth -
        document.documentElement.clientWidth;
      const list = [
        ...document.querySelectorAll("p, h1, h2, label, button, a, li"),
      ]
        .filter((e) => e.scrollWidth > e.clientWidth + 1 && e.clientWidth > 1)
        .map(
          (e) => `${e.localName}.${e.className}: ${e.textContent.slice(0, 90)}`,
        );
      const before = over();
      const lang = document.documentElement.lang;
      const hyphens = getComputedStyle(document.body).hyphens;
      const fix = new CSSStyleSheet();
      fix.replaceSync("p { overflow-wrap: break-word; }");
      document.adoptedStyleSheets.push(fix);
      const word = over();
      fix.replaceSync("p { overflow-wrap: anywhere; }");
      return { lang, hyphens, before, breakWord: word, anywhere: over(), list };
    });
    console.log(`PROBE width ${JSON.stringify(wide)}`);
  });
});

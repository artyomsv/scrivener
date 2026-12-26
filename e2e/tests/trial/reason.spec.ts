import type { Page } from "@playwright/test";
import { expect, signIn, test } from "../../fixtures/login.ts";
import {
  askForThePage,
  pauseLoginService,
  resumeLoginService,
} from "../../fixtures/loginService.ts";
import { openWithReason } from "../start/welcome.ts";

// TRIAL only. Which script reads, writes and deletes the reason, in which document, and when.
async function measure(page: Page): Promise<string[]> {
  const lines: string[] = [];
  await page.exposeBinding("trialLog", (_source, line: string) => {
    lines.push(line);
  });
  await page.addInitScript(() => {
    const id = Math.random().toString(36).slice(2, 6);
    const log = (what: string) => {
      const line = `${id} ${performance.now().toFixed(0)}ms ${location.protocol}//..${location.pathname} name=${JSON.stringify(window.name)} state=${document.readyState} | ${what}`;
      try {
        const old = localStorage.getItem("trial") ?? "";
        localStorage.setItem("trial", `${old}${line}\n`);
      } catch {
        // No storage in this document.
      }
      try {
        (window as unknown as { trialLog: (l: string) => void }).trialLog(line);
      } catch {
        // No binding in this document.
      }
    };
    let now = "no storage";
    try {
      now = String(sessionStorage.getItem("docvault.reason"));
    } catch (error) {
      now = String(error);
    }
    log(`document starts, stored: ${now}, top: ${String(window === window.top)}`);
    for (const name of ["getItem", "setItem", "removeItem", "clear"] as const) {
      const real = Storage.prototype[name] as (...a: string[]) => unknown;
      Object.defineProperty(Storage.prototype, name, {
        configurable: true,
        value(this: Storage, ...args: string[]) {
          const answer = real.apply(this, args);
          if (args[0] === "docvault.reason" || name === "clear") {
            log(`${name} ${args.join("=")} -> ${String(answer)}`);
          }
          return answer;
        },
      });
    }
    for (const name of ["pageshow", "pagehide"] as const) {
      window.addEventListener(name, (event) => {
        log(`${name} from memory: ${String(event.persisted)}`);
      });
    }
  });
  return lines;
}

async function print(title: string, page: Page, lines: string[]) {
  await page.waitForTimeout(4000);
  const text = await page.evaluate(() => ({
    kept: localStorage.getItem("trial") ?? "",
    stored: sessionStorage.getItem("docvault.reason"),
    message: document.body.innerText.includes("You are logged out"),
  }));
  console.log(
    [
      `PROBE ${title}: message ${String(text.message)}, stored at the end ${String(text.stored)}`,
      ...lines.map((line) => `PROBE   bound ${line}`),
      ...text.kept
        .split("\n")
        .filter((line) => line !== "")
        .map((line) => `PROBE   kept  ${line}`),
    ].join("\n"),
  );
}

function oldWay(page: Page, isGuarded: boolean) {
  return page.addInitScript((guarded) => {
    if (guarded && location.protocol === "about:") return;
    if (window.name === "TEST-set") return;
    window.name = "TEST-set";
    sessionStorage.setItem("docvault.reason", "LOGGED_OUT");
  }, isGuarded);
}

test("TRIAL start script with the guard", async ({ page }) => {
  const lines = await measure(page);
  await oldWay(page, true);
  await page.goto("/welcome");
  await print("start script with the guard", page, lines);
});

test("TRIAL start script without the guard", async ({ page }) => {
  const lines = await measure(page);
  await oldWay(page, false);
  await page.goto("/welcome");
  await print("start script without the guard", page, lines);
});

test("TRIAL stored in an open page", async ({ page }) => {
  const lines = await measure(page);
  await openWithReason(page, "LOGGED_OUT");
  await print("stored in an open page", page, lines);
});

test("TRIAL real logout", async ({ page, makeUser }) => {
  const lines = await measure(page);
  await signIn(page, await makeUser("is set up"));
  await page.goto("/settings/account");
  await page.getByRole("link", { name: "Log out", exact: true }).click();
  await expect(page).toHaveURL(/\/welcome$/);
  await print("real logout", page, lines);
});

test("TRIAL real logout, service away @serial", async ({ page, makeUser }) => {
  test.setTimeout(60_000);
  const lines = await measure(page);
  await askForThePage(page);
  await signIn(page, await makeUser("is set up"));
  await page.goto("/settings/account");
  await pauseLoginService();
  try {
    await page.getByRole("link", { name: "Log out", exact: true }).click();
    await expect(page).toHaveURL(/\/welcome$/, { timeout: 20_000 });
    await print("real logout, service away", page, lines);
  } finally {
    await resumeLoginService();
  }
});

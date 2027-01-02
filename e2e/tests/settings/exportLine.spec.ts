import { randomBytes } from "node:crypto";
import { get } from "node:https";
import type { IncomingMessage } from "node:http";
import type { Page } from "@playwright/test";
import { expect, expectRefusal, test } from "../../fixtures/listeners.ts";
import { test as withVault } from "../../fixtures/vaultUser.ts";
import { target } from "../../target.ts";
import { makeVault } from "../documents/newVault.ts";
import { prepare, upload } from "./exportParts.ts";

void test;
const TAGS = { tag: ["@serial"] };
const say = (words: string) => process.stdout.write(`MEASURED ${words}\n`);

async function exportOf(page: Page, run: () => Promise<void>): Promise<string> {
  const answer = page.waitForResponse((one) => one.request().method() === "POST" && new URL(one.url()).pathname === "/api/exports");
  await run();
  const json = (await (await answer).json()) as Record<string, string>;
  return json["exportId"] ?? json["id"] ?? "";
}

withVault("an answer with an error to a link", TAGS, async ({ page, makeUser, vaultCode, browserName }) => {
  await makeVault(page, await makeUser("is set up"), vaultCode);
  await upload(page, [{ name: "TEST-a.pdf", content: "%PDF-1.4 TEST-a" }]);
  const id = await exportOf(page, () => prepare(page, vaultCode));
  const before = page.url();
  expectRefusal(page, { path: /^\/api\/exports\/.*$/, status: 404 });
  page.on("download", (download) => {
    void download.failure().then((fault) => {
      say(`${browserName} download name=${download.suggestedFilename()} failure=${String(fault)}`);
    });
  });
  page.on("response", (answer) => {
    if (answer.url().includes("/parts/")) say(`${browserName} answer ${String(answer.status())}`);
  });
  await page.evaluate((path) => {
    const link = document.createElement("a");
    link.href = path;
    link.download = "";
    document.body.append(link);
    link.click();
    link.remove();
  }, `/api/exports/${id}/parts/99`);
  await page.waitForTimeout(6000);
  say(`${browserName} samePage=${String(page.url() === before)} tabs=${String(page.context().pages().length)}`);
  for (const tab of page.context().pages().slice(1)) {
    const words = await tab.evaluate(() => document.contentType + " " + document.body.innerText.slice(0, 200)).catch(String);
    say(`${browserName} tab ${new URL(tab.url()).protocol} ${words.replaceAll(/\s+/g, " ")}`);
  }
  await expect(page.getByRole("button", { name: "Download: part 1", exact: true })).toBeVisible();
});

withVault("a reader that takes nothing, and a slow one", TAGS, async ({ page, makeUser, vaultCode, browserName }) => {
  if (browserName !== "chromium") return;
  withVault.setTimeout(480_000);
  await makeVault(page, await makeUser("is set up"), vaultCode);
  const files = Array.from({ length: 16 }, (_, i) => ({
    name: `TEST-${String(i)}.pdf`,
    content: `%PDF-1.4 TEST-${String(i)} ${randomBytes(2_000_000).toString("hex")}`,
  }));
  await upload(page, files);
  const id = await exportOf(page, () => prepare(page, vaultCode));
  const agent = await page.evaluate(() => navigator.userAgent);
  const cookie = (await page.context().cookies(new URL("/api/exports", target.baseUrl).href)).map(({ name, value }) => `${name}=${value}`).join("; ");
  say(`cookies ${cookie.replaceAll(/=[^;]*/g, "")}`);
  const open = () =>
    new Promise<IncomingMessage>((resolve, reject) => {
      get(new URL(`/api/exports/${id}/parts/1`, target.baseUrl), { agent: false, headers: { cookie, "user-agent": agent } }, resolve).on("error", reject);
    });
  const runs = async () => {
    const answer = await page.request.get(`/api/exports/${id}`);
    return answer.status() === 200 && ((await answer.json()) as { partRunning: boolean }).partRunning;
  };
  const stuck = await open();
  stuck.on("error", () => undefined);
  say(`status ${String(stuck.statusCode)} length ${String(stuck.headers["content-length"])}`);
  expect(stuck.statusCode).toBe(200);
  const start = Date.now();
  await page.waitForTimeout(3000);
  say(`after 3 s running=${String(await runs())}`);
  while ((await runs()) && Date.now() - start < 200_000) await page.waitForTimeout(1000);
  say(`takes nothing: the place is free after ${String((Date.now() - start) / 1000)} s`);
  stuck.destroy();

  const slow = await open();
  say(`next part status ${String(slow.statusCode)}`);
  let taken = 0;
  let isCut = false;
  slow.on("error", () => { isCut = true; });
  slow.on("aborted", () => { isCut = true; });
  const from = Date.now();
  while (Date.now() - from < 150_000 && !isCut) {
    const bytes = slow.read(Math.min(50_000, Math.max(1, slow.readableLength))) as Buffer | null;
    taken += bytes?.length ?? 0;
    await page.waitForTimeout(1000);
  }
  say(`slow reader: taken ${String(taken)} bytes in ${String((Date.now() - from) / 1000)} s, cut=${String(isCut)}, running=${String(await runs())}`);
  slow.destroy();
});

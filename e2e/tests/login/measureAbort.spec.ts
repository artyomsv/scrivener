import { createServer } from "node:http";
import type { AddressInfo } from "node:net";
import { test } from "@playwright/test";

test("TRIAL does the browser write a line for a stopped call", async ({ page }, info) => {
  test.skip(info.repeatEachIndex > 0);
  test.setTimeout(120_000);
  const server = createServer((request, response) => {
    if (request.url === "/") {
      response.setHeader("Content-Type", "text/html");
      response.end("<!doctype html><link rel=icon href=data:,><title>TEST</title>");
      return;
    }
    setTimeout(() => {
      response.writeHead(499, { "Content-Type": "application/json" });
      response.end("{}");
    }, 100);
  });
  await new Promise<void>((done) => server.listen(0, "127.0.0.1", done));
  const lines = new Set<string>();
  page.on("console", (line) => lines.add(new URL(line.location().url).pathname));
  await page.goto("http://127.0.0.1:" + String((server.address() as AddressInfo).port) + "/");
  const calls = await page.evaluate(async () => {
    const found: { path: string; group: string; end: string }[] = [];
    let number = 0;
    async function one(stopAfter: number | null): Promise<void> {
      const path = "/call-" + String(number++);
      const stop = new AbortController();
      if (stopAfter !== null) setTimeout(() => { stop.abort(); }, stopAfter);
      let end = "answer";
      await fetch(path, { signal: stop.signal }).then((r) => r.text()).catch(() => { end = "stopped"; });
      const group = stopAfter === null ? "never stopped" : stopAfter < 90 ? "stopped long before the answer" : "stopped near the answer";
      found.push({ path, group, end });
    }
    for (let round = 0; round < 20; round += 1) {
      await Promise.all([null, null, 1, 20, 60].map(one));
      for (let near = 95; near < 120; near += 5) {
        await Promise.all([0, 1, 2, 3, 4].map((more) => one(near + more)));
      }
    }
    return found;
  });
  await page.waitForTimeout(1_000);
  const counts = new Map<string, number>();
  for (const { path, group, end } of calls) {
    const key = group + " | page got: " + end + " | line in the console: " + (lines.has(path) ? "yes" : "no");
    counts.set(key, (counts.get(key) ?? 0) + 1);
  }
  for (const [key, count] of [...counts].sort()) console.log("MEASURED " + String(count) + " x " + key);
  server.close();
});

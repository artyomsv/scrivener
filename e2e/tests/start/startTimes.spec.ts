/* eslint-disable */
import { readFileSync, existsSync } from "node:fs";
import { createServer } from "node:http";
import path from "node:path";
import { gzipSync } from "node:zlib";
import { expect, test } from "@playwright/test";

// Trial: the first page of two builds on one machine, in turn, as a phone sees it (part 08, section 20).
test.use({ trace: "off", viewport: { width: 390, height: 844 }, locale: "en-GB" });

const RUNS = 21;
const BUILDS = ["before", "one", "two"] as const;
const TYPES: Record<string, string> = {
  ".html": "text/html",
  ".js": "text/javascript",
  ".css": "text/css",
  ".woff2": "font/woff2",
};

function serve(folder: string, state: { app: string; bytes: number }) {
  const packed = new Map<string, Buffer>();
  const at = (minutes: number) =>
    new Date(Date.now() + minutes * 60_000).toISOString();
  const facts = () =>
    state.app === "OPEN" ? { idleEndsAt: at(15), totalEndsAt: at(60) } : {};
  return createServer((request, response) => {
    const name = new URL(request.url ?? "/", "http://localhost").pathname;
    if (name.startsWith("/api/")) {
      const body =
        name === "/api/me"
          ? { appState: state.app, roles: [], version: "TEST-0.0.1", ...facts() }
          : name === "/api/changes"
            ? { cursor: "TEST-1", reset: false, appState: state.app, items: [], ...facts() }
            : { appName: "TEST app", features: [], limits: { totalSeconds: 3600, idleSeconds: 900 } };
      // The time of the service itself.
      setTimeout(() => {
        response.writeHead(200, { "Content-Type": "application/json" });
        response.end(JSON.stringify(body));
      }, 10);
      return;
    }
    const known = path.join(folder, name);
    const file =
      name !== "/" && existsSync(known) ? known : path.join(folder, "index.html");
    let body = packed.get(file);
    if (body === undefined) {
      body = gzipSync(readFileSync(file), { level: 6 });
      packed.set(file, body);
    }
    state.bytes += body.length;
    response.writeHead(200, {
      "Content-Type": TYPES[path.extname(file)] ?? "text/plain",
      "Content-Encoding": "gzip",
      "Cache-Control": file.endsWith(".html") ? "no-store" : "max-age=31536000",
    });
    response.end(body);
  });
}

const part = (values: number[], share: number) =>
  Math.round(values.toSorted((a, b) => a - b)[Math.floor(values.length * share)] ?? 0);

for (const { name, address, app } of [
  { name: "anonymous /welcome", address: "/welcome", app: "ANONYMOUS" },
  { name: "anonymous /", address: "/", app: "ANONYMOUS" },
  { name: "open /activity", address: "/activity", app: "OPEN" },
  { name: "locked /unlock", address: "/unlock", app: "LOCKED" },
]) {
  test(`times: ${name}`, { tag: ["@pr"] }, async ({ page }) => {
    test.setTimeout(240_000);
    const state = { app, bytes: 0 };
    const servers = BUILDS.map((build) =>
      serve(`/tmp/start-times/${build}`, state).listen(0, "127.0.0.1"),
    );
    await new Promise((resolve) => setTimeout(resolve, 200));
    await page.addInitScript(() => {
      const seen = { heading: 0, shift: 0, paint: 0 };
      Object.assign(window, { testTimes: seen });
      new MutationObserver(() => {
        if (seen.heading > 0 || document.querySelector(".start-help") !== null) return;
        const text = document.querySelector("main h1")?.textContent ?? "";
        if (text === "" || text === "The page is loading.") return;
        seen.heading = performance.now();
      }).observe(document, { childList: true, subtree: true });
      new PerformanceObserver((list) => {
        for (const entry of list.getEntries())
          seen.shift += (entry as unknown as { value: number }).value;
      }).observe({ type: "layout-shift", buffered: true });
      new PerformanceObserver((list) => {
        for (const entry of list.getEntries()) seen.paint = entry.startTime;
      }).observe({ type: "largest-contentful-paint", buffered: true });
    });
    const session = await page.context().newCDPSession(page);
    await session.send("Network.enable");
    await session.send("Network.emulateNetworkConditions", {
      offline: false,
      latency: 40,
      downloadThroughput: 10_000_000 / 8,
      uploadThroughput: 5_000_000 / 8,
    });
    await session.send("Emulation.setCPUThrottlingRate", { rate: 4 });
    const all = BUILDS.map(() => [] as { heading: number; shift: number; paint: number; bytes: number }[]);
    for (let run = -1; run < RUNS; run += 1) {
      for (const [index, server] of servers.entries()) {
        const { port } = server.address() as { port: number };
        await session.send("Network.clearBrowserCache");
        state.bytes = 0;
        await page.goto(`http://localhost:${String(port)}${address}`);
        await expect(page.locator(".start-help")).toHaveCount(0);
        await expect(page.locator("main h1")).toBeVisible({ timeout: 20_000 });
        await page.waitForTimeout(500);
        const seen = await page.evaluate(() => (window as any).testTimes);
        // The first one warms the machine.
        if (run >= 0) all[index]?.push({ ...seen, bytes: state.bytes });
      }
    }
    for (const [index, build] of BUILDS.entries()) {
      const of = (key: "heading" | "paint" | "bytes") => (all[index] ?? []).map((one) => one[key]);
      console.log(
        `TIMES ${name} ${build}: heading ${String(part(of("heading"), 0.5))} ms (${String(part(of("heading"), 0.25))} to ${String(part(of("heading"), 0.75))}), LCP ${String(part(of("paint"), 0.5))} ms (${String(part(of("paint"), 0.25))} to ${String(part(of("paint"), 0.75))}), CLS max ${Math.max(...(all[index] ?? []).map((one) => one.shift)).toFixed(4)}, bytes ${String(part(of("bytes"), 0.5))}`,
      );
    }
    for (const server of servers) server.close();
  });
}

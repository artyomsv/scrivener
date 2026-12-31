import { expect, test } from "../../fixtures/listeners.ts";
import { OpenVault } from "../lock/lock.ts";

// Trial: the times of the first page on a phone (part 08, section 20).
test.use({ trace: "off", viewport: { width: 390, height: 844 } });

const RUNS = 7;
const middle = (values: number[]) =>
  Math.round(values.toSorted((a, b) => a - b)[Math.floor(values.length / 2)] ?? 0);

for (const { name, address, state } of [
  { name: "anonymous at /welcome", address: "/welcome", state: "" },
  { name: "anonymous at /", address: "/", state: "" },
  { name: "open vault at /activity", address: "/activity", state: "OPEN" },
  { name: "open vault at /documents", address: "/settings/keys", state: "OPEN" },
  { name: "locked vault at /unlock", address: "/unlock", state: "LOCKED" },
]) {
  test(`times: ${name}`, { tag: ["@pr"] }, async ({ page }) => {
    test.setTimeout(120_000);
    if (state !== "") {
      const vault = new OpenVault();
      if (state === "LOCKED") vault.end();
      vault.questions = Promise.resolve();
      await vault.start(page);
    }
    // As far away as the files. A call that the test answers has no line of the phone.
    await page.route("**/api/me", async (route) => {
      await new Promise((resolve) => setTimeout(resolve, 60));
      await route.fallback();
    });
    await page.addInitScript(() => {
      const seen = { heading: 0, shift: 0, paint: 0 };
      Object.assign(window, { testTimes: seen });
      new MutationObserver(() => {
        if (seen.heading > 0) return;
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
      downloadThroughput: (10 * 1024 * 1024) / 8,
      uploadThroughput: (5 * 1024 * 1024) / 8,
    });
    await session.send("Emulation.setCPUThrottlingRate", { rate: 4 });
    const all: { heading: number; shift: number; paint: number }[] = [];
    for (let run = 0; run < RUNS; run += 1) {
      await session.send("Network.clearBrowserCache");
      await page.goto(address);
      await expect(page.locator("main h1")).toBeVisible({ timeout: 20_000 });
      await page.waitForTimeout(1_000);
      all.push(
        await page.evaluate(
          () =>
            (window as unknown as { testTimes: (typeof all)[number] })
              .testTimes,
        ),
      );
    }
    console.log(
      `TIMES ${name}: heading ${String(middle(all.map((one) => one.heading)))} ms, LCP ${String(middle(all.map((one) => one.paint)))} ms, CLS max ${Math.max(...all.map((one) => one.shift)).toFixed(4)}`,
    );
  });
}

import { expect, test } from "../../fixtures/listeners.ts";
import { OpenVault } from "./lock.ts";

test("times", async ({ page }) => {
  test.setTimeout(180_000);
  const vault = new OpenVault();
  vault.end();
  await vault.start(page);
  const cdp = await page.context().newCDPSession(page);
  await cdp.send("Network.enable");
  await cdp.send("Network.setCacheDisabled", { cacheDisabled: true });
  await cdp.send("Network.emulateNetworkConditions", { offline: false, latency: 150, downloadThroughput: 200_000, uploadThroughput: 90_000 });
  await page.addInitScript(() => {
    const seen = new MutationObserver(() => {
      if (document.querySelector("main input") === null) return;
      Object.assign(window, { testTime: performance.now() });
      seen.disconnect();
    });
    seen.observe(document, { childList: true, subtree: true });
  });
  const times: number[] = [];
  for (let i = 0; i < 31; i += 1) {
    await page.goto("/unlock");
    await expect(page.getByLabel("Vault code", { exact: true })).toBeVisible();
    times.push(Math.round(await page.evaluate(() => (window as unknown as { testTime: number }).testTime)));
  }
  times.sort((a, b) => a - b);
  console.log("MEASURE median", times[15], "all", times.join(" "));
});

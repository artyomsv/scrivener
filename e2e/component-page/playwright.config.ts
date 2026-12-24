import { defineConfig, devices } from "@playwright/test";
import { target } from "../target.ts";

// Tests the start page and the internal component page of ui with the real CSP (part 08, sections
// 15.2 and 21), and makes the pictures for a person. Start it only with ci/component-page.sh.
export default defineConfig({
  testDir: ".",
  outputDir: "test-results",
  forbidOnly: true,
  workers: 2,
  retries: 0,
  reporter: "list",
  use: {
    ...devices["Desktop Chrome"],
    baseURL: target.baseUrl,
    // The certificate of these pages is made for one run. E33-04 brings the local CA.
    // nosemgrep: docvault-skipped-certificate-typescript only made pages on this machine
    ignoreHTTPSErrors: true,
    // A trace holds the scripts of the page, and ci/report-guard.sh refuses their addresses.
    trace: "off",
    screenshot: "only-on-failure",
    video: "off",
  },
});

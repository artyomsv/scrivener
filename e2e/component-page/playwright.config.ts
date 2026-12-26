import { defineConfig, devices } from "@playwright/test";
import { target } from "../target.ts";

// Tests the internal component page of ui behind the image "web" (part 08, sections 15.2 and 21), and
// makes the pictures for a person. Start it only with ci/component-page.sh. A pull request uses Chromium,
// and the full run enters the vault code and locks two tabs in the other two (part 11, section 7.6).
const OTHER_BROWSERS = {
  testMatch: ["vaultCodeEntry.spec.ts", "lock.spec.ts"],
};

export default defineConfig({
  testDir: ".",
  outputDir: "test-results",
  forbidOnly: true,
  // This page keeps nothing, so also the tests of one file can run at the same time.
  fullyParallel: true,
  // One for each core of the machine in CI. With 6 it was not faster.
  workers: 4,
  retries: 0,
  reporter: "list",
  use: {
    baseURL: target.baseUrl,
    // A trace holds the scripts of the page, and ci/report-guard.sh refuses their addresses.
    trace: "off",
    screenshot: "only-on-failure",
    video: "off",
  },
  projects: [
    { name: "chromium", use: { ...devices["Desktop Chrome"] } },
    {
      ...OTHER_BROWSERS,
      name: "firefox",
      use: { ...devices["Desktop Firefox"] },
    },
    {
      ...OTHER_BROWSERS,
      name: "webkit",
      use: { ...devices["Desktop Safari"] },
    },
  ],
});

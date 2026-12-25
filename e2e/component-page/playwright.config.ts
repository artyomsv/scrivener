import { defineConfig, devices } from "@playwright/test";
import { target } from "../target.ts";

// Tests the internal component page of ui behind the image "web" (part 08, sections 15.2 and 21), and
// makes the pictures for a person. Start it only with ci/component-page.sh.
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
    ...devices["Desktop Chrome"],
    baseURL: target.baseUrl,
    // A trace holds the scripts of the page, and ci/report-guard.sh refuses their addresses.
    trace: "off",
    screenshot: "only-on-failure",
    video: "off",
  },
});

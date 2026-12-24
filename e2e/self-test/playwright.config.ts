import { defineConfig, devices } from "@playwright/test";
import { target } from "../target.ts";

// Proves that the listeners of each browser test work (part 11, section 7.2). Start it only with
// ci/test-browser-frame.sh, which serves the pages.
export default defineConfig({
  testDir: ".",
  outputDir: "../test-results",
  forbidOnly: true,
  workers: 2,
  retries: 0,
  reporter: "./expectedFindings.ts",
  use: {
    ...devices["Desktop Chrome"],
    baseURL: target.baseUrl,
    trace: "retain-on-failure",
    screenshot: "only-on-failure",
    video: "off",
  },
});

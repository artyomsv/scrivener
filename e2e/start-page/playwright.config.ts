import { defineConfig, devices } from "@playwright/test";
import { target } from "../target.ts";

// Opens the start page of the image "web" with its real headers, and makes the pictures for a person
// (part 10, section 14.3). Start it only with ci/test-web.sh, which starts the image. E33-05 brings
// the tests against the whole stack.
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
    // A trace holds the scripts of the page, and ci/report-guard.sh refuses their addresses.
    trace: "off",
    screenshot: "only-on-failure",
    video: "off",
  },
});

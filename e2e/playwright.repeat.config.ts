import { defineConfig, devices } from "@playwright/test";
import config, { SERIAL } from "./playwright.config.ts";
import { QUARANTINED } from "./quarantine.ts";

// Runs new and changed tests 10 times, also those without the tag @pr (part 11, section 7.7).
// Start it only with ci/repeat-browser-tests.sh, which chooses the files and the number of runs.
export default defineConfig({
  ...config,
  projects: [
    {
      name: "repeat",
      grepInvert: [SERIAL, ...QUARANTINED],
      use: { ...devices["Desktop Chrome"] },
    },
    {
      name: "repeat-serial",
      grep: SERIAL,
      grepInvert: QUARANTINED,
      workers: 1,
      use: { ...devices["Desktop Chrome"] },
    },
  ],
});

import { defineConfig, devices } from "@playwright/test";
import { target } from "./target.ts";

/** For tests that change a global setting or restart a service. */
const SERIAL = /@serial(?![\w-])/;

// The set for pull requests uses the small headless shell. This is the full browser.
const chromium = { ...devices["Desktop Chrome"], channel: "chromium" };

// Part 11, sections 7.2 to 7.8.
export default defineConfig({
  testDir: "tests",
  // A forgotten "test.only" would switch off all other tests.
  forbidOnly: true,
  workers: 2,
  retries: 0,
  use: {
    baseURL: target.baseUrl,
    trace: "retain-on-failure",
    screenshot: "only-on-failure",
    video: "off",
  },
  projects: [
    {
      name: "pr",
      grep: /@pr(?![\w-])/,
      grepInvert: SERIAL,
      use: { ...devices["Desktop Chrome"] },
    },
    {
      // Start it alone. "workers" does not hold back the other projects of the same run.
      name: "serial",
      grep: SERIAL,
      workers: 1,
      use: { ...devices["Desktop Chrome"] },
    },
    { name: "full-chromium", grepInvert: SERIAL, use: chromium },
    {
      name: "full-firefox",
      grepInvert: SERIAL,
      use: { ...devices["Desktop Firefox"] },
    },
    {
      name: "full-webkit",
      grepInvert: SERIAL,
      use: { ...devices["Desktop Safari"] },
    },
    {
      // Nothing of a stage may get into a report.
      name: "stage",
      grep: /@stage(?![\w-])/,
      grepInvert: SERIAL,
      use: { ...chromium, trace: "off", screenshot: "off" },
    },
  ],
});

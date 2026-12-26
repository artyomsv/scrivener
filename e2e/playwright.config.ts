import { defineConfig, devices } from "@playwright/test";
import { QUARANTINED } from "./quarantine.ts";
import { target } from "./target.ts";

/** For tests that change a global setting or restart a service. */
export const SERIAL = /@serial(?![\w-])/;

const NOT_HERE = [SERIAL, ...QUARANTINED];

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
      grepInvert: NOT_HERE,
      use: { ...devices["Desktop Chrome"] },
    },
    {
      // Start it alone. "workers" does not hold back the other projects of the same run.
      name: "serial",
      grep: SERIAL,
      grepInvert: QUARANTINED,
      workers: 1,
      use: { ...devices["Desktop Chrome"] },
    },
    // Firefox and WebKit go the same ways without a service. Start each alone too.
    {
      name: "serial-firefox",
      grep: SERIAL,
      grepInvert: QUARANTINED,
      workers: 1,
      use: { ...devices["Desktop Firefox"] },
    },
    {
      name: "serial-webkit",
      grep: SERIAL,
      grepInvert: QUARANTINED,
      workers: 1,
      use: { ...devices["Desktop Safari"] },
    },
    { name: "full-chromium", grepInvert: NOT_HERE, use: chromium },
    {
      name: "full-firefox",
      grepInvert: NOT_HERE,
      use: { ...devices["Desktop Firefox"] },
    },
    {
      name: "full-webkit",
      grepInvert: NOT_HERE,
      use: { ...devices["Desktop Safari"] },
    },
    {
      // Nothing of a stage may get into a report.
      name: "stage",
      grep: /@stage(?![\w-])/,
      grepInvert: NOT_HERE,
      use: { ...chromium, trace: "off", screenshot: "off" },
    },
  ],
});

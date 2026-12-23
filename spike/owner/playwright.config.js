import { defineConfig, devices } from '@playwright/test';

const browsers = { chromium: 'Desktop Chrome', firefox: 'Desktop Firefox', webkit: 'Desktop Safari' };
const sizes = { 390: 844, 1280: 800 };

export default defineConfig({
  testDir: 'tests',
  outputDir: 'out/tests',
  forbidOnly: true,
  // One worker: the browsers may share one clipboard.
  workers: 1,
  reporter: 'list',
  use: { baseURL: 'http://localhost:4175/scrivener/' },
  webServer: { command: 'node tests/server.mjs', url: 'http://localhost:4175/scrivener/' },
  projects: Object.entries(browsers).flatMap(([name, device]) =>
    Object.entries(sizes).map(([width, height]) => ({
      name: `${name}-${width}`,
      use: { ...devices[device], viewport: { width: Number(width), height } },
    })),
  ),
});

import { expect, test } from "../fixtures/listeners.ts";
import { FINDING } from "./expectedFindings.ts";

// Each page of the folder "pages" shows its title when it is ready.

interface PlantedFault {
  page: string;
  kinds: string[];
}

const PLANTED: PlantedFault[] = [
  // Chromium also writes a line to the console when it blocks something.
  { page: "inline-script", kinds: ["CSP", "console"] },
  { page: "console-line", kinds: ["console"] },
  { page: "page-error", kinds: ["console"] },
  { page: "other-origin", kinds: ["request"] },
  // Nothing answers this socket, so Chromium writes a line.
  { page: "other-socket", kinds: ["request", "console"] },
  // Only a navigation to the login is permitted.
  { page: "login-request", kinds: ["request"] },
];

for (const { page: name, kinds } of PLANTED) {
  const path = `/TEST-${name}.html`;
  const annotation = kinds.map((kind) => ({
    type: FINDING,
    description: `${kind} at ${path}`,
  }));
  test(`planted fault ${name}`, { annotation }, async ({ page }) => {
    await page.goto(path);
    await expect(page).toHaveTitle(`TEST ${name}`);
  });
}

test(
  "planted fault in a second tab",
  {
    annotation: {
      type: FINDING,
      description: "console at /TEST-console-line.html",
    },
  },
  async ({ context, page }) => {
    await page.goto("/TEST-clean.html");
    const second = await context.newPage();
    await second.goto("/TEST-console-line.html");
    await expect(second).toHaveTitle("TEST console-line");
  },
);

test("clean page", async ({ page }) => {
  await page.goto("/TEST-clean.html");
  await expect(page).toHaveTitle("TEST clean");
  await expect(page.getByRole("heading", { name: "TEST" })).toBeVisible();
});

test("way to the login page", async ({ page }) => {
  await page.goto("/TEST-to-login");
  await expect(page).toHaveTitle("TEST login");
});

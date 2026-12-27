import {
  endRefusals,
  expect,
  expectRefusal,
  type Refusal,
  test,
} from "../fixtures/listeners.ts";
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

const REFUSED: Refusal = { path: /^\/TEST-answer-422$/, status: 422 };
const REFUSALS: [title: string, wanted: Refusal[], times: number][] = [
  ["one answer 422 that the test wants", [REFUSED], 1],
  ["planted fault answer that no test wants", [], 1],
  ["planted fault wanted answer twice", [REFUSED], 2],
  [
    "planted fault answer of another path",
    [{ ...REFUSED, path: /^\/TEST$/ }],
    1,
  ],
  [
    "planted fault answer with another status",
    [{ ...REFUSED, status: 423 }],
    1,
  ],
];

for (const [title, wanted, times] of REFUSALS) {
  const annotation = title.startsWith("planted")
    ? [{ type: FINDING, description: "console at /TEST-refused.html" }]
    : [];
  test(title, { annotation }, async ({ page }) => {
    for (const refusal of wanted) expectRefusal(page, refusal);
    for (let count = 0; count < times; count += 1) {
      await page.goto("/TEST-refused.html");
      await expect(page).toHaveTitle("TEST refused");
    }
  });
}

test(
  "planted fault answer after the last wanted one",
  {
    annotation: {
      type: FINDING,
      description: "console at /TEST-refused.html",
    },
  },
  async ({ page }) => {
    expectRefusal(page, REFUSED);
    expectRefusal(page, REFUSED);
    await page.goto("/TEST-refused.html");
    await expect(page).toHaveTitle("TEST refused");
    await endRefusals(page);
    await page.goto("/TEST-refused.html");
    await expect(page).toHaveTitle("TEST refused");
  },
);

// "TEST-1" stands for an ID, and the report must not show it.
test(
  "planted fault refused call without its ID",
  {
    annotation: {
      type: FINDING,
      description: "console at /TEST-refused-api.html from /api/(id)/TEST",
    },
  },
  async ({ page }) => {
    await page.goto("/TEST-refused-api.html");
    await expect(page).toHaveTitle("TEST refused-api");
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

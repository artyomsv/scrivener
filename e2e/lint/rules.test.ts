import { globSync, readFileSync } from "node:fs";
import path from "node:path";
import { ESLint } from "eslint";
import { describe, expect, it } from "vitest";

// The real configuration finds each planted fault. Part 11, section 7.2.

const ROOT = path.resolve(import.meta.dirname, "..");
const SAMPLE = "tests/TestSample.spec.ts";

const BY_ROLE = "Find an element by its role and name";
const NO_TIME = "never for a time";
const NO_BYPASS = "Without the CSP the tests prove nothing";
const NO_ADDRESS = "Only target.ts holds an address";
const NO_ENVIRONMENT = "Only target.ts reads the environment";
const NOT_OFF = "The listeners are on in every test";
const NO_REPEAT = "A test has no automatic repeat";
const ONLY_PICTURE = "Take a picture with takePicture";
const ONLY_QUARANTINE = "Only quarantine.yaml takes a test out";

type Fault = [title: string, code: string, message: string];

const IN_A_TEST: Fault[] = [
  ["a CSS selector", 'await page.locator(".test").click();', BY_ROLE],
  ["a CSS selector in page.click", 'await page.click(".test");', BY_ROLE],
  ["a CSS selector in page.fill", 'await page.fill("#test", "");', BY_ROLE],
  ["a method named as text", 'await page["click"](".test");', BY_ROLE],
  [
    "a CSS selector inside an element",
    'await page.getByRole("main").locator("p").click();',
    BY_ROLE,
  ],
  [
    "a CSS selector in a frame",
    'await page.mainFrame().click(".test");',
    BY_ROLE,
  ],
  [
    "a frame found by CSS",
    'await page.frameLocator("#test").getByRole("main").click();',
    BY_ROLE,
  ],
  ["page.$", 'await page.$(".test");', BY_ROLE],
  ["waitForSelector", 'await page.waitForSelector(".test");', BY_ROLE],
  ["dragAndDrop", 'await page.dragAndDrop(".a", ".b");', BY_ROLE],
  ["getByText", 'await page.getByText("TEST").click();', BY_ROLE],
  ["getByTestId", 'await page.getByTestId("test").click();', BY_ROLE],
  [
    "a CSS selector in the page",
    'await page.evaluate(() => document.querySelector(".test")?.id);',
    BY_ROLE,
  ],
  [
    "an ID in the page",
    'await page.evaluate(() => document.getElementById("test")?.id);',
    BY_ROLE,
  ],
  ["waitForTimeout", "await page.waitForTimeout(1);", NO_TIME],
  ["waitForTimeout as text", 'await page["waitForTimeout"](1);', NO_TIME],
  [
    "bypassCSP for a new context",
    "await page.context().browser()?.newContext({ bypassCSP: true });",
    NO_BYPASS,
  ],
  [
    "bypassCSP through the protocol of the browser",
    'await (await page.context().newCDPSession(page)).send("Page.setBypassCSP", { enabled: true });',
    NO_BYPASS,
  ],
  [
    "another address",
    'await page.goto("https://test.localhost/");',
    NO_ADDRESS,
  ],
  [
    "another address without a scheme",
    'await page.goto("//test.localhost/");',
    NO_ADDRESS,
  ],
  [
    "another address in a template",
    "await page.goto(`https://test.localhost/${page.url()}`);",
    NO_ADDRESS,
  ],
  [
    "a variable of the environment",
    'await page.goto(process.env["TEST"] ?? "/");',
    NO_ENVIRONMENT,
  ],
  [
    "a variable of the environment by another way",
    'await page.goto(globalThis.process.env["TEST"] ?? "/");',
    NO_ENVIRONMENT,
  ],
  ["listeners that are taken away", "page.removeAllListeners();", NOT_OFF],
  [
    "one listener that is taken away",
    'page.context().off("console", () => undefined);',
    NOT_OFF,
  ],
  [
    "a context without listeners",
    "await page.context().browser()?.newPage();",
    NOT_OFF,
  ],
  ["a picture by another way", "await page.screenshot();", ONLY_PICTURE],
  [
    "a picture of one element",
    'await page.getByRole("main").screenshot();',
    ONLY_PICTURE,
  ],
  ["a red result that counts as green", "test.fail();", NOT_OFF],
  [
    "a red result that counts as green, by another way",
    'test.info().expectedStatus = "failed";',
    NOT_OFF,
  ],
  ["a test that is switched off", "test.skip();", ONLY_QUARANTINE],
  ["a test that is switched off for later", "test.fixme();", ONLY_QUARANTINE],
  [
    "the test of Playwright, loaded late",
    'await import("@playwright/test");',
    NOT_OFF,
  ],
  [
    "a comment that switches a rule off",
    "// eslint-disable-next-line no-restricted-properties\nawait page.waitForTimeout(1);",
    NO_TIME,
  ],
];

const IN_A_FILE: [file: string, ...Fault][] = [
  [
    SAMPLE,
    "the test of Playwright",
    'import { test } from "@playwright/test";\ntest("TEST", () => undefined);',
    NOT_OFF,
  ],
  [
    SAMPLE,
    "the test of Playwright from another package",
    'import * as all from "playwright/test";\nall.test("TEST", () => undefined);',
    NOT_OFF,
  ],
  [
    SAMPLE,
    "a switched off listener",
    'import { test } from "../fixtures/listeners.ts";\ntest.use({ pageListeners: undefined });',
    NOT_OFF,
  ],
  [
    "fixtures/TestSample.ts",
    "a listener that does nothing",
    'import { test as base } from "./listeners.ts";\nexport const test = base.extend({ "pageListeners": async ({}, use) => use(undefined) });',
    NOT_OFF,
  ],
  [
    "fixtures/TestSample.ts",
    "the browser as a fixture",
    'import { test as base } from "./listeners.ts";\nexport const test = base.extend<{ other: unknown }>({ other: async ({ browser }, use) => use(await browser.newPage()) });',
    NOT_OFF,
  ],
  [
    SAMPLE,
    "an automatic repeat for a file",
    'import { test } from "../fixtures/listeners.ts";\ntest.describe.configure({ retries: 1 });',
    NO_REPEAT,
  ],
  [
    "playwright.config.ts",
    "an automatic repeat for all tests",
    'import { defineConfig } from "@playwright/test";\nexport default defineConfig({ "retries": 1 });',
    NO_REPEAT,
  ],
  [
    SAMPLE,
    "bypassCSP for a file",
    'import { test } from "@playwright/test";\ntest.use({ bypassCSP: true });',
    NO_BYPASS,
  ],
  [
    "playwright.config.ts",
    "bypassCSP for all tests",
    'import { defineConfig } from "@playwright/test";\nexport default defineConfig({ use: { "bypassCSP": true } });',
    NO_BYPASS,
  ],
  [
    "playwright.config.ts",
    "another address for all tests",
    'import { defineConfig } from "@playwright/test";\nexport default defineConfig({ use: { baseURL: "https://test.localhost" } });',
    NO_ADDRESS,
  ],
  [
    SAMPLE,
    "the environment as an import",
    'import { env } from "node:process";\nexport const test = env["TEST"];',
    NO_ENVIRONMENT,
  ],
  [
    "fixtures/TestSample.ts",
    "a CSS selector in a fixture",
    'import type { Page } from "@playwright/test";\nexport const open = (page: Page) => page.click(".test");',
    BY_ROLE,
  ],
];

const PERMITTED = [
  'await page.goto("/");',
  'await page.getByRole("button", { name: "TEST" }).click();',
  'await page.getByRole("main").getByRole("textbox").fill("TEST");',
  'await page.getByLabel("TEST").press("Enter");',
  'await expect(page.getByRole("alert")).toHaveText("TEST");',
  'await page.waitForURL("/test");',
  "await (await page.context().newPage()).close();",
].join("\n");

// The samples are no files on the disk, so the compiler gets them by name.
const eslint = new ESLint({
  cwd: ROOT,
  overrideConfig: {
    languageOptions: {
      parserOptions: {
        projectService: {
          allowDefaultProject: [SAMPLE, "fixtures/TestSample.ts"],
        },
      },
    },
  },
});

async function messagesOf(file: string, code: string): Promise<string[]> {
  const filePath = path.join(ROOT, file);
  const results = await eslint.lintText(`${code}\n`, { filePath });
  return results.flatMap((result) =>
    result.messages.map((message) => message.message),
  );
}

function testWith(code: string): string {
  return `import { expect, test } from "../fixtures/listeners.ts";
test("TEST", async ({ page }) => {
await expect(page).toHaveURL("/");
${code}
});`;
}

/** Playwright also runs these files, but the rules do not read them. */
function unreadCode(files: string[]): string[] {
  return files.filter((file) => /\.([cm]?jsx?|[cm]ts|tsx)$/.test(file));
}

function startsAxe(code: string): boolean {
  return /from "[./]+\/fixtures\/(accessibility|axe)\.ts"/.test(code);
}

/** The "test" of the last two fixtures has the trace off for each file. */
function hasNoTrace(code: string): boolean {
  return (
    code.includes('test.use({ trace: "off" });') ||
    /\btest\b[^;]*from "[./]+\/fixtures\/(login|vaultCode)\.ts"/.test(code)
  );
}

it("the rules read each code file", () => {
  const files = globSync("{api,fixtures,lint,self-test,tests}/**/*", {
    cwd: ROOT,
  });
  expect(files.length).toBeGreaterThan(0);
  expect(unreadCode(files)).toEqual([]);

  const planted = ["a.spec.js", "a.spec.mjs", "a.spec.mts", "a.spec.tsx"];
  expect(unreadCode([...planted, "a.spec.ts"])).toEqual(planted);
});

// A trace holds the program of axe with its foreign addresses, and then no report is uploaded.
it("a test that starts axe has no trace", () => {
  const files = globSync("tests/**/*.spec.ts", { cwd: ROOT }).filter((file) =>
    startsAxe(readFileSync(path.join(ROOT, file), "utf8")),
  );
  expect(files.length).toBeGreaterThan(0);
  expect(
    files.filter(
      (file) => !hasNoTrace(readFileSync(path.join(ROOT, file), "utf8")),
    ),
  ).toEqual([]);

  const planted = 'import { axeFaults } from "../../fixtures/axe.ts";';
  expect([startsAxe(planted), hasNoTrace(planted)]).toEqual([true, false]);
});

describe("lint rules", { timeout: 60_000 }, () => {
  it.each(IN_A_TEST)("finds: %s", async (_title, code, message) => {
    expect(await messagesOf(SAMPLE, testWith(code))).toContainEqual(
      expect.stringContaining(message),
    );
  });

  it.each(IN_A_FILE)("in %s finds: %s", async (file, _title, code, message) => {
    expect(await messagesOf(file, code)).toContainEqual(
      expect.stringContaining(message),
    );
  });

  it("permits elements by role and name, and paths", async () => {
    expect(await messagesOf(SAMPLE, testWith(PERMITTED))).toEqual([]);
  });
});

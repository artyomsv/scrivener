import type { Page } from "@playwright/test";
import { axeFaults } from "../fixtures/axe.ts";
import { expect, test } from "../fixtures/listeners.ts";
import { callsOf, placesOfCode, watchRequests } from "./codeSearch.ts";
import {
  open,
  pictureOfPart,
  PICTURES,
  saveComparison,
  serveMock,
  VIEWS,
} from "./page.ts";
import { CHECK, CODE, valueOf } from "./unlockValues.ts";

// The form of the vault code (part 01, section 8.1; part 08, section 5) in a real browser. The page
// starts the check itself, and this file answers the call with the unlock key.

const TITLE = "Vault code";
const UNLOCK = "Form to unlock";
const TEST = "Form to check a new code";
const SAVE = "Form to save a new code";
const KEY_CALL = `/api/vault/checks/${CHECK}/unlock-key`;
const SECRET = valueOf("V1").input;
/** V10: the same secret as a recovery key. */
const RECOVERY_KEY = CODE.replace(/FVAM$/, "PKBN");
const NO_REPEAT = "@no-repeat";

function part(page: Page, name: string) {
  return page.getByRole("region", { name, exact: true });
}

/** A password field has no role. */
function codeField(page: Page, name = UNLOCK) {
  const label = name === SAVE ? "New vault code" : "Vault code";
  return part(page, name).getByLabel(label, { exact: true });
}

async function press(page: Page, name: string, button: string) {
  await part(page, name).getByRole("button", { name: button }).click();
}

/** The answer has no JSON: the app reads it as a fault, and the browser writes no line. */
async function answerCalls(page: Page, kind: "passed" | "fault" = "passed") {
  await page.route("**/api/**", (route) =>
    route.fulfill(
      kind === "passed" ? { json: { state: "PASSED" } } : { body: "TEST" },
    ),
  );
}

for (const [name, label, offered] of [
  [UNLOCK, "Vault code", "current-password"],
  [TEST, "Vault code", "current-password"],
  [SAVE, "New vault code", "new-password"],
] as const) {
  test(
    `T-VCO-07 a password app finds its fields: ${name}`,
    { tag: ["@FR-02", NO_REPEAT] },
    async ({ page }) => {
      await open(page, "light", "en");
      const user = part(page, name).getByRole("textbox", { name: "User name" });
      await expect(user).toHaveValue("Scrivener vault");
      await expect(user).toHaveAttribute("autocomplete", "username");
      await expect(user).not.toBeEditable();

      const code = part(page, name).getByLabel(label, { exact: true });
      await expect(code).toHaveAttribute("type", "password");
      await expect(code).toHaveAttribute("autocomplete", offered);
      await expect(code).toHaveValue("");
      await expect(code).toBeEditable({ editable: name !== SAVE });
      const form = await code.evaluate((field) => {
        const own = field instanceof HTMLInputElement ? field.form : null;
        const button = [...(own?.elements ?? [])].some(
          (each) => each instanceof HTMLButtonElement && each.type === "submit",
        );
        return { method: own?.method, button };
      });
      expect(form).toEqual({ method: "post", button: true });
    },
  );
}

test(
  "T-VCO-07 the text can be shown and pasted",
  { tag: ["@FR-02", NO_REPEAT] },
  async ({ page }) => {
    await open(page, "light", "en");
    await answerCalls(page);
    const other = page.getByRole("textbox", { name: "Name of the issuer" });
    await other.fill(CODE);
    await other.press("ControlOrMeta+a");
    await other.press("ControlOrMeta+c");
    await codeField(page).press("ControlOrMeta+v");
    await expect(codeField(page)).toHaveValue(CODE);

    await press(page, UNLOCK, "Show the vault code");
    await expect(codeField(page)).toHaveAttribute("type", "text");
    await press(page, UNLOCK, "Hide the vault code");
    await expect(codeField(page)).toHaveAttribute("type", "password");
    await press(page, UNLOCK, "Show the vault code");
    await codeField(page).press("Enter");
    await expect(part(page, UNLOCK)).toContainText("Passed with: VAULT_CODE");
    await expect(codeField(page)).toHaveAttribute("type", "password");
    await expect(codeField(page)).toHaveValue("");
  },
);

const MISTAKES = [
  ["", "Enter the vault code."],
  [CODE.replace("E209", "E2U9"), "Group 4 has a wrong character."],
  [
    CODE.replace(/-FVAM$/, ""),
    "The check group is missing: the last 4 characters.",
  ],
  [
    CODE.replace("E209", "E208"),
    "There is a mistake in the code. Compare it with the one that you saved.",
  ],
  [RECOVERY_KEY, "This is your recovery key, not your vault code."],
] as const;

test(
  "T-VCO-04 a mistake is shown and sends no request",
  { tag: ["@FR-02", NO_REPEAT] },
  async ({ page }) => {
    await open(page, "light", "en");
    const requests = watchRequests(page);
    for (const [entered, sentence] of MISTAKES) {
      await codeField(page, TEST).fill(entered);
      await press(page, TEST, "Check the code");
      const code = codeField(page, TEST);
      await expect(code).toHaveAccessibleDescription(
        new RegExp(`^${sentence}`),
      );
      await expect(code).toBeFocused();
      await expect(code).toHaveValue("");
    }
    expect(callsOf(requests)).toEqual([]);

    // An unlock goes on with the other kind.
    await answerCalls(page);
    await codeField(page).fill(RECOVERY_KEY);
    await press(page, UNLOCK, "Unlock");
    await expect(part(page, UNLOCK)).toContainText("Passed with: RECOVERY_KEY");
    expect(callsOf(requests)).toHaveLength(1);
  },
);

interface Case {
  title: string;
  entered?: string;
  answer?: "fault";
  /** Enter in the field, not the button. */
  byKey?: boolean;
  shown: string;
  calls: number;
}

const CASES: readonly Case[] = [
  { title: "a passed check", shown: "Passed with: VAULT_CODE", calls: 1 },
  {
    title: "Enter in the field",
    byKey: true,
    shown: "Passed with: VAULT_CODE",
    calls: 1,
  },
  {
    title: "a fault of the server",
    answer: "fault",
    shown: "Something went wrong.",
    calls: 1,
  },
  {
    title: "a mistake in the code",
    entered: CODE.replace("FVAM", "FVA0"),
    shown: "There is a mistake in the code.",
    calls: 0,
  },
];

for (const { title, entered, answer, byKey, shown, calls } of CASES) {
  test(
    `T-VCO-12 the code stays nowhere after ${title}`,
    { tag: ["@FR-02", "@NFR-67", NO_REPEAT] },
    async ({ page }) => {
      await open(page, "light", "en");
      await answerCalls(page, answer);
      const requests = watchRequests(page);
      const bodies: string[] = [];
      page.on("request", (request) => {
        const { pathname } = new URL(request.url());
        const body = request.postDataBuffer()?.toString("hex");
        if (body !== undefined) {
          bodies.push(`${request.method()} ${pathname} ${body}`);
        }
      });
      const text = entered ?? CODE;
      const steps = await page.evaluate(() => history.length);

      await press(page, UNLOCK, "Show the vault code");
      await codeField(page).fill(text);
      if (byKey === true) await codeField(page).press("Enter");
      else await press(page, UNLOCK, "Unlock");
      await expect(part(page, UNLOCK)).toContainText(shown);

      expect(await placesOfCode(page, requests, text, SECRET)).toEqual([]);
      expect(callsOf(requests)).toHaveLength(calls);
      // The unlock key travels once, as 32 bytes.
      const key = valueOf("V1").output.toString("hex");
      expect(bodies).toEqual(calls === 0 ? [] : [`PUT ${KEY_CALL} ${key}`]);
      expect(await page.evaluate(() => history.length)).toBe(steps);
    },
  );
}

test(
  "T-VCO-12 the form to save gets the code without a trace of it",
  { tag: ["@FR-02", "@NFR-67", NO_REPEAT] },
  async ({ page }) => {
    await open(page, "light", "en");
    await answerCalls(page);
    const requests = watchRequests(page);
    await press(page, SAVE, "Put the TEST code");
    await expect(codeField(page, SAVE)).toHaveValue(CODE);
    // Only the field has it: not its attribute "value" either.
    expect(await placesOfCode(page, requests, CODE, SECRET)).toEqual(["field"]);
    await press(page, SAVE, "I have saved the code");
    await expect(part(page, SAVE)).toContainText("Passed with: VAULT_CODE");
    expect(await placesOfCode(page, requests, CODE, SECRET)).toEqual([]);
  },
);

test(
  "T-VCO-12 a submit without our script sends no code",
  { tag: ["@FR-02", "@NFR-67", NO_REPEAT] },
  async ({ page }) => {
    await open(page, "light", "en");
    await page.route(
      ({ pathname }) => pathname === "/",
      (route) =>
        route.fulfill({
          contentType: "text/html",
          body: '<!doctype html><html lang="en"><title>TEST sent</title>',
        }),
    );
    const requests = watchRequests(page);
    await codeField(page).fill(CODE);
    // Some password apps do this. The browser then tells no script.
    await codeField(page).evaluate((field) => {
      if (field instanceof HTMLInputElement) field.form?.submit();
    });
    await expect(page).toHaveTitle("TEST sent");
    expect(callsOf(requests)).toEqual([
      expect.stringMatching(/^POST [^?]*\n.*\nusername=Scrivener\+vault$/),
    ]);
    expect(await placesOfCode(page, requests, CODE, SECRET)).toEqual([]);
  },
);

/** Puts the code into one place, and names what the search must find. */
type Plant = readonly [
  title: string,
  places: readonly string[],
  plant: (code: string) => unknown,
];

const PLANTS: readonly Plant[] = [
  [
    "the address",
    ["address", "history"],
    (code) => {
      history.replaceState(null, "", `?TEST=${code}`);
    },
  ],
  [
    "an older address",
    ["history"],
    (code) => {
      history.pushState(null, "", `?TEST=${code}`);
      history.pushState(null, "", "/");
    },
  ],
  [
    "the state of the history",
    ["history"],
    (code) => {
      history.replaceState({ TEST: code }, "");
    },
  ],
  [
    "the title",
    ["page", "title"],
    (code) => {
      document.title = code;
    },
  ],
  [
    "an attribute",
    ["page"],
    (code) => {
      document.body.setAttribute("data-test", code);
    },
  ],
  [
    "a field",
    ["field"],
    (code) => {
      for (const field of [...document.forms].flatMap((form) => [
        ...form.elements,
      ])) {
        if (field instanceof HTMLInputElement && field.type === "password") {
          field.value = code;
        }
      }
    },
  ],
  [
    "the local storage",
    ["local storage"],
    (code) => {
      localStorage.setItem("TEST", code);
    },
  ],
  [
    "the session storage",
    ["session storage"],
    (code) => {
      sessionStorage.setItem("TEST", code.replaceAll("-", ""));
    },
  ],
  [
    "a cookie",
    ["cookie"],
    (code) => {
      document.cookie = `TEST=${code}; Secure`;
    },
  ],
  [
    "a database",
    ["database"],
    () =>
      new Promise((done, failed) => {
        const request = indexedDB.open("TEST");
        request.onsuccess = () => {
          request.result.close();
          done(null);
        };
        request.onerror = failed;
      }),
  ],
  ["the cache", ["cache"], () => caches.open("TEST").then(() => null)],
  [
    "a global object",
    ["global"],
    (code) => {
      Object.assign(window, { TEST: { code } });
    },
  ],
  [
    "the address of a request",
    ["request"],
    (code) => fetch(`/api/TEST?code=${code}`).then(() => null),
  ],
  [
    "a header",
    ["request"],
    (code) =>
      fetch("/api/TEST", { headers: { "X-Test": code } }).then(() => null),
  ],
  [
    "a body",
    ["request"],
    (code) =>
      fetch("/api/TEST", { method: "POST", body: btoa(code) }).then(() => null),
  ],
];

for (const [title, places, plant] of PLANTS) {
  test(
    `T-VCO-12 the search finds a code that is planted in ${title}`,
    { tag: ["@FR-02", "@NFR-67", NO_REPEAT] },
    async ({ page }) => {
      await open(page, "light", "en");
      await answerCalls(page);
      const requests = watchRequests(page);
      expect(await placesOfCode(page, requests, CODE, SECRET)).toEqual([]);
      await page.evaluate(plant, CODE);
      expect(await placesOfCode(page, requests, CODE, SECRET)).toEqual(places);
    },
  );
}

test(
  "the form works with the keyboard only",
  { tag: NO_REPEAT },
  async ({ page }) => {
    await open(page, "light", "en");
    let release = (): void => undefined;
    const isReleased = new Promise<void>((done) => {
      release = done;
    });
    await page.route("**/api/**", async (route) => {
      await isReleased;
      await route.fulfill({ body: "TEST" });
    });
    const form = part(page, UNLOCK);
    await form.getByRole("textbox", { name: "User name" }).focus();
    await page.keyboard.press("Tab");
    await expect(codeField(page)).toBeFocused();
    await expect(codeField(page)).toHaveCSS("outline-width", "3px");
    await page.keyboard.type(CODE.toLowerCase());
    await page.keyboard.press("Tab");
    await expect(
      form.getByRole("button", { name: "Show the vault code" }),
    ).toBeFocused();
    await page.keyboard.press("Tab");
    await page.keyboard.press("Enter");
    await expect(
      form.getByRole("button", { name: "Opening the vault..." }),
    ).toBeFocused();
    await expect(codeField(page)).toBeDisabled();
    await form.screenshot({ path: `${PICTURES}/vault-code-busy.png` });
    release();
    await expect(codeField(page)).toBeFocused();
    await expect(codeField(page)).toHaveAttribute("aria-invalid", "true");
  },
);

/** The three forms with a mistake, a filled field and an empty one. */
async function showStates(page: Page) {
  const wrong = CODE.replace("E209", "E208");
  await codeField(page, UNLOCK).fill(wrong);
  await codeField(page, UNLOCK).press("Enter");
  await expect(codeField(page, UNLOCK)).toHaveAttribute("aria-invalid", "true");
  await press(page, SAVE, "Put the TEST code");
}

for (const { name, theme, width, height } of [
  ...VIEWS,
  { name: "small-light", theme: "light", width: 320, height: 568 },
  { name: "small-dark", theme: "dark", width: 320, height: 568 },
] as const) {
  test(
    `the forms have no fault for axe and fit, with a picture: ${name}`,
    { tag: NO_REPEAT },
    async ({ page }) => {
      await page.setViewportSize({ width, height });
      await open(page, theme, "en");
      await showStates(page);
      await pictureOfPart(page, TITLE, `vault-code-${name}-en`);
      expect(await axeFaults(page)).toEqual([]);

      await open(page, theme, "de");
      const german = part(page, UNLOCK).getByLabel("Tresorcode", {
        exact: true,
      });
      await german.fill("U");
      await german.press("Enter");
      await expect(german).toHaveAccessibleDescription(
        /^Gruppe 1 hat ein falsches Zeichen\./,
      );
      await pictureOfPart(page, TITLE, `vault-code-${name}-de`);
      expect(await axeFaults(page)).toEqual([]);
      const wide = await page.evaluate(
        () => document.documentElement.scrollWidth,
      );
      expect(wide).toBeLessThanOrEqual(width);
    },
  );
}

for (const { name, theme, width, height } of VIEWS) {
  test(
    `T-REF-01 the forms beside the first run and the unlock page: ${name}`,
    { tag: NO_REPEAT },
    async ({ page }) => {
      await page.setViewportSize({ width, height });
      await open(page, theme, "en");
      await showStates(page);
      const built = await pictureOfPart(page, TITLE);
      await serveMock(page);
      for (const state of [
        "p03",
        "p03-mistake",
        "p02-code-shown",
        "p02-step3",
      ]) {
        await page.setViewportSize({ width, height });
        await page.goto(`/mock/desk/index.html?app=1&theme=${theme}#${state}`);
        await expect(
          page.getByRole("textbox", { name: "User name" }),
        ).toBeVisible();
        await page.evaluate(() => document.fonts.ready.then(() => null));
        const mock = await page.screenshot({ fullPage: true });
        await saveComparison(page, `compare-${state}-${name}`, [mock, built]);
      }
    },
  );
}

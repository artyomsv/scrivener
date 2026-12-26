import type { Locator, Page } from "@playwright/test";
import { axeFaults } from "../fixtures/axe.ts";
import { expect, test } from "../fixtures/listeners.ts";
import { open, PICTURES, saveComparison, serveMock, VIEWS } from "./page.ts";

// The listeners of "test" make each of these tests red if there is a CSP report.

/** Each sample, and how the mock-up shows the same one. */
const LAYERS = [
  {
    id: "question",
    role: "dialog",
    title: "Delete TEST-Praemien-P1.pdf?",
    mock: ["dialog", "delete-document"],
  },
  {
    id: "warning",
    role: "alertdialog",
    title: "Your vault locks soon",
    mock: ["dialog", "lock-warning"],
  },
  {
    id: "long dialog",
    role: "dialog",
    title: "Send these documents to the analyst?",
    mock: ["dialog", "run-approval"],
  },
  {
    id: "side panel",
    role: "complementary",
    title: "Change details",
    mock: ["panel", "details"],
  },
  {
    id: "leave question",
    role: "dialog",
    // Its words are in the translation files, and some tests are in German.
    title: /^(Leave without saving|Ohne Speichern verlassen)\?$/,
    mock: ["dialog", "leave-unsaved"],
  },
  {
    id: "fresh check",
    role: "dialog",
    title: /^(Confirm with your key|Bestätigen Sie mit Ihrem Schlüssel)$/,
    mock: ["dialog", "fresh-check"],
  },
] as const;
type Layer = (typeof LAYERS)[number];

async function openPage(
  page: Page,
  { width = 1280, height = 900, theme = "light", language = "en" } = {},
) {
  await page.setViewportSize({ width, height });
  await open(page, theme, language);
}

function buttonOf(page: Page, { id }: Pick<Layer, "id">): Locator {
  return page.getByRole("button", { name: `Open the ${id}` });
}

/** Opens a sample with the keyboard. */
async function openLayer(page: Page, layer: Layer): Promise<Locator> {
  await buttonOf(page, layer).focus();
  await page.keyboard.press("Enter");
  const shown = page.getByRole(layer.role, { name: layer.title });
  await expect(shown).toBeVisible();
  await expect(shown.getByRole("heading", { level: 2 })).toBeFocused();
  return shown;
}

function hasFocus(layer: Locator): Promise<boolean> {
  return layer.evaluate((element) => element.contains(document.activeElement));
}

/** The chosen version of the mock-up, as design/reference/make.mjs opens it. */
async function openMock(
  page: Page,
  theme: string,
  mock: Layer["mock"] | readonly ["dialog", "recovery-check"],
) {
  await serveMock(page);
  await page.goto(`/mock/desk/index.html?app=1&theme=${theme}#p04`);
  await expect(page.getByRole("heading", { level: 1 }).first()).toBeVisible();
  await page.evaluate(([kind, name]) => {
    const { Mock } = window as unknown as {
      Mock: Record<string, (name: string) => void>;
    };
    Mock[kind]?.(name);
  }, mock);
  await page.evaluate(() => document.fonts.ready.then(() => null));
}

for (const { name, theme, width, height } of VIEWS) {
  for (const layer of LAYERS) {
    const id = layer.id.replace(" ", "-");
    test(`T-REF-01 ${layer.id} beside the mock-up: ${name}`, async ({
      page,
    }) => {
      await openPage(page, { width, height, theme });
      await openLayer(page, layer);
      const built = await page.screenshot();
      await openMock(page, theme, layer.mock);
      const mock = await page.screenshot();
      await saveComparison(page, `compare-${id}-${name}`, [mock, built]);
    });
  }
}

for (const layer of LAYERS) {
  test(`${layer.id}: focus in, focus inside, Escape and focus back`, async ({
    page,
  }) => {
    await openPage(page);
    const shown = await openLayer(page, layer);
    for (const key of ["Tab", "Shift+Tab"]) {
      for (let count = 0; count < 5; count++) {
        await page.keyboard.press(key);
        expect(await hasFocus(shown)).toBe(true);
      }
    }
    const behind = page.getByRole("main", { includeHidden: true });
    const isInert = await behind.evaluate((element) => {
      let each: Element | null = element;
      while (each !== null && !each.hasAttribute("inert")) {
        each = each.parentElement;
      }
      return each !== null;
    });
    expect(isInert).toBe(true);

    await page.keyboard.press("Escape");
    await expect(shown).toHaveCount(0);
    await expect(buttonOf(page, layer)).toBeFocused();
    await expect(page.getByRole("main")).toContainText("Deleted: 0");
  });

  test(`${layer.id}: a click outside changes nothing`, async ({ page }) => {
    await openPage(page);
    const shown = await openLayer(page, layer);
    await page.mouse.click(5, 5);
    await page.mouse.click(5, 5);
    await expect(shown).toBeVisible();
    await expect.poll(() => hasFocus(shown)).toBe(true);
  });

  for (const theme of ["light", "dark"]) {
    for (const width of [1280, 320]) {
      test(`${layer.id}: axe finds nothing: ${theme} ${String(width)}`, async ({
        page,
      }) => {
        await openPage(page, { width, theme, language: "de" });
        const shown = await openLayer(page, layer);
        expect(await axeFaults(page)).toEqual([]);
        // Nothing is wider than the window.
        const right = await shown.evaluate((element) => {
          const parts = document.createTreeWalker(
            element,
            NodeFilter.SHOW_ELEMENT,
          );
          let end = 0;
          do {
            const part = parts.currentNode as Element;
            end = Math.max(end, part.getBoundingClientRect().right);
          } while (parts.nextNode() !== null);
          return end;
        });
        expect(right).toBeLessThanOrEqual(width);
        await page.screenshot({
          path: `${PICTURES}/${layer.id.replace(" ", "-")}-${theme}-${String(width)}-de.png`,
        });
      });
    }
  }
}

test.describe("the recovery key in the fresh check", () => {
  async function openKey(page: Page): Promise<Locator> {
    const code = await openLayer(page, LAYERS[5]);
    await code
      .getByRole("button", { name: /^(Use the|Wiederherstellungsschlüssel v)/ })
      .click();
    const shown = page.getByRole("dialog", {
      name: /^(Type the recovery key|Geben Sie den Wiederherstellungsschlüssel ein)$/,
    });
    await expect(shown.getByRole("textbox")).toHaveCount(9);
    await expect(shown.getByRole("textbox").first()).toBeFocused();
    return shown;
  }

  for (const { name, theme, width, height } of VIEWS) {
    test(`T-REF-01 beside the mock-up: ${name}`, async ({ page }) => {
      await openPage(page, { width, height, theme });
      await openKey(page);
      const built = await page.screenshot();
      await openMock(page, theme, ["dialog", "recovery-check"]);
      const mock = await page.screenshot();
      await saveComparison(page, `compare-recovery-check-${name}`, [
        mock,
        built,
      ]);
    });
  }

  for (const theme of ["light", "dark"]) {
    test(`axe finds nothing at 320 px: ${theme}`, async ({ page }) => {
      await openPage(page, { width: 320, theme, language: "de" });
      const shown = await openKey(page);
      expect(await axeFaults(page)).toEqual([]);
      await page.screenshot({
        path: `${PICTURES}/recovery-check-${theme}-320-de.png`,
      });
      await page.keyboard.press("Escape");
      await expect(shown).toHaveCount(0);
      await expect(buttonOf(page, LAYERS[5])).toBeFocused();
    });
  }
});

test("the second question is a new step, and Enter twice deletes nothing", async ({
  page,
}) => {
  await openPage(page);
  const shown = await openLayer(page, LAYERS[0]);
  await page.keyboard.press("Tab");
  await expect(
    shown.getByRole("button", { name: "Delete document" }),
  ).toBeFocused();
  await page.keyboard.press("Enter");
  await expect(shown).toContainText("A frozen return uses this document.");
  await expect(shown.getByRole("heading")).toBeFocused();
  await page.keyboard.press("Enter");
  await expect(shown).toBeVisible();
  await page.keyboard.press("Tab");
  await page.keyboard.press("Enter");
  await expect(shown).toHaveCount(0);
  await expect(page.getByRole("main")).toContainText("Deleted: 1");
  await expect(buttonOf(page, LAYERS[0])).toBeFocused();
});

test("a dialog over the side panel gives the focus back to the panel", async ({
  page,
}) => {
  await openPage(page);
  const panel = await openLayer(page, LAYERS[3]);
  const ask = panel.getByRole("button", { name: "Delete this document" });
  await ask.focus();
  await page.keyboard.press("Enter");
  const dialog = page.getByRole("dialog");
  await expect(dialog.getByRole("heading")).toBeFocused();
  await page.screenshot({ path: `${PICTURES}/dialog-over-panel.png` });
  await page.keyboard.press("Escape");
  await expect(dialog).toHaveCount(0);
  await expect(panel).toBeVisible();
  await expect(ask).toBeFocused();
  await page.keyboard.press("Escape");
  await expect(panel).toHaveCount(0);
  await expect(buttonOf(page, LAYERS[3])).toBeFocused();
});

test("the lock warning opens above a dialog and gives the focus back to it", async ({
  page,
}) => {
  await openPage(page);
  const button = page.getByRole("button", {
    name: "A warning over a question",
  });
  await button.focus();
  await page.keyboard.press("Enter");
  const warning = page.getByRole("alertdialog", { name: LAYERS[1].title });
  await expect(warning.getByRole("heading")).toBeFocused();
  const question = page.getByRole("dialog", {
    name: LAYERS[0].title,
    includeHidden: true,
  });
  await expect(question).toBeVisible();
  await page.keyboard.press("Shift+Tab");
  expect(await hasFocus(warning)).toBe(true);
  expect(await axeFaults(page)).toEqual([]);
  await page.screenshot({ path: `${PICTURES}/warning-over-dialog.png` });

  // A click needs that nothing lies over the button.
  await warning.getByRole("button", { name: "Stay open" }).click();
  await expect(warning).toHaveCount(0);
  await expect(question.getByRole("heading")).toBeFocused();
  await page.keyboard.press("Escape");
  await expect(question).toHaveCount(0);
  await expect(button).toBeFocused();
});

test("on a phone the side panel is a full page", async ({ page }) => {
  await openPage(page, { width: 390, height: 844 });
  const panel = await openLayer(page, LAYERS[3]);
  expect(await panel.boundingBox()).toEqual({
    x: 0,
    y: 0,
    width: 390,
    height: 844,
  });
  await panel.getByRole("button", { name: "Close" }).click();
  await expect(panel).toHaveCount(0);
});

test("the keyboard scrolls long content, and the buttons stay", async ({
  page,
}) => {
  await openPage(page, { width: 390, height: 480 });
  const shown = await openLayer(page, LAYERS[2]);
  const area = shown.getByRole("group", { name: LAYERS[2].title });
  await page.keyboard.press("Shift+Tab");
  await expect(area).toBeFocused();
  await page.keyboard.press("End");
  await expect
    .poll(() => area.evaluate((element) => element.scrollTop))
    .toBeGreaterThan(0);
  await expect(
    shown.getByRole("button", { name: "Send and start" }),
  ).toBeInViewport({ ratio: 1 });
});

test.describe("on an iPhone", () => {
  test.use({
    userAgent:
      "Mozilla/5.0 (iPhone; CPU iPhone OS 18_7 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Mobile/15E148 Safari/604.1",
  });

  test.beforeEach(async ({ page }) => {
    await page.addInitScript(() => {
      // React Aria asks these two for the platform.
      Object.defineProperties(Navigator.prototype, {
        platform: { get: () => "iPhone" },
        userAgentData: { get: () => undefined },
      });
    });
  });

  for (const [role, part, name] of [
    ["listbox", "Form fields", "1970 Year of the paper"],
    ["menu", "Tabs, menu, disclosure, tooltip", "Actions for TEST.pdf"],
  ] as const) {
    test(`an open ${role}: no blocked style element`, async ({ page }) => {
      await openPage(page, { width: 390, height: 844 });
      await page
        .getByRole("region", { name: part, exact: true })
        .getByRole("button", { name })
        .focus();
      await page.keyboard.press("Enter");
      await expect(page.getByRole(role)).toBeVisible();
      // The page behind does not scroll, so the code with the style element did run.
      expect(
        await page.evaluate(() => [
          getComputedStyle(document.body).overscrollBehaviorY,
          [...document.head.children].filter(
            ({ localName }) => localName === "style",
          ).length,
        ]),
      ).toEqual(["contain", 0]);
    });
  }

  for (const layer of LAYERS) {
    test(`${layer.id}: no blocked style element`, async ({ page }) => {
      await openPage(page, { width: 390, height: 844 });
      const usual = await page.evaluateHandle(
        () => Reflect.get(HTMLElement.prototype, "focus") as unknown,
      );
      const shown = await openLayer(page, layer);
      const behaviour = () =>
        page.evaluate(
          (focus) => ({
            // An open dialog has its own "focus" only on the way for an iPhone.
            isPhoneWay: HTMLElement.prototype.focus !== focus,
            scroll: getComputedStyle(document.body).overscrollBehaviorY,
            styles: [...document.head.children].filter(
              ({ localName }) => localName === "style",
            ).length,
          }),
          usual,
        );
      expect(await behaviour()).toEqual({
        isPhoneWay: true,
        scroll: "contain",
        styles: 0,
      });
      await page.keyboard.press("Escape");
      await expect(shown).toHaveCount(0);
      expect(await behaviour()).toEqual({
        isPhoneWay: false,
        scroll: "auto",
        styles: 0,
      });
    });
  }
});

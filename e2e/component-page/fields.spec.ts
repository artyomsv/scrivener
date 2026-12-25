import type { Locator, Page } from "@playwright/test";
import { axeFaults } from "../fixtures/axe.ts";
import { expect, test } from "../fixtures/listeners.ts";
import {
  compareWithMock,
  open,
  pictureOfPart,
  PICTURES,
  VIEWS,
} from "./page.ts";

// The fields of forms. The listeners of "test" also make a CSP report or a report of Trusted Types
// red, so each list that opens here is a proof for React Aria with our policy.

const FIELDS = "Form fields";
const STATES = "All states of a field";

function part(page: Page, name = FIELDS) {
  return page.getByRole("region", { name, exact: true });
}

for (const { name, theme, width, height } of VIEWS) {
  test(`T-REF-01 ${FIELDS} beside the mock-up: ${name}`, async ({ page }) => {
    await page.setViewportSize({ width, height });
    await compareWithMock(page, theme, `compare-fields-${name}`, {
      built: FIELDS,
      mock: "Form parts",
    });
  });

  test(`pictures of the states and the open lists: ${name}`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height });
    await open(page, theme, "de");
    await pictureOfPart(page, STATES, `fields-states-${name}`);
    for (const [picture, list] of [
      ["select", "1970 Year of the paper"],
      ["filter", "Year (1)"],
      ["suggestions", "Vorschläge zeigen Issuer, with suggestions"],
    ] as const) {
      const button = part(page).getByRole("button", {
        name: list,
        exact: true,
      });
      // The suggestions close when the page scrolls. So it scrolls before the press, and the event of
      // it comes with the next frame.
      await button.scrollIntoViewIfNeeded();
      await page.evaluate(
        () =>
          new Promise((done) => {
            requestAnimationFrame(() => requestAnimationFrame(done));
          }),
      );
      await button.click();
      await expect(page.getByRole("listbox")).toBeVisible();
      await page.screenshot({
        path: `${PICTURES}/fields-${picture}-${name}.png`,
      });
      await page.keyboard.press("Escape");
      await expect(page.getByRole("listbox")).toHaveCount(0);
    }
  });
}

for (const theme of ["light", "dark"] as const) {
  test(`axe finds no fault on the component page: ${theme}`, async ({
    page,
  }) => {
    await open(page, theme, "en");
    expect(await axeFaults(page)).toEqual([]);
  });

  test(`axe finds no fault in an open list: ${theme}`, async ({ page }) => {
    await open(page, theme, "en");
    for (const name of ["1970 Year of the paper", "Year (1)"]) {
      await part(page).getByRole("button", { name, exact: true }).click();
      await expect(page.getByRole("listbox")).toBeVisible();
      expect(await axeFaults(page)).toEqual([]);
      await page.keyboard.press("Escape");
      await expect(page.getByRole("listbox")).toHaveCount(0);
    }
  });
}

test("axe finds a planted field without a name", async ({ page }) => {
  await open(page, "light", "en");
  await part(page)
    .getByRole("textbox", { name: "Filing date" })
    .evaluate((field) => {
      field.removeAttribute("aria-labelledby");
      field.id = "TEST-no-label";
    });
  expect(await axeFaults(page)).toEqual([
    expect.stringMatching(/^label: .*TEST-no-label/),
  ]);
});

test("a field is read with its error, its hint and its counter", async ({
  page,
}) => {
  await open(page, "light", "en");
  const field = part(page, STATES).getByRole("textbox", {
    name: "Text, too long",
  });
  await expect(field).toHaveAttribute("aria-invalid", "true");
  await expect(field).toHaveAccessibleDescription(
    "This text is too long. TEST hint of a field 9 of 5",
  );
  await field.fill("TEST");
  await expect(field).toHaveAccessibleDescription(
    "This text is too long. TEST hint of a field 4 of 5",
  );
});

test("the browser offers no text of a field later and does not check it", async ({
  page,
}) => {
  await open(page, "light", "en");
  for (const role of ["textbox", "searchbox", "combobox"] as const) {
    const fields = await page.getByRole(role).all();
    expect(fields.length).toBeGreaterThan(0);
    for (const field of fields) {
      // The one exception is the form of the vault code (part 08, section 16), see vaultCode.spec.ts.
      const isForPasswordApp = await field.evaluate(
        (input) =>
          input instanceof HTMLInputElement && input.form?.method === "post",
      );
      await expect(field).toHaveAttribute(
        "autocomplete",
        isForPasswordApp ? /^(username|(current|new)-password)$/ : "off",
      );
      await expect(field).toHaveAttribute("spellcheck", "false");
    }
  }
});

test("a Select works with the keyboard only", async ({ page }) => {
  await open(page, "light", "en");
  await part(page).getByRole("textbox", { name: "Kinder" }).focus();
  await page.keyboard.press("Tab");
  const select = part(page).getByRole("button", { name: /Year of the paper$/ });
  await expect(select).toBeFocused();
  await expect(select).toHaveCSS("outline-width", "3px");

  await page.keyboard.press("Enter");
  await expect(page.getByRole("option", { name: "1970" })).toBeFocused();
  await page.keyboard.press("ArrowDown");
  await expect(page.getByRole("option", { name: "1969" })).toBeFocused();
  await page.keyboard.press("Enter");
  await expect(page.getByRole("listbox")).toHaveCount(0);
  await expect(select).toHaveAccessibleName("1969 Year of the paper");
  await expect(select).toBeFocused();

  await page.keyboard.press("Enter");
  await page.keyboard.press("ArrowUp");
  await page.keyboard.press("Escape");
  await expect(page.getByRole("listbox")).toHaveCount(0);
  await expect(select).toHaveAccessibleName("1969 Year of the paper");
  await expect(select).toBeFocused();
});

test("a MultiSelect works with the keyboard only", async ({ page }) => {
  await open(page, "light", "en");
  const filter = part(page).getByRole("button", { name: /^Year/ });
  await filter.focus();
  await page.keyboard.press("Enter");
  await expect(page.getByRole("option", { name: /^1970/ })).toBeFocused();
  await page.keyboard.press("Space");
  await page.keyboard.press("ArrowDown");
  await page.keyboard.press("Space");
  await expect(page.getByRole("option", { selected: true })).toHaveText([
    /1969/,
  ]);
  await page.keyboard.press("Space");
  await page.keyboard.press("Escape");
  await expect(filter).toHaveAccessibleName("Year");
  await expect(filter).toBeFocused();
});

test("a ComboBox works with the keyboard only", async ({ page }) => {
  await open(page, "light", "en");
  const field = part(page).getByRole("combobox", { name: "Issuer" });
  await field.focus();
  await page.keyboard.type("ins");
  await expect(page.getByRole("option")).toHaveText(["TEST Insurer"]);
  await page.keyboard.press("ArrowDown");
  await page.keyboard.press("Enter");
  await expect(field).toHaveValue("TEST Insurer");
  await expect(page.getByRole("listbox")).toHaveCount(0);

  await page.keyboard.type(" 2");
  await page.keyboard.press("Tab");
  await expect(field).toHaveValue("TEST Insurer 2");
});

test("the choices and the search work with the keyboard only", async ({
  page,
}) => {
  await open(page, "light", "en");
  const fields = part(page);
  await fields.getByRole("radio", { name: "TEST Person 1" }).focus();
  await page.keyboard.press("ArrowDown");
  await expect(fields.getByRole("radio", { name: "Person 2" })).toBeChecked();
  await page.keyboard.press("Tab");
  const yes = fields.getByRole("checkbox", { name: "I understand this" });
  await expect(yes).toBeFocused();
  await page.keyboard.press("Space");
  await expect(yes).not.toBeChecked();
  await page.keyboard.press("Tab");
  await page.keyboard.press("Tab");
  const toggle = fields.getByRole("switch", { name: "Compact list" });
  await expect(toggle).toBeFocused();
  await page.keyboard.press("Space");
  await expect(toggle).not.toBeChecked();

  const search = fields.getByRole("searchbox", { name: "Search" });
  await search.focus();
  await page.keyboard.type("TEST");
  await expect(search).toHaveValue("TEST");
  await page.keyboard.press("Escape");
  await expect(search).toHaveValue("");
});

/** Presses with the pointer beside the hidden input, where a person sees the box. */
async function pressBox(page: Page, box: Locator) {
  await box.scrollIntoViewIfNeeded();
  const place = await box.boundingBox();
  if (place === null) throw new Error("The box is not on the page");
  await page.mouse.click(place.x + 10, place.y + 5);
}

test("nothing changes while the form is saved", async ({ page }) => {
  await open(page, "light", "en");
  const other = part(page).getByRole("checkbox", { name: "I understand this" });
  await pressBox(page, other);
  await expect(other).not.toBeChecked();

  const form = page.getByRole("group", { name: "Form that is saved" });
  await expect(form.getByRole("textbox")).toBeDisabled();
  await expect(form.getByRole("button")).toBeDisabled();
  for (const box of [
    form.getByRole("checkbox"),
    form.getByRole("switch"),
    form.getByRole("radio", { name: "TEST Person 2" }),
  ]) {
    await expect(box).toBeDisabled();
    const before = await box.isChecked();
    await pressBox(page, box);
    expect(await box.isChecked()).toBe(before);
  }
});

import type { Page } from "@playwright/test";

// The three forms of the vault code on the component page.

export const UNLOCK = "Form to unlock";
export const TEST = "Form to check a new code";
export const SAVE = "Form to save a new code";

export function part(page: Page, name: string) {
  return page.getByRole("region", { name, exact: true });
}

export function codeField(page: Page, name = UNLOCK) {
  const label = name === SAVE ? "New vault code" : "Vault code";
  return part(page, name).getByLabel(label, { exact: true });
}

export async function press(page: Page, name: string, button: string) {
  await part(page, name).getByRole("button", { name: button }).click();
}

/** The answer has no JSON: the app reads it as a fault, and the browser writes no line. */
export async function answerCalls(
  page: Page,
  kind: "passed" | "fault" = "passed",
) {
  await page.route("**/api/**", (route) =>
    route.fulfill(
      kind === "passed" ? { json: { state: "PASSED" } } : { body: "TEST" },
    ),
  );
}

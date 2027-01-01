import type { Page } from "@playwright/test";

const ACTIVITY = "**/api/vault/activity";

/**
 * The person moves the wheel, and the activity call of this tab waits for its answer. Returns the refusal, as
 * the service gives it for a session that is over.
 */
export async function holdActivityCall(
  page: Page,
  passTime?: () => Promise<void>,
): Promise<() => Promise<void>> {
  let refuse = (): void => undefined;
  let end = (): void => undefined;
  const wait = new Promise<void>((resolve) => {
    refuse = resolve;
  });
  const isOver = new Promise<void>((resolve) => {
    end = resolve;
  });
  await page.route(ACTIVITY, async (route) => {
    await wait;
    await route.fulfill({
      status: 423,
      contentType: "application/problem+json",
      body: JSON.stringify({ code: "vault_locked" }),
    });
    end();
  });
  const asked = page.waitForRequest(ACTIVITY);
  await page.mouse.wheel(0, 1);
  await passTime?.();
  await asked;
  return () => {
    refuse();
    return isOver;
  };
}

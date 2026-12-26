import type { Page } from "@playwright/test";
import { expect } from "../../fixtures/listeners.ts";

export const SENTENCE = {
  en: "Keep your documents locked with your own key, find them, and prepare your tax return.",
  de: "Halten Sie Ihre Dokumente mit Ihrem Schlüssel verschlossen, finden Sie sie wieder und bereiten Sie Ihre Steuererklärung vor.",
};

export const REASONS = {
  LOGIN_ENDED: "Your login ended.",
  LOGGED_OUT: "You are logged out.",
  ACCOUNT_DELETED: "Your account is deleted.",
};

/**
 * Opens the welcome page as after a logout: the reason is in the tab before the app starts. The first load
 * only gives the tab a page that can store it. A start script cannot do this in Firefox: it also runs in
 * the empty document before the first page, which has no storage and an empty address.
 */
export async function openWithReason(page: Page, reason: string) {
  await page.goto("/welcome");
  // The app has taken an older reason out by now.
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await page.evaluate((text) => {
    sessionStorage.setItem("docvault.reason", text);
  }, reason);
  await page.reload();
}

/**
 * From the next load on, GET /api/me says that the login service is down. The app gets this answer from
 * its own page: Chromium writes each answer 503 of a server to the console, and the listeners refuse
 * each line. Returns a function that makes the real answers come back.
 */
export async function breakLoginService(page: Page) {
  await page.addInitScript(() => {
    const real = window.fetch.bind(window);
    window.fetch = (input, init) => {
      const isBack = document.documentElement.hasAttribute("data-test-back");
      if (input !== "/api/me" || isBack) return real(input, init);
      return Promise.resolve(
        new Response('{"code":"login_service_unavailable"}', {
          status: 503,
          headers: {
            "Content-Type": "application/problem+json",
            "Retry-After": "0",
          },
        }),
      );
    };
  });
  return () =>
    page.evaluate(() => {
      document.documentElement.setAttribute("data-test-back", "");
    });
}

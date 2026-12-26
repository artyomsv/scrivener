import type { Page } from "@playwright/test";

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
 * Opens the welcome page as after a logout: the reason is in the tab before the app starts. The name of
 * the window stays in the tab, so a reload does not set the reason again.
 */
export async function openWithReason(page: Page, reason: string) {
  await page.addInitScript((text) => {
    // Firefox runs this also in the empty page that is there first. It has no storage.
    if (location.protocol === "about:" || window.name === "TEST-set") return;
    window.name = "TEST-set";
    sessionStorage.setItem("docvault.reason", text);
  }, reason);
  await page.goto("/welcome");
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

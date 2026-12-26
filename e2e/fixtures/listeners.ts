import {
  test as base,
  type BrowserContext,
  type ConsoleMessage,
  type Page,
  type Request,
} from "@playwright/test";
import { target } from "../target.ts";
import { hideCodes } from "./codeText.ts";

// T-UIX-02: no CSP violation, no console output and no request to another origin, in every test.
// e2e/self-test holds one page with a planted fault for each listener.

type Report = (kind: string, page: Page | null, detail: string) => void;

const APP = new URL(target.baseUrl).origin;
const LOGIN = new URL(target.loginUrl).origin;
const CSP_BINDING = "docvaultCspViolation";

/** The path only: an address can be the one of a stage, and the log is public. */
function placeOf(page: Page | null): string {
  if (page === null || !URL.canParse(page.url())) return "no page";
  return new URL(page.url()).pathname;
}

/** Null: a service worker, or a new tab that has no page yet. */
function pageOf(request: Request): Page | null {
  try {
    return request.frame().page();
  } catch {
    return null;
  }
}

/** The login page can load its own files. A page of the app can only go there. */
function isPermitted(request: Request): boolean {
  const { origin, protocol } = new URL(request.url());
  if (origin === APP || !/^https?:$/.test(protocol)) return true;
  if (origin !== LOGIN) return false;
  if (request.isNavigationRequest()) return true;
  const page = pageOf(request);
  return page !== null && new URL(page.url()).origin === LOGIN;
}

/** An answer with a fault that a test wants to see. */
export interface Refusal {
  path: RegExp;
  status: number;
}

const wantedRefusals = new WeakMap<BrowserContext, Refusal[]>();

/**
 * Chromium and WebKit write each answer 4xx to the console. This permits one line, for one path and one
 * status. The self-tests plant other lines.
 */
export function expectRefusal(page: Page, refusal: Refusal): void {
  const context = page.context();
  const wanted = wantedRefusals.get(context) ?? [];
  wantedRefusals.set(context, [...wanted, refusal]);
}

/** No answer with a fault is wanted any more. The lines that are on their way still count as wanted. */
export async function endRefusals(page: Page): Promise<void> {
  const context = page.context();
  await waitForMessages(context);
  wantedRefusals.delete(context);
}

/** Takes the refusal out, so the same line a second time is a finding. */
function isWanted(context: BrowserContext, message: ConsoleMessage): boolean {
  const { url } = message.location();
  if (message.type() !== "error" || !URL.canParse(url)) return false;
  const { origin, pathname } = new URL(url);
  const wanted = wantedRefusals.get(context) ?? [];
  const found = wanted.findIndex(
    ({ path, status }) =>
      origin === APP &&
      path.test(pathname) &&
      message
        .text()
        .startsWith(
          `Failed to load resource: the server responded with a status of ${String(status)} `,
        ),
  );
  if (found < 0) return false;
  wanted.splice(found, 1);
  return true;
}

async function listenForCsp(context: BrowserContext, report: Report) {
  await context.exposeBinding(
    CSP_BINDING,
    ({ page }, directive: string, blocked: string) => {
      report("CSP", page, `${directive} blocked ${blocked}`);
    },
  );
  await context.addInitScript((binding) => {
    window.addEventListener(
      "securitypolicyviolation",
      (event) => {
        const send = (
          window as unknown as Record<string, (...text: string[]) => void>
        )[binding];
        send?.(event.effectiveDirective, event.blockedURI);
      },
      { capture: true },
    );
  }, CSP_BINDING);
}

function listenForConsole(context: BrowserContext, report: Report) {
  context.on("console", (message) => {
    if (isWanted(context, message)) return;
    report("console", message.page(), `${message.type()}: ${message.text()}`);
  });
  // The browser writes an error that nobody catches to the console, but Playwright names it apart.
  context.on("weberror", (problem) => {
    report("console", problem.page(), String(problem.error()));
  });
}

function listenForRequests(context: BrowserContext, report: Report) {
  context.on("request", (request) => {
    if (isPermitted(request)) return;
    const { origin } = new URL(request.url());
    report("request", pageOf(request), `${request.resourceType()} ${origin}`);
  });
  context.on("page", (page) => {
    page.on("websocket", (socket) => {
      const { origin } = new URL(socket.url().replace(/^ws/, "http"));
      if (origin !== APP) report("request", page, `websocket ${origin}`);
    });
  });
}

/** Messages of a page arrive in their order, so after this answer all older ones are here. */
async function waitForMessages(context: BrowserContext) {
  await Promise.all(
    context.pages().map((page) =>
      // A page that is closed or on its way to another one has no answer.
      page.evaluate(() => null).catch(() => null),
    ),
  );
}

/** Each browser test uses this "test". The lint refuses the one of Playwright. */
export const test = base.extend<{ pageListeners: undefined }>({
  pageListeners: [
    async ({ context }, use) => {
      const findings: string[] = [];
      const report: Report = (kind, page, detail) => {
        // The detail can hold an address or a text of the page, so a stage does not show it.
        const shown =
          target.userSource === "local" ? hideCodes(detail).slice(0, 300) : "";
        findings.push(`${kind} at ${placeOf(page)} ${JSON.stringify(shown)}`);
      };
      listenForConsole(context, report);
      listenForRequests(context, report);
      await listenForCsp(context, report);
      await use(undefined);
      await waitForMessages(context);
      if (findings.length > 0) {
        throw new Error(
          ["The listeners found:", ...findings].join("\n  finding: "),
        );
      }
    },
    { auto: true },
  ],
});

export { expect } from "@playwright/test";

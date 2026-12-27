import {
  test as base,
  type BrowserContext,
  type ConsoleMessage,
  type Page,
  type Request,
} from "@playwright/test";
import { target } from "../target.ts";
import { hideCodes } from "./codeText.ts";
import { isKnownLine } from "./knownLines.ts";
import { LoginWay } from "./loginWay.ts";
import { isInPicture, waitForMessages } from "./picture.ts";

// T-UIX-02: no CSP violation, no console output and no request to another origin, in every test.
// e2e/self-test holds one page with a planted fault for each listener.

type Report = (
  kind: string,
  page: Page | null,
  detail: string,
  source?: string,
) => void;

const APP = new URL(target.baseUrl).origin;
const LOGIN = new URL(target.loginUrl).origin;
const CSP_BINDING = "docvaultCspViolation";

/** The path only: an address can be the one of a stage, and the log is public. */
function placeOf(page: Page | null): string {
  if (page === null || !URL.canParse(page.url())) return "no page";
  return new URL(page.url()).pathname;
}

/** Which call had the answer 4xx: the line of the browser has only its status. A part with a digit can be an ID. */
function sourceOf(message: ConsoleMessage): string {
  const { url } = message.location();
  if (!URL.canParse(url)) return "";
  const { origin, pathname } = new URL(url);
  if (origin !== APP || !pathname.startsWith("/api/")) return "";
  return ` from ${pathname.replaceAll(/[^/]*\d[^/]*/g, "(id)")}`;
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
  await Promise.all(context.pages().map(waitForMessages));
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
    report(
      "console",
      message.page(),
      `${message.type()}: ${message.text()}`,
      sourceOf(message),
    );
  });
  // The browser writes an error that nobody catches to the console, but Playwright names it apart.
  context.on("weberror", (problem) => {
    report("console", problem.page(), String(problem.error()));
  });
}

/** Not the page of a frame inside the page. */
function isForWholeTab(request: Request, page: Page): boolean {
  return request.isNavigationRequest() && request.frame() === page.mainFrame();
}

function listenForRequests(
  context: BrowserContext,
  browser: string,
  report: Report,
) {
  const way = new LoginWay<Page>(LOGIN);
  context.on("request", (request) => {
    const { origin } = new URL(request.url());
    const page = pageOf(request);
    if (page !== null && isForWholeTab(request, page)) way.starts(page, origin);
    if (isPermitted(request)) return;
    if (page !== null && way.isFile(page, origin, browser)) return;
    report("request", page, `${request.resourceType()} ${origin}`);
  });
  context.on("requestfailed", (request) => {
    const page = pageOf(request);
    if (page !== null && isForWholeTab(request, page)) way.ends(page);
  });
  context.on("page", (page) => {
    page.on("framenavigated", (frame) => {
      if (frame === page.mainFrame()) way.ends(page);
    });
    page.on("websocket", (socket) => {
      const { origin } = new URL(socket.url().replace(/^ws/, "http"));
      if (origin !== APP) report("request", page, `websocket ${origin}`);
    });
  });
}

/** Each browser test uses this "test". The lint refuses the one of Playwright. */
export const test = base.extend<{ pageListeners: undefined }>({
  pageListeners: [
    async ({ context, browserName }, use) => {
      const findings: string[] = [];
      const report: Report = (kind, page, detail, source = "") => {
        const isPicture = page !== null && isInPicture(page);
        if (isKnownLine({ kind, detail }, { browserName, isPicture })) return;
        // The detail can hold an address or a text of the page, so a stage does not show it.
        const shown =
          target.userSource === "local"
            ? hideCodes(detail).slice(0, 300) + source
            : "";
        findings.push(`${kind} at ${placeOf(page)} ${JSON.stringify(shown)}`);
      };
      listenForConsole(context, report);
      listenForRequests(context, browserName, report);
      await listenForCsp(context, report);
      await use(undefined);
      await Promise.all(context.pages().map(waitForMessages));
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

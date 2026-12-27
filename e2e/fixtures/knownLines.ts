/** What a listener found in a page, as the listeners report it. */
export interface Finding {
  kind: string;
  detail: string;
}

interface Moment {
  /** "chromium", "firefox" or "webkit". */
  browserName: string;
  /** The test takes a picture of this page now. */
  isPicture: boolean;
}

interface KnownLine extends Finding {
  browserName: string;
  onlyInPicture: boolean;
}

// All lines of Firefox and WebKit that are no fault of the app. A line with one other letter is a finding.
const LINES: KnownLine[] = [
  {
    // "debugger eval code" is the code that Playwright runs in the page: it asked for a size while the page
    // was loading. A line about a script of the app has the address of its file. A new version of Playwright
    // can change the number.
    browserName: "firefox",
    kind: "console",
    detail:
      'warning: [JavaScript Warning: "Layout was forced before the page was fully loaded. If stylesheets are not yet loaded this may cause a flash of unstyled content." {file: "debugger eval code" line: 401}]',
    onlyInPicture: false,
  },
  {
    // The way to the login goes over this host and leaves it at once. Firefox writes this when nobody pressed
    // something there before. A person presses "Log in" first. See docs/UNVERIFIED.md.
    browserName: "firefox",
    kind: "console",
    detail:
      'warning: [JavaScript Warning: "“app.localhost” has been classified as a bounce tracker. If it does not receive user activation within the next 3,600 seconds it will have its state purged."]',
    onlyInPicture: false,
  },
  {
    // Our server sends Cross-Origin-Opener-Policy, which protects the page, and not the second header that
    // SharedArrayBuffer needs. The app does not use this function. Only WebKit writes a line about it.
    browserName: "webkit",
    kind: "console",
    detail:
      "warning: This document is not cross-origin isolated because the Cross-Origin-Embedder-Policy header is missing (it must be 'require-corp'). window.crossOriginIsolated is false and SharedArrayBuffer is unavailable.",
    onlyInPicture: false,
  },
  // Before a picture, Playwright puts an empty style element into the page, and only in WebKit. Our CSP
  // refuses it. The same style element from the app gives the same two lines, so they are permitted only
  // while the test takes a picture.
  {
    browserName: "webkit",
    kind: "console",
    detail:
      "error: Refused to apply a stylesheet because its hash, its nonce, or 'unsafe-inline' does not appear in the style-src directive of the Content Security Policy.",
    onlyInPicture: true,
  },
  {
    browserName: "webkit",
    kind: "CSP",
    detail: "style-src-elem blocked inline",
    onlyInPicture: true,
  },
];

export function isKnownLine(found: Finding, moment: Moment): boolean {
  return LINES.some(
    ({ browserName, kind, detail, onlyInPicture }) =>
      browserName === moment.browserName &&
      kind === found.kind &&
      detail === found.detail &&
      (moment.isPicture || !onlyInPicture),
  );
}

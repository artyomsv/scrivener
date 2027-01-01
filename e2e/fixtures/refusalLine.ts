/** An answer with a fault that a test wants to see. */
export interface Refusal {
  path: RegExp;
  status: number;
}

/** One line of the console, with the address that the browser gives to it. */
export interface ConsoleLine {
  type: string;
  text: string;
  url: string;
}

// Firefox names a script that did not come, and no status. Its line belongs to the page that asked.
const FIREFOX_SCRIPT =
  /^\[JavaScript Warning: "Loading failed for the (?:module|<script>) with source “([^”]+)”\."/;

/** True: this is the line that a browser writes for this answer of the app. */
export function isRefusalLine(
  { type, text, url }: ConsoleLine,
  { path, status }: Refusal,
  app: string,
): boolean {
  const script =
    type === "warning" ? FIREFOX_SCRIPT.exec(text)?.[1] : undefined;
  const isAnswer =
    type === "error" &&
    text.startsWith(
      `Failed to load resource: the server responded with a status of ${String(status)} `,
    );
  const address = script ?? (isAnswer ? url : "");
  if (!URL.canParse(address)) return false;
  const { origin, pathname } = new URL(address);
  return origin === app && path.test(pathname);
}

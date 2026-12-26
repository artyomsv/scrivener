import { decide, type UserState } from "./guard";
import type { NavEntry, Page } from "./pages";

/** The name of a flag of GET /api/public-config, and the IDs of the pages that it turns on. */
export type Flags = Readonly<Record<string, readonly string[]>>;

/**
 * Turns on the steps of P02. The page itself is no page of FLAGS: the guard sends each user without a
 * vault to it, so without the flag it says that it is not ready.
 */
export const SETUP_FLAG = "setup-steps";

/** Turns on P03. No page of FLAGS for the same reason: a locked vault sends its user there. */
export const UNLOCK_FLAG = "unlock-page";

/**
 * Part 08, section 2.6. No page is behind a flag now. An entry is here as long as the flag is in
 * docvault.service.ops.Features. It hides a page and protects nothing.
 */
export const FLAGS: Flags = {};

export function flagOf(pageId: string, flags: Flags): string | undefined {
  return Object.keys(flags).find((flag) => flags[flag]?.includes(pageId));
}

export function isOn(
  pageId: string,
  features: readonly string[],
  flags: Flags,
): boolean {
  const flag = flagOf(pageId, flags);
  return flag === undefined || features.includes(flag);
}

/** The page that each entry opens: the first one that is on and that this user may see now. */
export function navigationOf(
  pages: readonly Page[],
  features: readonly string[],
  flags: Flags,
  user: UserState,
): Page[] {
  const first = new Map<NavEntry, Page>();
  for (const page of pages) {
    const { nav, pageId } = page;
    if (nav === undefined || first.has(nav)) continue;
    if (isOn(pageId, features, flags) && decide(page, user) === "page") {
      first.set(nav, page);
    }
  }
  return [...first.values()];
}

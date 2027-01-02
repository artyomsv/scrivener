import { decide, type UserState } from "./guard";
import type { NavEntry, Page } from "./pages";

/** The name of a flag of GET /api/public-config, and the IDs of the pages that it turns on. */
export type Flags = Readonly<Record<string, readonly string[]>>;

/**
 * Part 08, section 2.6. An entry is here as long as the flag is in docvault.service.ops.Features. It hides
 * a page and protects nothing.
 */
export const FLAGS: Flags = {
  // It hides only the button "Delete my account" of P27. The page itself stays: while the account closes,
  // all other pages lead there, and only there the person can cancel.
  // The page reads it itself (app/account/OwnAccount.tsx).
  "account-deletion": [],
  // Off until the export has everything (part 08, page P26).
  export: ["P26"],
};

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

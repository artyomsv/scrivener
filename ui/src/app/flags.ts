import type { NavEntry, Page } from "./pages";

/** The name of a flag of GET /api/public-config, and the IDs of the pages that it turns on. */
export type Flags = Readonly<Record<string, readonly string[]>>;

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

/** The page of each entry of the navigation, without the pages that are off. */
export function navigationOf(
  pages: readonly Page[],
  features: readonly string[],
  flags: Flags = FLAGS,
): Page[] {
  const first = new Map<NavEntry, Page>();
  for (const page of pages) {
    if (page.nav !== undefined && !first.has(page.nav)) {
      first.set(page.nav, page);
    }
  }
  return [...first.values()].filter(({ pageId }) =>
    isOn(pageId, features, flags),
  );
}

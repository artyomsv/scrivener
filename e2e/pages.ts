// Each finished page and the spec file that looks at its accessibility (part 10, section 14.2).
// pages.test.ts is red for a page of ui without an entry here.

interface PageEntry {
  /** So a test cannot look at another page by mistake, for example after a new redirect. */
  path: RegExp;
  spec: string;
}

export const PAGES = {
  P01: {
    path: /^\/welcome$/,
    spec: "tests/start/startPageAxe.spec.ts",
  },
  P02: {
    path: /^\/setup$/,
    spec: "tests/setup/setupAxe.spec.ts",
  },
  P03: {
    path: /^\/unlock$/,
    spec: "tests/unlock/unlockAxe.spec.ts",
  },
  P05: {
    path: /^\/documents$/,
    spec: "tests/documents/documentsAxe.spec.ts",
  },
  P23: {
    path: /^\/settings\/keys$/,
    spec: "tests/settings/keysAxe.spec.ts",
  },
  P26: {
    path: /^\/settings\/export$/,
    spec: "tests/settings/exportAxe.spec.ts",
  },
  P27: {
    path: /^\/settings\/account$/,
    spec: "tests/settings/accountAxe.spec.ts",
  },
  P31: {
    path: /^\/privacy$/,
    spec: "tests/start/privacyAxe.spec.ts",
  },
  P32: {
    path: /^\/TEST-unknown$/,
    spec: "tests/start/pageNotFoundAxe.spec.ts",
  },
} satisfies Record<string, PageEntry>;

export type PageId = keyof typeof PAGES;

/** The pages with an own "case" in ui/src/app/PageContent.tsx. All others say that they are not ready. */
export function finishedPages(source: string): string[] {
  return [...source.matchAll(/\bcase\s+["'`](P\d+)["'`]/g)].map(
    ([, id]) => id ?? "",
  );
}

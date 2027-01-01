import { isPathOf } from "../session/returnPath";

/** The code of README, section 8: what a page needs before it shows its content. */
export type Needs = "A" | "L" | "S" | "V" | "CE" | "OP";

export type NavEntry =
  | "home"
  | "documents"
  | "search"
  | "years"
  | "analyst"
  | "questions"
  | "sources"
  | "activity"
  | "settings"
  | "admin";

/** Part 08, section 2.3. */
export interface RouteHandle {
  /** For example "P06". */
  pageId: string;
  /** The key of a fixed text, never content. */
  titleKey: string;
  needs: Needs;
  /** The entry of the navigation that is marked while the page is open. */
  nav?: NavEntry;
}

export interface Page extends RouteHandle {
  path: string;
}

/** Also for a wrong ID in a path, a missing role and a page that is off. */
export const NOT_FOUND: Page = {
  pageId: "P32",
  path: "*",
  titleKey: "page.not_found.title",
  needs: "A",
};

/** README, section 15, in the same order. The first page of a "nav" is the one that its entry opens. */
export const PAGES: readonly Page[] = [
  {
    pageId: "P01",
    path: "/welcome",
    titleKey: "page.welcome.title",
    needs: "A",
  },
  {
    pageId: "P02",
    path: "/setup",
    titleKey: "page.setup.title",
    needs: "L",
  },
  {
    pageId: "P03",
    path: "/unlock",
    titleKey: "page.unlock.title",
    needs: "S",
  },
  {
    pageId: "P04",
    path: "/",
    titleKey: "page.home.title",
    needs: "V",
    nav: "home",
  },
  {
    pageId: "P05",
    path: "/documents",
    titleKey: "page.documents.title",
    needs: "V",
    nav: "documents",
  },
  {
    pageId: "P06",
    path: "/documents/:documentId",
    titleKey: "page.document.title",
    needs: "V",
    nav: "documents",
  },
  {
    pageId: "P07",
    path: "/uploads/:uploadId/split",
    titleKey: "page.split.title",
    needs: "V",
    nav: "documents",
  },
  {
    pageId: "P08",
    path: "/search",
    titleKey: "page.search.title",
    needs: "V",
    nav: "search",
  },
  {
    pageId: "P09",
    path: "/years",
    titleKey: "page.years.title",
    needs: "V",
    nav: "years",
  },
  {
    pageId: "P10",
    path: "/years/:periodId",
    titleKey: "page.year.title",
    needs: "V",
    nav: "years",
  },
  {
    pageId: "P11",
    path: "/years/:periodId/checklist",
    titleKey: "page.checklist.title",
    needs: "V",
    nav: "years",
  },
  {
    pageId: "P12",
    path: "/years/:periodId/return",
    titleKey: "page.guide.title",
    needs: "V",
    nav: "years",
  },
  {
    pageId: "P13",
    path: "/years/:periodId/return/attachments",
    titleKey: "page.attachments.title",
    needs: "V",
    nav: "years",
  },
  {
    pageId: "P14",
    path: "/frozen/:frozenFilingId",
    titleKey: "page.frozen.title",
    needs: "V",
    nav: "years",
  },
  {
    pageId: "P15",
    path: "/years/compare",
    titleKey: "page.compare.title",
    needs: "V",
    nav: "years",
  },
  {
    pageId: "P16",
    path: "/analyst",
    titleKey: "page.analyst.title",
    needs: "V",
    nav: "analyst",
  },
  {
    pageId: "P17",
    path: "/analyst/:runId",
    titleKey: "page.answer.title",
    needs: "V",
    nav: "analyst",
  },
  {
    pageId: "P18",
    path: "/questions",
    titleKey: "page.questions.title",
    needs: "V",
    nav: "questions",
  },
  {
    pageId: "P19",
    path: "/sources",
    titleKey: "page.sources.title",
    needs: "L",
    nav: "sources",
  },
  {
    pageId: "P20",
    path: "/sources/:versionId",
    titleKey: "page.source.title",
    needs: "L",
    nav: "sources",
  },
  {
    pageId: "P21",
    path: "/activity",
    titleKey: "page.activity.title",
    needs: "L",
    nav: "activity",
  },
  {
    pageId: "P22",
    path: "/settings",
    titleKey: "page.general.title",
    needs: "L",
    nav: "settings",
  },
  {
    pageId: "P23",
    path: "/settings/keys",
    titleKey: "page.keys.title",
    needs: "S",
    nav: "settings",
  },
  {
    pageId: "P24",
    path: "/settings/sessions",
    titleKey: "page.sessions.title",
    needs: "L",
    nav: "settings",
  },
  {
    pageId: "P25",
    path: "/settings/ai",
    titleKey: "page.ai.title",
    needs: "L",
    nav: "settings",
  },
  {
    pageId: "P26",
    path: "/settings/export",
    titleKey: "page.export.title",
    needs: "V",
    nav: "settings",
  },
  {
    pageId: "P27",
    path: "/settings/account",
    titleKey: "page.account.title",
    needs: "L",
    nav: "settings",
  },
  {
    pageId: "P28",
    path: "/admin/corpus",
    titleKey: "page.corpus_sources.title",
    needs: "CE",
    nav: "admin",
  },
  {
    pageId: "P29",
    path: "/admin/corpus/:sourceId",
    titleKey: "page.corpus_source.title",
    needs: "CE",
    nav: "admin",
  },
  {
    pageId: "P30",
    path: "/admin/operations",
    titleKey: "page.operations.title",
    needs: "OP",
    nav: "admin",
  },
  {
    pageId: "P31",
    path: "/privacy",
    titleKey: "page.privacy.title",
    needs: "A",
  },
  NOT_FOUND,
];

/** The router also takes a coded letter, a "/" at the end and any text as an ID. Our paths have one form only. */
export function openPageOf(routeId: string | undefined, path: string): Page {
  const page = PAGES.find(({ pageId }) => pageId === routeId);
  if (page === undefined || page === NOT_FOUND) return NOT_FOUND;
  return isPathOf(page.path, path) ? page : NOT_FOUND;
}

export const HOME = "/";

const NEVER_A_RETURN = [HOME, "/setup", "/unlock"];

/** Where the user can go back to after the login or the unlock. Without a path it is the home page. */
export const RETURN_PATHS: readonly string[] = PAGES.filter(
  ({ needs, path }) => needs !== "A" && !NEVER_A_RETURN.includes(path),
).map(({ path }) => path);

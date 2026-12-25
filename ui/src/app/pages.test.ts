// @vitest-environment node
import { readFileSync } from "node:fs";
import path from "node:path";
import PO from "pofile";
import { matchRoutes } from "react-router";
import { describe, expect, it } from "vitest";
import { LANGUAGES } from "../i18n/language";
import { PAGES, RETURN_PATHS } from "./pages";

const ROOT = path.resolve(import.meta.dirname, "../../..");
const ID = "00000000-0000-4000-8000-000000000000";

/** ID, path and "Needs" of each row of README, section 15. */
function pagesOf(readme: string): string[][] {
  const part = readme.split("\n## 15. ")[1]?.split("\n## ")[0] ?? "";
  const rows = part.matchAll(
    /^\| (P\d\d) \| `([^`]+)` \| [^|]+ \| ([A-Z]+) \|/gm,
  );
  return [...rows].map((row) => row.slice(1));
}

it("the list has the pages of the README", () => {
  const readme = readFileSync(path.join(ROOT, "docs/spec/README.md"), "utf8");
  const wanted = pagesOf(readme);
  expect(wanted).toHaveLength(32);
  expect(PAGES.map((page) => [page.pageId, page.path, page.needs])).toEqual(
    wanted,
  );
});

it.each(LANGUAGES)("each page has its own title in %s", (language) => {
  const file = `../i18n/locales/${language}.po`;
  const po = readFileSync(path.join(import.meta.dirname, file), "utf8");
  const texts = new Map(
    PO.parse(po).items.map((item) => [item.msgid, item.msgstr.join("")]),
  );
  const titles = PAGES.map(({ titleKey }) => texts.get(titleKey) ?? "");
  expect(titles.filter((title) => title === "")).toEqual([]);
  expect(new Set(titles).size).toBe(PAGES.length);
});

describe("the router finds the page", () => {
  const routes = PAGES.map((page) => ({ id: page.pageId, path: page.path }));

  it.each(PAGES.filter(({ path: each }) => each !== "*"))(
    "$path is $pageId",
    ({ pageId, path: pattern }) => {
      const address = pattern.replaceAll(/:\w+/g, ID);
      expect(matchRoutes(routes, address)?.at(-1)?.route.id).toBe(pageId);
    },
  );

  it("P15 /years/compare wins over /years/:periodId, in each order", () => {
    for (const list of [routes, routes.toReversed()]) {
      const found = matchRoutes(list, "/years/compare");
      expect(found?.at(-1)?.route.id).toBe("P15");
    }
  });
});

it("the user never goes back to a page of the login, the set-up or the unlock", () => {
  expect(RETURN_PATHS).toHaveLength(26);
  for (const each of ["/", "*", "/welcome", "/setup", "/unlock", "/privacy"]) {
    expect(RETURN_PATHS).not.toContain(each);
  }
});

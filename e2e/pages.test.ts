import { readFileSync } from "node:fs";
import path from "node:path";
import { expect, it } from "vitest";
import { finishedPages, PAGES } from "./pages.ts";

const SOURCE = readFileSync(
  path.join(import.meta.dirname, "../ui/src/app/PageContent.tsx"),
  "utf8",
);

it("has an entry for each finished page, and no other one", () => {
  expect(Object.keys(PAGES).sort()).toEqual(finishedPages(SOURCE).sort());
});

it("finds a planted page", () => {
  const planted = SOURCE.replace(
    "default:",
    'case "P99":\n      return <TestPage />;\n    default:',
  );
  expect(finishedPages(planted)).toEqual([...finishedPages(SOURCE), "P99"]);
});

it.each(Object.entries(PAGES))(
  "the spec file of %s looks at the page",
  (id, { spec }) => {
    const text = readFileSync(path.join(import.meta.dirname, spec), "utf8");
    expect(text).toContain(`pageFaults(page, "${id}")`);
  },
);

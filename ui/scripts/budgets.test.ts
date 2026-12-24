// @vitest-environment node
import { randomBytes } from "node:crypto";
import { describe, expect, it } from "vitest";
import { budgets, fileProblems } from "./budgets.ts";
import type { Files } from "./files.ts";

const APP = "assets/index-AAAAAAAA.js";
const SHARED = "assets/shared-BBBBBBBB.js";
const LAZY = "assets/lazy-CCCCCCCC.js";
const SETUP = "assets/setup-DDDDDDDD.js";
const STYLE = "assets/index-EEEEEEEE.css";
const GERMAN = "assets/de-FFFFFFFF.js";

/** Random bytes, so they do not get smaller. */
const large = (bytes: number) => randomBytes(bytes);

function files(changes: Record<string, string | Buffer | null> = {}): Files {
  const all: Record<string, string | Buffer | null> = {
    "index.html": `<script src="/theme.js"></script><script type="module" crossorigin src="/${APP}"></script>`,
    "theme.js": "TEST",
    "licences/archivo.txt": "TEST",
    [APP]: `import{a as b}from"./shared-BBBBBBBB.js";import("./lazy-CCCCCCCC.js")`,
    [SHARED]: "TEST",
    [LAZY]: "TEST",
    [SETUP]: "TEST",
    [STYLE]: "TEST",
    "assets/en-_-GGGGGG.js": "TEST",
    [GERMAN]: "TEST",
    "assets/archivo-latin-HHHHHHHH.woff2": "TEST",
    ...changes,
  };
  return new Map(
    Object.entries(all).flatMap(([name, content]) =>
      content === null ? [] : [[name, Buffer.from(content)] as const],
    ),
  );
}

/** The names in the problems. A problem of another kind stays as it is. */
function overBudget(changes: Record<string, Buffer>): string[] {
  return fileProblems(files(changes)).map((problem) =>
    problem.replace(/: \d+ bytes compressed, max \d+$/, ""),
  );
}

describe("T-PER-07 the budgets of the production build", () => {
  it("accept a good build", () => {
    expect(fileProblems(files())).toEqual([]);
  });

  it.each([
    [LAZY, 59_000, 61_000],
    [SETUP, 79_000, 81_000],
    [GERMAN, 59_000, 61_000],
  ])("find %s over its budget", (file, small, tooLarge) => {
    expect(fileProblems(files({ [file]: large(small) }))).toEqual([]);
    expect(overBudget({ [file]: large(tooLarge) })).toEqual([file]);
  });

  it.each([
    ["theme.js", "start with one language"],
    [SHARED, "start with one language"],
    [STYLE, "all CSS"],
  ])("find too much in %s", (file, name) => {
    expect(overBudget({ [file]: large(201_000) })).toEqual([name]);
  });

  it("count the larger language as a part of the start", () => {
    const [before] = budgets(files());
    const [after] = budgets(files({ [GERMAN]: large(50_000) }));
    expect((after?.bytes ?? 0) - (before?.bytes ?? 0)).toBeGreaterThan(49_000);
  });

  it("add the sizes of all CSS files", () => {
    const planted = {
      [STYLE]: large(21_000),
      "assets/lazy-IIIIIIII.css": large(21_000),
    };
    expect(overBudget(planted)).toEqual(["all CSS"]);
  });
});

const FAULTS: [changes: Record<string, string | null>, problem: string][] = [
  [{ "assets/index.js": "TEST" }, "assets/index.js has no hash in its name"],
  [
    { "assets/lazy-CCCCCCCC.js.map": "{}" },
    "assets/lazy-CCCCCCCC.js.map: a source map",
  ],
  [
    { ".vite/manifest.json": "{}" },
    ".vite/manifest.json has no hash in its name",
  ],
  [{ [LAZY]: "//# sourceMappingURL=TEST" }, `${LAZY}: a source map`],
  [{ [SHARED]: null }, `${SHARED} is missing`],
  [{ [GERMAN]: null }, "the texts in de have no own chunk"],
  [{ "index.html": "<p></p>" }, "index.html loads no script"],
];

it.each(FAULTS)("finds the planted fault %j", (changes, problem) => {
  expect(fileProblems(files(changes))).toContain(problem);
});

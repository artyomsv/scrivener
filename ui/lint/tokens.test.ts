// @vitest-environment node
import { readFileSync } from "node:fs";
import path from "node:path";
import { describe, expect, it } from "vitest";
import { namesOfReadme, tokenProblems } from "./tokens.ts";

const ROOT = path.resolve(import.meta.dirname, "../..");

function read(file: string): string {
  return readFileSync(path.join(ROOT, file), "utf8");
}

const css = read("ui/src/design/tokens.css");
const names = namesOfReadme(read("docs/spec/README.md"));

it("ui has the tokens of the brand, byte by byte", () => {
  // Change design/brand/tokens.css first, then copy it.
  expect(css === read("design/brand/tokens.css")).toBe(true);
});

describe("each token of README 15 is there in both themes", () => {
  it("in the real file", () => {
    expect(tokenProblems(css, names)).toEqual([]);
  });

  it("reads single names, rows of names and the soft colours", () => {
    expect(names).toEqual(
      expect.arrayContaining([
        "--color-bg",
        "--color-open",
        "--color-info-soft",
        "--color-danger-soft",
        "--color-unclear",
        "--space-12",
        "--shadow-2",
        "--text-2xl",
        "--z-toast",
      ]),
    );
    expect(names).not.toContain("--color-focus-soft");
    expect(names).not.toContain("--space-13");
  });

  it.each([
    [
      "a colour that no theme has",
      css.replaceAll("--color-info:", "--color-TEST:"),
      ["light: --color-info is missing", "dark: --color-info is missing"],
    ],
    [
      "a colour that only light has",
      css.replace(
        /(\n\[data-theme="dark"\][^}]*?)--color-info:/,
        "$1--color-TEST:",
      ),
      ["dark: --color-info is missing"],
    ],
    [
      "another value for a dark system",
      css.replace("--color-info: #ADC6FF", "--color-info: #000000"),
      ["--color-info differs between data-theme and a dark system"],
    ],
    [
      "a size that is gone",
      css.replace("--space-12:", "--space-TEST:"),
      ["light: --space-12 is missing"],
    ],
  ])("finds %s", (_, planted, problems) => {
    expect(tokenProblems(planted, names)).toEqual(
      expect.arrayContaining(problems),
    );
  });
});

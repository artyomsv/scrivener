// @vitest-environment node
import { globSync, readFileSync } from "node:fs";
import path from "node:path";
import { describe, expect, it } from "vitest";
import { PAIRS } from "../src/design/pairs.ts";
import { readTokens, tokenNames } from "./tokens.ts";
import { codeProblems, cssProblems } from "./tokenUse.ts";

const SOURCE = path.resolve(import.meta.dirname, "../src");
const TOKEN_FILE = "design/tokens.css";

function read(file: string): string {
  return readFileSync(path.join(SOURCE, file), "utf8");
}

const tokens = tokenNames(readTokens(read(TOKEN_FILE)));
const pairs = new Set(PAIRS.map(({ on, ground }) => `${on} on ${ground}`));
const files = globSync("**/*.{css,ts,tsx}", { cwd: SOURCE })
  .map((file) => file.replaceAll("\\", "/"))
  .filter((file) => file !== TOKEN_FILE && !file.includes(".test."));

it("no file has a colour value or an unknown token", () => {
  expect(files).toEqual(
    expect.arrayContaining([
      "design/base.css",
      "design/primitives/Button.module.css",
      "design/primitives/Button.tsx",
    ]),
  );
  const found = files.flatMap((file) => {
    const content = read(file);
    const problems = file.endsWith(".css")
      ? cssProblems(content, { tokens, pairs })
      : codeProblems(content, tokens);
    return problems.map((problem) => `${file}: ${problem}`);
  });
  expect(found).toEqual([]);
});

describe("in a CSS file", () => {
  it.each([
    ["color: #fff", "#fff is a colour value"],
    ["border: 1px solid #0038FF80", "#0038FF80 is a colour value"],
    ["background: rgb(0 0 0 / 0.5)", "rgb( is a colour value"],
    ["color: OKLCH(0.5 0 0)", "OKLCH( is a colour value"],
    ["outline: 3px solid Red", "Red is a colour value"],
    ["color: var(--color-ink, black)", "black is a colour value"],
    ["color: var(--color-TEST)", "--color-TEST is no token"],
    ["--color-ink: var(--color-bg)", "--color-ink is a new name"],
    ["--trigger-width: 1rem", "--trigger-width is a new name"],
    [
      "--visual-viewport-height: 1rem",
      "--visual-viewport-height is a new name",
    ],
    [
      "background: var(--color-sunken); color: var(--color-accent)",
      "--color-accent on --color-sunken is not in design/pairs.ts",
    ],
  ])("finds: %s", (planted, problem) => {
    const css = `@media print { .a { ${planted} } }`;
    const problems = cssProblems(css, { tokens, pairs });
    expect(problems).toHaveLength(1);
    expect(problems[0]).toContain(`@media print .a: ${problem}`);
  });

  it.each([
    "color: var(--color-ink); background: var(--color-surface)",
    "color: currentColor; background: transparent",
    "border-color: CanvasText",
    "--ground: var(--color-surface)",
    "min-width: var(--trigger-width)",
    "height: var(--visual-viewport-height)",
    'background: url("./red.svg")',
    "animation: wheat-field 1s",
    "margin: 0 /* red */",
  ])("permits: %s", (css) => {
    expect(cssProblems(`.a { ${css} }`, { tokens, pairs })).toEqual([]);
  });

  it("refuses a file that it cannot read", () => {
    expect(() => cssProblems(".a { top: 0", { tokens, pairs })).toThrow("{");
    expect(() => cssProblems("top: 0 }", { tokens, pairs })).toThrow("}");
  });
});

describe("in a component file", () => {
  it.each([
    ['<path fill="#E4570F" />', "#E4570F is a colour value"],
    ["<p style={{ color: 'rgb(0 0 0)' }} />", "rgb( is a colour value"],
    ['<path stroke="black" />', "black is a colour value"],
    ['<p style={{ backgroundColor: "white" }} />', "white is a colour value"],
    ['<path fill={on ? "none" : "red"} />', "red is a colour value"],
    ['<p style={{ color: on ? "teal" : x }} />', "teal is a colour value"],
    ['<p style={{ top: "var(--TEST)" }} />', "--TEST is no token"],
  ])("finds: %s", (planted, problem) => {
    expect(codeProblems(planted, tokens)).toEqual([problem]);
  });

  it.each([
    '<path fill="none" stroke="currentColor" />',
    "// Part of artyomsv/scrivener#157",
    'const text = "It is black.";',
    '<path fill="none" className="red" />',
    '<p style={{ top: "var(--space-1)" }} />',
  ])("permits: %s", (code) => {
    expect(codeProblems(code, tokens)).toEqual([]);
  });
});

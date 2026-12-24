// @vitest-environment node
import { readFileSync } from "node:fs";
import path from "node:path";
import { describe, expect, it } from "vitest";
import { PAIRS } from "../src/design/pairs.ts";
import { contrast, lowPairs } from "./contrast.ts";
import { readTokens } from "./tokens.ts";

const { light, dark } = readTokens(
  readFileSync(
    path.resolve(import.meta.dirname, "../src/design/tokens.css"),
    "utf8",
  ),
);

describe("T-A11-04 each pair of colours has enough contrast", () => {
  it("in light", () => {
    expect(lowPairs(PAIRS, light)).toEqual([]);
  });

  it("in dark", () => {
    expect(lowPairs(PAIRS, dark)).toEqual([]);
  });

  it("the list has the main pairs once", () => {
    const names = PAIRS.map(({ on, ground }) => `${on} on ${ground}`);
    expect(new Set(names).size).toBe(names.length);
    expect(names).toEqual(
      expect.arrayContaining([
        "--color-ink on --color-bg",
        "--color-on-primary on --color-primary",
        "--color-focus on --color-surface",
        "--color-line-strong on --color-surface",
      ]),
    );
  });

  it("finds a pair with low contrast", () => {
    const planted = {
      on: "--color-accent",
      ground: "--color-sunken",
      limit: 3,
    } as const;
    expect(lowPairs([...PAIRS, planted], light)).toEqual([
      "--color-accent on --color-sunken: 2.62 and not 3",
    ]);
    expect(lowPairs([planted], dark)).toEqual([]);
    const pale = new Map([...light, ["--color-ink-muted", "#97C1D3"]]);
    expect(lowPairs(PAIRS, pale)).toContain(
      "--color-ink-muted on --color-surface: 1.93 and not 4.5",
    );
  });

  it("refuses a name that is no colour", () => {
    const planted = {
      on: "--color-TEST",
      ground: "--color-bg",
      limit: 3,
    } as const;
    expect(() => lowPairs([planted], light)).toThrow("--color-TEST");
  });
});

describe("contrast", () => {
  it.each([
    ["#000000", "#FFFFFF", 21],
    ["#FFFFFF", "#000000", 21],
    ["#777777", "#777777", 1],
    ["#777777", "#FFFFFF", 4.48],
    ["#0000ff", "#FFFFFF", 8.59],
  ])("of %s and %s is %d", (one, other, ratio) => {
    expect(contrast(one, other)).toBeCloseTo(ratio, 2);
  });

  it("refuses another form of a colour", () => {
    expect(() => contrast("#FFF", "#000000")).toThrow("#FFF");
  });
});

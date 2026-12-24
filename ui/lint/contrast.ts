import type { Pair } from "../src/design/pairs.ts";
import type { Tokens } from "./tokens.ts";

/** WCAG 2.1, relative luminance of a colour like "#0A45A8". */
function luminance(colour: string): number {
  if (!/^#[\da-f]{6}$/i.test(colour)) {
    throw new Error(`"${colour}" is no colour like #0A45A8`);
  }
  const [red = 0, green = 0, blue = 0] = [1, 3, 5].map((start) => {
    const part = Number.parseInt(colour.slice(start, start + 2), 16) / 255;
    return part <= 0.04045 ? part / 12.92 : ((part + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
}

/** WCAG 2.1, contrast of two colours: from 1 to 21. */
export function contrast(one: string, other: string): number {
  const [dark = 0, bright = 0] = [luminance(one), luminance(other)].sort(
    (a, b) => a - b,
  );
  return (bright + 0.05) / (dark + 0.05);
}

/** T-A11-04: the pairs of one theme that are under their limit. */
export function lowPairs(pairs: readonly Pair[], theme: Tokens): string[] {
  function colourOf(name: string): string {
    const value = theme.get(name);
    if (value === undefined) throw new Error(`${name} is no colour token`);
    return value;
  }
  return pairs.flatMap(({ on, ground, limit }) => {
    const found = contrast(colourOf(on), colourOf(ground));
    return found >= limit
      ? []
      : [`${on} on ${ground}: ${found.toFixed(2)} and not ${String(limit)}`];
  });
}

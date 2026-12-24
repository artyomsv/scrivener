import { COLOUR_NAMES } from "./colourNames.ts";
import { cssRules } from "./cssRules.ts";

// Part 08, section 15.3: colours only from tokens.css, and only names that exist.

/** Names of ours that are no token: a part of the page sets them for its content. */
const OWN_NAMES = ["--ground"];

/**
 * React Aria sets them, and a CSS file only reads them: the width of the field above a list, and the
 * height above the keyboard of a phone.
 */
const LIBRARY_NAMES = ["--trigger-width", "--visual-viewport-height"];

const COLOUR_VALUE =
  /(?<![\w&/-])(?:#(?:[\da-f]{8}|[\da-f]{6}|[\da-f]{3,4})(?![\w-])|(?:rgba?|hsla?|hwb|lab|lch|oklab|oklch|color|color-mix|light-dark)\()/gi;
const USED_NAME = /\bvar\(\s*(--[\w-]+)/g;

export interface Allowed {
  tokens: ReadonlySet<string>;
  /** "text on ground" for each pair of src/design/pairs.ts. */
  pairs: ReadonlySet<string>;
}

function unknownNames(text: string, tokens: ReadonlySet<string>): string[] {
  return [...text.matchAll(USED_NAME)]
    .map((match) => match[1] ?? "")
    .filter(
      (name) =>
        !tokens.has(name) &&
        !OWN_NAMES.includes(name) &&
        !LIBRARY_NAMES.includes(name),
    )
    .map((name) => `${name} is no token`);
}

function coloursOf(value: string): string[] {
  const words = value.replaceAll(/"[^"]*"|'[^']*'|url\([^)]*\)/g, " ");
  const names = words.match(/(?<![\w-])[a-z]+(?![\w-])/gi) ?? [];
  return [
    ...(words.match(COLOUR_VALUE) ?? []),
    ...names.filter((name) => COLOUR_NAMES.has(name.toLowerCase())),
  ].map((colour) => `${colour} is a colour value`);
}

/** The one token of a value like "var(--color-ink)". */
function onlyToken(value: string | undefined): string | undefined {
  return /^var\((--[\w-]+)\)$/.exec(value ?? "")?.[1];
}

/** What a CSS file outside tokens.css does wrong. */
export function cssProblems(css: string, allowed: Allowed): string[] {
  return cssRules(css).flatMap(({ place, declarations }) => {
    const value = (...names: string[]) =>
      onlyToken(
        declarations.findLast(({ name }) => names.includes(name))?.value,
      );
    const text = value("color");
    const ground = value("background", "background-color");
    const pair = `${text ?? ""} on ${ground ?? ""}`;
    const isKnown =
      text === undefined || ground === undefined || allowed.pairs.has(pair);
    return [
      ...declarations.flatMap(({ name, value: each }) => [
        ...coloursOf(each),
        ...unknownNames(each, allowed.tokens),
        ...(name.startsWith("--") && !OWN_NAMES.includes(name)
          ? [`${name} is a new name, only tokens.css has names`]
          : []),
      ]),
      ...(isKnown ? [] : [`${pair} is not in design/pairs.ts`]),
    ].map((problem) => `${place.join(" ")}: ${problem}`);
  });
}

/** The same for a .ts or .tsx file, where a colour is in a text or an attribute. */
export function codeProblems(
  code: string,
  tokens: ReadonlySet<string>,
): string[] {
  // The value of an attribute or of a style: "{...}", a text, or the rest up to a comma.
  const values = code.matchAll(
    /\b(?:fill|stroke|background|\w*color)["']?\s*[=:]\s*(\{[^{}]*\}|(["'`])(?:(?!\2).)*\2|[^,;{}\n]*)/gi,
  );
  return [
    ...[...code.matchAll(/(["'`])(?:(?!\1).)*\1/g)].flatMap(
      ([text]) => text.match(COLOUR_VALUE) ?? [],
    ),
    ...[...values]
      .flatMap(([, value = ""]) => [...value.matchAll(/["'`]([a-z]+)["'`]/gi)])
      .map((match) => match[1] ?? "")
      .filter((name) => COLOUR_NAMES.has(name.toLowerCase())),
  ]
    .map((colour) => `${colour} is a colour value`)
    .concat(unknownNames(code, tokens));
}

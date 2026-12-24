import { cssRules } from "./cssRules.ts";

export type Tokens = ReadonlyMap<string, string>;

export interface TokenSet {
  /** The names with a value for each theme: colours, patterns and shadows. */
  light: Tokens;
  /** With data-theme="dark". */
  dark: Tokens;
  /** With a dark system and without data-theme. */
  systemDark: Tokens;
  /** The names with one value for both themes: sizes, type and motion. */
  common: Tokens;
}

const PLACES = {
  common: ":root",
  light: ':root, [data-theme="light"]',
  dark: '[data-theme="dark"]',
  systemDark:
    '@media (prefers-color-scheme: dark) > :root:not([data-theme="light"])',
};

/** Reads tokens.css. */
export function readTokens(css: string): TokenSet {
  const rules = cssRules(css);
  function at(place: string): Tokens {
    const rule = rules.find((each) => each.place.join(" > ") === place);
    if (rule === undefined) throw new Error(`No rule for ${place}`);
    return new Map(
      rule.declarations
        .filter(({ name }) => name.startsWith("--"))
        .map(({ name, value }) => [name, value]),
    );
  }
  return {
    common: at(PLACES.common),
    light: at(PLACES.light),
    dark: at(PLACES.dark),
    systemDark: at(PLACES.systemDark),
  };
}

export function tokenNames(set: TokenSet): ReadonlySet<string> {
  return new Set([...set.common.keys(), ...set.light.keys()]);
}

/** The names that README, section 15, asks for. */
export function namesOfReadme(readme: string): string[] {
  const part = readme.split(
    "\nToken names that the brand book must deliver",
  )[1];
  const lines = part?.split(/\n(?:#|---)/)[0] ?? "";
  // "`--space-1` to `--space-12`"
  const rows = [...lines.matchAll(/`(--[a-z-]+)1` to `--[a-z-]+?(\d+)`/g)];
  // "`--color-info`, ... `--color-danger` (each of the last four also with `-soft`)"
  const soft = /((?:`--[\w-]+`, ){3}`--[\w-]+`) \(each of the last four/.exec(
    lines,
  );
  const names = [
    ...[...lines.matchAll(/`(--[\w-]+)`/g)].map((match) => match[1] ?? ""),
    ...rows.flatMap(([, start = "", last = ""]) =>
      Array.from(
        { length: Number(last) },
        (_, index) => `${start}${String(index + 1)}`,
      ),
    ),
    ...[...(soft?.[1] ?? "").matchAll(/--[\w-]+/g)].map(
      ([name]) => `${name}-soft`,
    ),
  ];
  return [...new Set(names)];
}

/** Each name exists in both themes, with a value. */
export function tokenProblems(css: string, names: readonly string[]): string[] {
  const { common, light, dark, systemDark } = readTokens(css);
  const problems = names
    .filter((name) => !common.has(name))
    .flatMap((name) => [
      ...(light.has(name) ? [] : [`light: ${name} is missing`]),
      ...(dark.has(name) ? [] : [`dark: ${name} is missing`]),
    ]);
  for (const name of new Set([...light.keys(), ...dark.keys()])) {
    if (light.has(name) !== dark.has(name)) {
      problems.push(`${name} is only in one theme`);
    }
    if (dark.get(name) !== systemDark.get(name)) {
      problems.push(`${name} differs between data-theme and a dark system`);
    }
  }
  return [...new Set(problems)];
}

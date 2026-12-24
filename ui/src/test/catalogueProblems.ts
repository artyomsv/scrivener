import PO from "pofile";

const KEY = /^[a-z][a-z0-9_-]*(\.[a-z0-9_-]+)+$/;

// architecture.md 4.2, README 2 and the brand book, section 10.
const FORBIDDEN_PROMISES = [
  /zero[\s-]*knowledge/i,
  /end[\s-]*to[\s-]*end[\s-]*(encrypt|verschl)/i,
  /ende[\s-]*zu[\s-]*ende/i,
  /\bcertified\b/i,
  /zertifiziert/i,
  /\bFINMA\b/i,
  /\b(nobody|no[\s-]one)\b[^.]*\b(see|read)\b[^.]*\bdata\b/i,
  /\bniemand\b[^.]*\bDaten\b[^.]*\b(sehen|lesen)\b/i,
];

/** Key and text of each entry, in the order of the file. */
function entriesOf(po: string): [key: string, text: string][] {
  return PO.parse(po).items.map((item) => [item.msgid, item.msgstr.join("")]);
}

/** T-ARC-24: both files have the same keys, and each key has one text. */
export function catalogueProblems(en: string, de: string): string[] {
  const files = { en: entriesOf(en), de: entriesOf(de) };
  const keys = new Set([...files.en, ...files.de].map(([key]) => key));
  const problems = [...keys]
    .filter((key) => !KEY.test(key))
    .map((key) => `${key} is no good key`);
  for (const [language, entries] of Object.entries(files)) {
    for (const key of keys) {
      const texts = entries.filter(([found]) => found === key);
      if (texts.length > 1) problems.push(`${language}: ${key} is there twice`);
      if (texts.every(([, text]) => text.trim() === "")) {
        problems.push(`${language}: ${key} has no text`);
      }
    }
  }
  for (const [key, text] of files.de) {
    if (text.includes("ß")) problems.push(`de: ${key} has "ß"`);
  }
  return problems;
}

/** The rows of a table that begin with a code, or with an HTTP status and a code. */
const CODE_ROW = /^\|(?: [\d or]+ \|)? `([a-z_]+)` \|/gm;

/** The keys of all codes in README 11.2, 10.3 and 11.1, and "network", which the browser sets. */
export function codeKeys(readme: string): string[] {
  function codes(prefix: string, start: string, code: RegExp): string[] {
    const part = readme.split(start)[1]?.split(/\n(?:#|---)/)[0] ?? "";
    const found = [...part.matchAll(code)].map((match) => match[1] ?? "");
    if (found.length === 0) throw new Error(`No codes after "${start}"`);
    return found.map((each) => `${prefix}.${each}`);
  }
  const fieldCodes = /Field codes:.*/.exec(readme)?.[0] ?? "";
  const fields = [...fieldCodes.matchAll(/`([a-z_]+)`/g)];
  if (fields.length === 0) throw new Error("No field codes");
  return [
    "error.network",
    ...codes("error", "\n### 11.2 ", CODE_ROW),
    ...codes("failure", "\n### 10.3 ", CODE_ROW),
    ...fields.map((match) => `field_error.${match[1] ?? ""}`),
  ];
}

/** T-ARC-24: each code has a text in both languages, and no text is for a code that is gone. */
export function codeProblems(readme: string, en: string, de: string): string[] {
  const keys = codeKeys(readme);
  return Object.entries({ en, de }).flatMap(([language, po]) => {
    const written = entriesOf(po)
      .filter(([, text]) => text.trim() !== "")
      .map(([key]) => key);
    return [
      ...keys
        .filter((key) => !written.includes(key))
        .map((key) => `${language}: ${key} has no text`),
      ...written
        .filter((key) => /^(error|failure|field_error)\./.test(key))
        .filter((key) => !keys.includes(key))
        .map((key) => `${language}: ${key} is no code of the README`),
    ];
  });
}

/** T-ARC-26: the promises that we never make. */
export function promiseProblems(name: string, text: string): string[] {
  // A long text in a .po file goes over several lines, each in its own quotes.
  const joined = text.replaceAll(/"\r?\n"/g, "");
  return FORBIDDEN_PROMISES.flatMap((promise) => {
    const found = promise.exec(joined);
    return found === null ? [] : [`${name} says: ${found[0]}`];
  });
}

/** Keys in calls like text("app.name") that no file has. */
export function unknownKeys(code: string, en: string): string[] {
  const known = new Set(entriesOf(en).map(([key]) => key));
  return [...code.matchAll(/\btext\(\s*"([^"]+)"/g)]
    .map((call) => call[1] ?? "")
    .filter((key) => !known.has(key));
}

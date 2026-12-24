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

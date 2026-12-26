import { globSync, readFileSync } from "node:fs";
import path from "node:path";
import type { Language } from "../i18n/language";

const SOURCE = path.resolve(import.meta.dirname, "..");

/** The texts of one language as one file. */
export function allTexts(language: Language): string {
  const files = globSync(
    [`i18n/locales/${language}.po`, `i18n/locales/${language}/*.po`],
    { cwd: SOURCE },
  );
  return files
    .map((file) => readFileSync(path.join(SOURCE, file), "utf8"))
    .map((content, index) =>
      // Only the first file keeps the entry about the file itself.
      index === 0 ? content : content.slice(content.indexOf("\n\n") + 2),
    )
    .join("\n");
}

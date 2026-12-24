// The core does not know the pack (README, section 3, rule 3).
const WORD = /(?<!syn)tax|z(?:ue?|ü)rich|steuer|ech[-_]?0/i;

/** Each line of a file outside packs/ that holds a word of a tax pack. The path is from src. */
export function coreWords(path: string, content: string): string[] {
  const file = path.replaceAll("\\", "/");
  if (file.startsWith("packs/")) return [];
  // The texts for people may use the word, their keys may not (part 08, section 2.2).
  const code = file.endsWith(".po")
    ? content.replaceAll(/^(msgstr )?".*"$/gm, "")
    : content;
  return [file, ...code.split("\n")].flatMap((line, number) =>
    WORD.test(line) ? [`${file}:${String(number)}`] : [],
  );
}

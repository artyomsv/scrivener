import { gzipSync } from "node:zlib";
import { LANGUAGES } from "../src/i18n/language.ts";
import type { Files } from "./files.ts";

export interface Budget {
  name: string;
  /** Compressed with the level of web/nginx.conf. */
  bytes: number;
  /** Part 08, section 20. The budget of the fonts is in designRules.ts. */
  max: number;
}

const START = 200_000;
const OTHER = 60_000;
const SETUP = 80_000;
const CSS = 40_000;

/** Only names with a hash are kept in a browser, so only these can be in assets/. */
const HASHED = /^assets\/([^/]+)-[\w-]{8}\.[a-z0-9]+$/;

const WITHOUT_HASH = /^(index\.html|theme\.js|licences\/[a-z0-9-]+\.txt)$/;

/** import {a} from "./b.js" and import "./b.js", but not import("./b.js"). */
const STATIC_IMPORT = /\b(?:import|from)\s*["']\.\/([^"']+)["']/g;

const compressed = (content: Buffer) => gzipSync(content, { level: 6 }).length;

const chunkName = (file: string) => HASHED.exec(file)?.[1] ?? file;

function scriptsOf(files: Files): string[] {
  const html = files.get("index.html")?.toString() ?? "";
  return [...html.matchAll(/<script\b[^>]*\bsrc="\/([^"]+)"/g)].flatMap(
    ([, file]) => file ?? [],
  );
}

/** All scripts that the browser loads before it shows the first page, without the texts. */
function startOf(files: Files): Set<string> {
  const start = new Set(scriptsOf(files));
  // A set also gives the entries that come while the loop runs.
  for (const file of start) {
    const code = files.get(file)?.toString() ?? "";
    for (const [, name] of code.matchAll(STATIC_IMPORT)) {
      start.add(`assets/${name ?? ""}`);
    }
  }
  return start;
}

/** Each part of the build with its size. */
export function budgets(files: Files): Budget[] {
  const sizes = new Map(
    [...files]
      .filter(([file]) => /\.(js|css)$/.test(file))
      .map(([file, content]) => [file, compressed(content)]),
  );
  const sum = (names: Iterable<string>) =>
    [...names].reduce((total, name) => total + (sizes.get(name) ?? 0), 0);
  const all = [...sizes.keys()];
  const start = startOf(files);
  const texts = all.filter((file) =>
    LANGUAGES.some((language) => language === chunkName(file)),
  );
  return [
    {
      name: "start with one language",
      bytes: sum(start) + Math.max(0, ...texts.map((file) => sum([file]))),
      max: START,
    },
    ...all
      .filter((file) => file.endsWith(".js") && !start.has(file))
      .map((file) => ({
        name: file,
        bytes: sum([file]),
        max: chunkName(file) === "setup" ? SETUP : OTHER,
      })),
    {
      name: "all CSS",
      bytes: sum(all.filter((file) => file.endsWith(".css"))),
      max: CSS,
    },
  ];
}

/** What is wrong with the files of the production build. */
export function fileProblems(files: Files): string[] {
  const names = [...files.keys()];
  const missing = [...startOf(files)].filter((file) => !files.has(file));
  return [
    ...(scriptsOf(files).length > 0 ? [] : ["index.html loads no script"]),
    // Without them the size of the start would be wrong.
    ...missing.map((file) => `${file} is missing`),
    ...LANGUAGES.filter(
      (language) => !names.some((file) => chunkName(file) === language),
    ).map((language) => `the texts in ${language} have no own chunk`),
    ...names
      .filter((file) => !HASHED.test(file) && !WITHOUT_HASH.test(file))
      .map((file) => `${file} has no hash in its name`),
    ...[...files]
      .filter(
        ([file, content]) =>
          file.endsWith(".map") ||
          (/\.(js|css)$/.test(file) && content.includes("sourceMappingURL=")),
      )
      .map(([file]) => `${file}: a source map`),
    ...budgets(files)
      .filter(({ bytes, max }) => bytes > max)
      .map(
        ({ name, bytes, max }) =>
          `${name}: ${String(bytes)} bytes compressed, max ${String(max)}`,
      ),
  ];
}

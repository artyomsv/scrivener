import type { Plugin } from "vite";

// Which files a built file asks the browser to load early, before the code needs them, and how.

/** index.html names the start file, so it runs before every other file. Its name comes from index.html. */
const START_FILE = /^assets\/index-[\w-]+\.js$/;

/** For Vite: the files to load early for a part that loads later. */
export function withoutStartFile(files: string[]): string[] {
  return files.filter((file) => !START_FILE.test(file));
}

/** The list that Vite writes at the start of a built file. Empty: the file has none. */
export function preloadedFiles(code: string): string[] {
  const list = /\bm\.f=(\[[^\]]*\])/.exec(code)?.[1];
  return list === undefined ? [] : (JSON.parse(list) as string[]);
}

/** The part of Vite that a built file calls before an import() of a part with more files. */
const HELPER = "\0vite/preload-helper.js";

const ONE_FILE = /return preloadOnce\(seen, dep\.href, \(\) => \{/;

const LINK =
  /link\.rel = isCss \? "stylesheet" : scriptRel;\s*if \(!isCss\) link\.as = "script";/;

/**
 * Vite loads the programs of such a part early with <link rel="modulepreload">, and imports them only when
 * its styles are there. WebKit looks once, about 3 seconds after the load of the page, and complains about
 * each link that nobody has used yet. An import() loads all files at the same time too, and needs no use.
 */
export function withImports(code: string): string {
  if (!ONE_FILE.test(code) || !LINK.test(code)) {
    throw new Error(
      "The early load of Vite is new: compare it with scripts/preloads.ts",
    );
  }
  return code
    .replace(
      ONE_FILE,
      // The import() of the part itself meets the same fault and tells it.
      (start) =>
        `${start} if (!isCss) { import(/* @vite-ignore */ dep.href).catch(() => {}); return; }`,
    )
    .replace(LINK, 'link.rel = "stylesheet";');
}

export function importEarly(): Plugin {
  return {
    name: "docvault-import-early",
    transform(code, id) {
      return id === HELPER ? { code: withImports(code), map: null } : null;
    },
  };
}

/** True: the built file can still ask for a program with a link. Only the helper of Vite asks this. */
export function loadsWithLink(code: string): boolean {
  return /\.supports\(\s*["'`]modulepreload["'`]\s*\)/.test(code);
}

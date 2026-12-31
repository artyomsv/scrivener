// Which files a built file asks the browser to load early, before the code needs them.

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

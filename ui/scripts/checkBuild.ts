// Checks the production build in dist/. Exit code 1: a check is red.
//
//   node scripts/checkBuild.ts   index.html has no inline code, no file asks for the start file again
//                                or for a program with a link, and the app starts in each language while Node refuses to make code
//                                from text, as the CSP does
import { spawnSync } from "node:child_process";
import { readdirSync, readFileSync } from "node:fs";
import path from "node:path";
import { pathToFileURL } from "node:url";
import { JSDOM } from "jsdom";
import { inlineCode } from "./inlineCode.ts";
import { loadsWithLink, preloadedFiles } from "./preloads.ts";

const DIST = path.resolve(import.meta.dirname, "../dist");
const NO_CODE_FROM_TEXT = "--disallow-code-generation-from-strings";
const LANGUAGES = ["en", "de"];

function fail(problem: string): never {
  console.error(`RED  build: ${problem}`);
  process.exit(1);
}

function refusesCodeFromText(): boolean {
  try {
    // eval with other names is the planted fault: it must not run.
    (0, eval)("1");
    return false;
  } catch {
    return true;
  }
}

/** Gives the app the names of a browser. Node keeps its own where it has them. */
function openPage(html: string, language: string): Document {
  const { window } = new JSDOM(html, {
    // This page waits for no answer of the service.
    url: "https://app.localhost/welcome",
    pretendToBeVisual: true,
  });
  Object.defineProperty(window.navigator, "languages", { value: [language] });
  for (const name of ["window", "document", "navigator", "localStorage"]) {
    Object.defineProperty(globalThis, name, {
      configurable: true,
      value: name === "window" ? window : window[name as "document"],
    });
  }
  return window.document;
}

/** Runs in an own process, because a module starts only once. */
async function start(html: string, language: string): Promise<void> {
  if (!refusesCodeFromText()) fail(`Node ran without ${NO_CODE_FROM_TEXT}`);
  const document = openPage(html, language);
  const source = document
    .querySelector("script[type=module]")
    ?.getAttribute("src");
  if (source == null) fail("index.html starts no module");
  // Else its fixed heading would count as the app.
  if (document.querySelector(".start-help") === null) {
    fail("index.html has no .start-help");
  }
  await import(pathToFileURL(path.join(DIST, source)).href);

  const end = Date.now() + 10_000;
  // index.html has a heading too, for a start that does not come to its end.
  const isStarted = (): boolean =>
    document.querySelector(".start-help") === null &&
    document.querySelector("h1") !== null;
  while (!isStarted() && Date.now() < end) {
    await new Promise((resolve) => setTimeout(resolve, 20));
  }
  if (!isStarted()) fail(`the app draws nothing in ${language}`);
  const heading = document.querySelector("h1")?.textContent ?? "";
  if (heading === "" || heading === "app.name") {
    fail(`the start page in ${language} shows "${heading}"`);
  }
  if (document.documentElement.lang !== language) {
    fail(`the page in ${language} has lang="${document.documentElement.lang}"`);
  }
  console.log(`ok   build: starts in ${language} without code from text`);
  process.exit(0);
}

/** The start file runs already when another file loads. A second request for it is only cost. */
function checkPreloads(html: string): void {
  const start = new JSDOM(html).window.document
    .querySelector("script[type=module]")
    ?.getAttribute("src")
    ?.replace(/^\//, "");
  if (start == null) fail("index.html starts no module");
  let lists = 0;
  for (const name of readdirSync(path.join(DIST, "assets"))) {
    if (!name.endsWith(".js")) continue;
    const code = readFileSync(path.join(DIST, "assets", name), "utf8");
    if (loadsWithLink(code)) {
      fail(`${name} loads programs early with a link, see scripts/preloads.ts`);
    }
    const files = preloadedFiles(code);
    if (files.length > 0) lists += 1;
    if (files.includes(start)) {
      fail(`${name} asks the browser to load the start file ${start} again`);
    }
  }
  // Else a new form of the list would make this check blind.
  if (lists === 0) fail("no file has a list of files to load early");
  console.log(
    `ok   build: ${String(lists)} lists of files to load early, none has the start file`,
  );
}

const html = readFileSync(path.join(DIST, "index.html"), "utf8");
const [language] = process.argv.slice(2);
if (language !== undefined) {
  await start(html, language);
} else {
  const problems = inlineCode(html);
  if (problems.length > 0) fail(`index.html has ${problems.join(", ")}`);
  console.log("ok   build: index.html has no inline code");
  checkPreloads(html);
  for (const each of LANGUAGES) {
    const run = spawnSync(
      process.execPath,
      [NO_CODE_FROM_TEXT, import.meta.filename, each],
      { stdio: "inherit" },
    );
    if (run.status !== 0) fail(`the app does not start in ${each}`);
  }
}

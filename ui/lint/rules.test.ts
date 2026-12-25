// @vitest-environment node
import { globSync } from "node:fs";
import path from "node:path";
import { ESLint } from "eslint";
import tseslint from "typescript-eslint";
import { describe, expect, it } from "vitest";

// T-ARC-23: the real configuration finds each planted fault.

type Sample = [title: string, file: string, code: string, message: string];

const FAULTS: Sample[] = [
  [
    "a feature imports another feature",
    "features/home/TestA.ts",
    'import "../documents/TestB";',
    '"features/home" must not import "features/documents"',
  ],
  [
    "a feature exports another feature",
    "features/home/TestA.ts",
    'export * from "../documents/TestB";',
    '"features/home" must not import "features/documents"',
  ],
  [
    "a feature loads another feature later",
    "features/home/TestA.ts",
    'void import("../documents/TestB");',
    '"features/home" must not import "features/documents"',
  ],
  [
    "a feature uses a type of another feature",
    "features/home/TestA.ts",
    'export type A = import("../documents/TestB").B;',
    '"features/home" must not import "features/documents"',
  ],
  [
    "a feature imports a file inside a pack",
    "features/home/TestA.ts",
    'import "../../packs/test-pack/de";',
    '"features/home" must not import "packs/test-pack"',
  ],
  [
    "app imports a file inside a pack",
    "app/TestA.ts",
    'import "../packs/test-pack/de";',
    '"app" must not import "packs/test-pack"',
  ],
  [
    "a pack imports another pack",
    "packs/test-pack/TestA.ts",
    'import "../test-other/de";',
    '"packs/test-pack" must not import "packs/test-other"',
  ],
  [
    "a pack imports session",
    "packs/test-pack/TestA.ts",
    'import "../../session/TestB";',
    '"packs/test-pack" must not import "session"',
  ],
  [
    "design imports api",
    "design/TestA.ts",
    'import "../api/TestB";',
    '"design" must not import "api"',
  ],
  [
    "i18n imports design",
    "i18n/TestA.ts",
    'import "../design/TestB";',
    '"i18n" must not import "design"',
  ],
  [
    "api imports session",
    "api/TestA.ts",
    'import "../session/TestB";',
    '"api" must not import "session"',
  ],
  [
    "session imports a feature",
    "session/TestA.ts",
    'import "../features/home/TestB";',
    '"session" must not import "features/home"',
  ],
  [
    "a file of the app imports the test helpers",
    "app/TestA.ts",
    'import "../test/TestB";',
    '"app" must not import "test"',
  ],
  [
    "a file outside the known folders",
    "TestA.ts",
    'import "./app/TestB";',
    '"TestA" must not import "app"',
  ],
  [
    "an import from outside src",
    "app/TestA.ts",
    'import "../../lint/folders";',
    "does not import a file outside src",
  ],
  [
    "an import with a full path",
    "app/TestA.ts",
    'import "/src/packs/test-pack/de";',
    "with a relative path",
  ],
  [
    "an import with a path that nobody can read",
    "app/TestA.ts",
    "export const load = (name: string) => import(name);",
    "Write the path of an import as fixed text",
  ],
  [
    "import.meta.glob",
    "app/TestA.ts",
    'export const all = import.meta.glob("../features/*.ts");',
    "Write the path of an import as fixed text",
  ],
  [
    "a feature imports the unlock key",
    "features/setup/TestA.ts",
    'import "../../session/unlockKey";',
    "Only session handles the unlock secret and the unlock key",
  ],
  [
    "a feature imports the code that reads the unlock secret",
    "features/setup/TestA.ts",
    'import "../../session/unlockSecret";',
    "Only session handles the unlock secret and the unlock key",
  ],
  [
    "a feature holds the unlock secret",
    "features/setup/TestA.ts",
    "export const unlockSecret = 1;",
    "Only session handles the unlock secret and the unlock key",
  ],
  [
    "a feature makes a key",
    "features/setup/TestA.ts",
    "export const keys = window.crypto.subtle;",
    "Only session handles the unlock secret and the unlock key",
  ],
  [
    "design holds the unlock key",
    "design/TestA.ts",
    "export const unlockKey = 1;",
    "Only session handles the unlock secret and the unlock key",
  ],
  [
    "fetch outside api",
    "features/home/TestA.ts",
    'void fetch("/api/me");',
    "Only api calls the server",
  ],
  [
    "window.fetch outside api",
    "session/TestA.ts",
    'void window.fetch("/api/me");',
    "Only api calls the server",
  ],
  [
    "globalThis with the name as text",
    "app/TestA.ts",
    'void globalThis["fetch"]("/api/me");',
    "Only api calls the server",
  ],
  [
    "a name taken out of window",
    "app/TestA.ts",
    "export const { fetch: load } = window;",
    "so that the rules for names see it",
  ],
  [
    "XMLHttpRequest outside api",
    "app/TestA.ts",
    "export const request = new XMLHttpRequest();",
    "Only api calls the server",
  ],
  [
    "a beacon",
    "api/TestA.ts",
    'navigator.sendBeacon("/api/me");',
    "A beacon cannot send our headers",
  ],
  [
    "a socket",
    "api/TestA.ts",
    'export const socket = new WebSocket("/api");',
    "it opens no stream",
  ],
  [
    "localStorage outside app/preferences.ts",
    "app/TestA.ts",
    "localStorage.clear();",
    "Only app/preferences.ts uses localStorage",
  ],
  [
    "sessionStorage in app/preferences.ts",
    "app/preferences.ts",
    "sessionStorage.clear();",
    "Only session/returnPath.ts uses sessionStorage",
  ],
  [
    "sessionStorage in another file of session",
    "session/TestA.ts",
    "window.sessionStorage.clear();",
    "Only session/returnPath.ts uses sessionStorage",
  ],
  [
    "indexedDB",
    "app/TestA.ts",
    'indexedDB.open("TEST");',
    "No opened data in the storage",
  ],
  [
    "a cookie",
    "app/TestA.ts",
    'document.cookie = "TEST=1";',
    "No opened data in the storage",
  ],
  [
    "console",
    "api/TestA.ts",
    'console.log("TEST");',
    "The console can keep content",
  ],
  ["eval", "app/TestA.ts", 'eval("1");', "can be harmful"],
  [
    "new Function",
    "app/TestA.ts",
    'export const run = new Function("return 1");',
    "The Function constructor is eval",
  ],
  [
    "an address with code",
    "app/TestA.ts",
    'export const link = "javascript:1";',
    "Script URL is a form of eval",
  ],
  [
    "a picture without a text",
    "design/TestA.tsx",
    "export const A = () => <img />;",
    "must have an alt prop",
  ],
  [
    "a hook behind a condition",
    "design/TestA.tsx",
    "export function A({ on }: { on: boolean }) {\n  if (on) useTest();\n  return null;\n}",
    "is called conditionally",
  ],
  [
    "dangerouslySetInnerHTML",
    "design/TestA.tsx",
    'export const A = () => <p dangerouslySetInnerHTML={{ __html: "" }} />;',
    "No raw HTML",
  ],
  [
    "dangerouslySetInnerHTML in an object",
    "design/TestA.ts",
    'export const props = { dangerouslySetInnerHTML: { __html: "" } };',
    "No raw HTML",
  ],
  ["innerHTML", "app/TestA.ts", 'document.body.innerHTML = "";', "No raw HTML"],
  [
    "a style element",
    "design/TestA.tsx",
    'export const A = () => <style href="TEST" />;',
    "The CSP blocks style and script elements",
  ],
  [
    "an inline style in a feature",
    "features/home/TestA.tsx",
    "export const A = () => <p style={{ top: 0 }} />;",
    "No inline style",
  ],
  [
    "an inline style in session",
    "session/TestA.tsx",
    "export const A = () => <p style={{ top: 0 }} />;",
    "No inline style",
  ],
  [
    "fixed text in an element",
    "features/home/TestA.tsx",
    "export const A = () => <p>TEST text</p>;",
    "Fixed text",
  ],
  [
    "fixed text in an expression",
    "features/home/TestA.tsx",
    'export const A = ({ on }: { on: boolean }) => <p>{on ? "TEST" : null}</p>;',
    "Fixed text",
  ],
  [
    "fixed text that is put together",
    "features/home/TestA.tsx",
    "export const A = ({ n }: { n: string }) => <p>{`${n} TEST`}</p>;",
    "Fixed text",
  ],
  [
    "fixed text for a screen reader",
    "design/TestA.tsx",
    'export const A = () => <p aria-label="TEST text" />;',
    "Fixed text",
  ],
  [
    "a fixed page title",
    "app/TestA.ts",
    'document.title = "TEST text";',
    "Fixed text",
  ],
  [
    "an API type by hand",
    "features/home/TestA.ts",
    "export interface Me {\n  name: string;\n}",
    "Nobody writes an API type by hand",
  ],
  [
    "an API type by hand in design",
    "design/TestA.ts",
    'export type AppState = "TEST";',
    "Nobody writes an API type by hand",
  ],
  [
    "an answer with a type by hand",
    "session/TestA.ts",
    'import { apiFetch } from "../api/apiFetch";\nexport const a = async () =>\n  (await apiFetch("/api/test", { userAction: false })) as string;',
    "The answer has its type from the OpenAPI file",
  ],
  [
    "a promise with a type by hand",
    "app/TestA.ts",
    'import { apiFetch } from "../api/apiFetch";\nexport const a = () =>\n  apiFetch("/api/test", { userAction: false }) as Promise<string>;',
    "The answer has its type from the OpenAPI file",
  ],
  [
    "a comment that switches a rule off",
    "app/TestA.ts",
    "// eslint-disable-next-line no-restricted-globals\nlocalStorage.clear();",
    "Only app/preferences.ts uses localStorage",
  ],
];

const PERMITTED: [title: string, file: string, code: string][] = [
  [
    "a page uses an API type",
    "features/home/TestA.ts",
    'import type { Me } from "../../api/generated";\nexport const nameOf = (me: Me) => me.name;',
  ],
  [
    "i18n has its own type for the language",
    "i18n/language.ts",
    'export type Language = "TEST";',
  ],
  [
    "a feature uses its permitted folders",
    "features/home/TestA.ts",
    'import "../../api/TestB";\nimport "../../session/TestB";\nimport "../../design/TestB";\nimport "../../i18n/TestB";\nimport "../../packs/registry";\nimport "./TestC";',
  ],
  [
    "the registry loads a pack",
    "packs/registry.ts",
    'export const load = () => import("./test-pack/de");',
  ],
  [
    "the test of the registry",
    "packs/registry.test.ts",
    'import "../test/TestB";\nimport "./registry";',
  ],
  [
    "a test uses the test helpers",
    "features/home/TestA.test.ts",
    'import "../../test/TestB";',
  ],
  ["api calls fetch", "api/TestA.ts", 'void fetch("/api/me");'],
  [
    "session makes the key",
    "session/TestA.ts",
    'import "./unlockKey";\nexport const keys = window.crypto.subtle;',
  ],
  [
    "app/preferences.ts uses localStorage",
    "app/preferences.ts",
    "localStorage.clear();",
  ],
  [
    "session/returnPath.ts uses sessionStorage",
    "session/returnPath.ts",
    "sessionStorage.clear();",
  ],
  [
    "a comparison and a class name are no text",
    "design/TestA.tsx",
    'export const A = ({ kind }: { kind: string }) => (\n  <p className="test">{kind === "TEST" && <b>{kind}</b>}</p>\n);',
  ],
  [
    "a sign is no text",
    "design/TestA.tsx",
    "export const A = () => <p>— 1</p>;",
  ],
];

// The samples are no files, so the rules that need types are off. ci/test-npm-projects.sh plants a
// fault for no-implied-eval, the only one of them that eslint.config.js names.
const eslint = new ESLint({
  cwd: path.resolve(import.meta.dirname, ".."),
  overrideConfig: [tseslint.configs.disableTypeChecked],
});

async function messagesOf(file: string, code: string): Promise<string[]> {
  const filePath = path.resolve(import.meta.dirname, "../src", file);
  const results = await eslint.lintText(`${code}\n`, { filePath });
  return results.flatMap((result) =>
    result.messages.map((message) => message.message),
  );
}

/** Code files that the rules for src do not read. */
function unreadCode(files: string[]): string[] {
  return files.filter((file) => /\.([cm]?jsx?|[cm]ts)$/.test(file));
}

it("T-ARC-23 the rules read each code file in src", () => {
  const files = globSync("**/*", {
    cwd: path.resolve(import.meta.dirname, "../src"),
  });
  expect(files.length).toBeGreaterThan(0);
  expect(unreadCode(files)).toEqual([]);

  const planted = ["TestA.js", "TestA.jsx", "TestA.mjs", "TestA.cts"];
  expect(unreadCode([...planted, "TestA.ts", "TestA.tsx"])).toEqual(planted);
});

describe("T-ARC-23 lint rules", { timeout: 30_000 }, () => {
  it.each(FAULTS)("finds: %s", async (_title, file, code, message) => {
    expect(await messagesOf(file, code)).toContainEqual(
      expect.stringContaining(message),
    );
  });

  it.each(PERMITTED)("permits: %s", async (_title, file, code) => {
    expect(await messagesOf(file, code)).toEqual([]);
  });
});

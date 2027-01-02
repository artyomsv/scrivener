// @vitest-environment node
import { existsSync, readFileSync } from "node:fs";
import path from "node:path";
import PO from "pofile";
import { describe, expect, it } from "vitest";
import { LANGUAGES } from "./language";

// Part 08, section 2.4: some texts come with their page. A key without its texts stands on the page as a
// key, so no other chunk may use it.

const SOURCE = path.resolve(import.meta.dirname, "..");

const GROUPS = {
  unlock: /^(?:unlock|vault_code|recovery_key|fresh)\./,
  setup: /^(?:setup|stepper)\./,
  settings: /^(?:settings|keys|account|export)\./,
  documents: /^(?:upload|documents)\./,
};
const IMPORT = /\bfrom "(\.[^"]+)"|^import "(\.[^"]+)"/gm;
/** The first characters of a key in quotes, also of one that the code puts together. */
const KEY = /["`]([a-z][a-z0-9_]*\.)(?=[a-z_$])/g;

function keysOf(file: string): string[] {
  const po = readFileSync(path.join(SOURCE, "i18n/locales", file), "utf8");
  return PO.parse(po).items.map(({ msgid }) => msgid);
}

function read(file: string): string {
  return readFileSync(path.join(SOURCE, file), "utf8");
}

/** The file and all files that it imports, without those of import(). */
function chunkOf(start: string): string[] {
  const files = new Set([start]);
  // A set also gives the entries that come while the loop runs.
  for (const file of files) {
    for (const [, from, only] of read(file).matchAll(IMPORT)) {
      const target = path.posix.join(
        path.posix.dirname(file),
        from ?? only ?? "",
      );
      const found = ["", ".ts", ".tsx"]
        .map((end) => target + end)
        .find(
          (each) => /\.tsx?$/.test(each) && existsSync(path.join(SOURCE, each)),
        );
      if (found !== undefined) files.add(found);
    }
  }
  return [...files];
}

function foreignKeys(code: string, group: RegExp): string[] {
  return [...code.matchAll(KEY)]
    .map(([, key]) => key ?? "")
    .filter((key) => group.test(key));
}

describe.each(LANGUAGES)("the files in %s", (language) => {
  it("have the keys of their group only", () => {
    const start = keysOf(`${language}.po`);
    const groups = Object.values(GROUPS);
    expect(
      start.filter((key) => groups.some((group) => group.test(key))),
    ).toEqual([]);
    for (const [name, group] of Object.entries(GROUPS)) {
      const keys = keysOf(`${language}/${name}Texts.po`);
      expect(keys.length).toBeGreaterThan(0);
      expect(keys.filter((key) => !group.test(key))).toEqual([]);
    }
  });
});

describe("a text is there before a page shows it", () => {
  const start = chunkOf("app/main.tsx");

  it("reads the start as the browser gets it", () => {
    expect(start).toEqual(
      expect.arrayContaining([
        "app/main.tsx",
        "app/PageContent.tsx",
        "app/StartPage.tsx",
      ]),
    );
    expect(start).not.toContain("app/setup/SetupPage.tsx");
    expect(start).not.toContain("app/unlock/UnlockPage.tsx");
    expect(start).not.toContain("app/settings/SettingsPage.tsx");
    expect(chunkOf("app/setup/setup.ts")).toContain(
      "session/RecoveryKeySheet.tsx",
    );
  });

  it.each([
    ["the start", start, Object.values(GROUPS)],
    [
      "the unlock page",
      chunkOf("app/unlock/unlock.ts"),
      [GROUPS.setup, GROUPS.settings, GROUPS.documents],
    ],
    [
      "the set-up",
      chunkOf("app/setup/setup.ts"),
      [GROUPS.settings, GROUPS.documents],
    ],
    [
      "the settings",
      chunkOf("app/settings/settings.ts"),
      [GROUPS.unlock, GROUPS.setup, GROUPS.documents],
    ],
    [
      "the account",
      chunkOf("app/account/account.ts"),
      [GROUPS.setup, GROUPS.documents],
    ],
    [
      "the export",
      chunkOf("app/export/export.ts"),
      [GROUPS.setup, GROUPS.documents],
    ],
    [
      "the upload panel",
      chunkOf("features/documents/UploadPanel.tsx"),
      [GROUPS.unlock, GROUPS.setup, GROUPS.settings],
    ],
  ])("in %s", (_title, files, groups) => {
    const found = files.flatMap((file) =>
      groups.flatMap((group) =>
        foreignKeys(read(file), group).map((key) => `${file}: ${key}`),
      ),
    );
    expect(found).toEqual([]);
  });

  it("finds planted keys", () => {
    const code =
      'text("setup.privacy"); text(`setup.${name}`); text("app.name")';
    expect(foreignKeys(code, GROUPS.setup)).toEqual(["setup.", "setup."]);
  });
});

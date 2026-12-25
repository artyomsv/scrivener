import { readFileSync } from "node:fs";
import { stripTypeScriptTypes } from "node:module";
import path from "node:path";
import type { Page } from "@playwright/test";
import { expect, test } from "../fixtures/listeners.ts";
import { PAGE } from "./page.ts";

// The unlock key in a real browser (part 01, section 8.5): the source of ui/src/session, with the same
// test values as the Java tests of vault-crypto. No page uses this code yet, so the test serves it
// itself, under the policy of the web server. The secrets of the values count from 0.

type Kind = "VAULT_CODE" | "RECOVERY_KEY";

interface Probe {
  deriveUnlockKey: (
    secret: Uint8Array,
    input: { vaultId: Uint8Array; kind: Kind },
  ) => Promise<Uint8Array>;
  sendUnlockKey: (
    secret: Uint8Array,
    call: { checkId: string; vaultId: string; kind: Kind },
  ) => Promise<unknown>;
}

declare global {
  interface Window {
    unlockKeyProbe: Probe;
  }
}

const REPOSITORY = path.resolve(import.meta.dirname, "../..");
const FOLDER = "/unlock-key-test/";
const VAULT = "00000000-0000-4000-8000-000000000001";
const CHECK = "00000000-0000-4000-8000-000000000009";
/** V12 of part 01, section 21.2: the text of the same secret as a vault code. */
const CODE = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM";
const KINDS = [
  ["V1", "VAULT_CODE"],
  ["V2", "RECOVERY_KEY"],
] as const;

const HTML =
  '<!doctype html><html lang="en"><title>TEST</title><script type="module" src="probe.js"></script>';
const PROBE = `
import { connectSession } from "./api/sessionPort";
import { openPeriod } from "./session/openPeriod";
import { deriveUnlockKey, sendUnlockKey } from "./session/unlockKey";
connectSession({ openPeriod });
window.unlockKeyProbe = { deriveUnlockKey, sendUnlockKey };
`;

function valueOf(id: string): { input: Buffer; output: Buffer } {
  const file = "vault-crypto/src/test/vectors/suite-1.json";
  const { values } = JSON.parse(
    readFileSync(path.join(REPOSITORY, file), "utf8"),
  ) as { values: { id: string; input: string; output: string }[] };
  const found = values.find((value) => value.id === id);
  if (found === undefined) throw new Error(`suite-1.json has no ${id}`);
  return {
    input: Buffer.from(found.input, "hex"),
    output: Buffer.from(found.output, "hex"),
  };
}

/** The product code without its types, or the small files of this test. */
function fileOf(name: string): { contentType: string; body: string } {
  if (name === "") return { contentType: "text/html", body: HTML };
  const contentType = "text/javascript";
  if (name === "probe.js") return { contentType, body: PROBE };
  const source = path.join(REPOSITORY, "ui/src", `${name}.ts`);
  const body = stripTypeScriptTypes(readFileSync(source, "utf8"));
  return { contentType, body };
}

async function openProbe(page: Page) {
  const start = await page.goto(PAGE);
  const policy = start?.headers()["content-security-policy"] ?? "";
  expect(policy).toContain("script-src 'self'");
  await page.route(`**${FOLDER}**`, (route) => {
    const { pathname } = new URL(route.request().url());
    const { contentType, body } = fileOf(pathname.slice(FOLDER.length));
    return route.fulfill({
      headers: {
        "Content-Type": contentType,
        "Content-Security-Policy": policy,
      },
      body,
    });
  });
  await page.goto(FOLDER);
}

for (const [id, kind] of KINDS) {
  test(
    `T-CRY-07 the browser makes the same unlock key as Java: ${id}`,
    { tag: "@no-repeat" },
    async ({ page }) => {
      const { input, output } = valueOf(id);
      await openProbe(page);
      const result = await page.evaluate(
        async ({ bytes, vault, kind }) => {
          const secret = Uint8Array.from(bytes);
          const key = await window.unlockKeyProbe.deriveUnlockKey(secret, {
            vaultId: Uint8Array.from(vault),
            kind,
          });
          return { key: Array.from(key), secret: Array.from(secret) };
        },
        {
          bytes: Array.from(input),
          vault: Array.from(Buffer.from(VAULT.replaceAll("-", ""), "hex")),
          kind,
        },
      );
      expect(Buffer.from(result.key).toString("hex")).toBe(
        output.toString("hex"),
      );
      expect(result.secret).toEqual(Array(20).fill(0));
    },
  );
}

/** The forms in which a secret could be in an address, a body, a header or a storage. */
function formsOf(bytes: Buffer): string[] {
  return [
    bytes.toString("latin1"),
    bytes.toString("hex"),
    bytes.toString("base64").replace(/=+$/, ""),
    bytes.toString("base64url"),
    bytes.join(),
  ];
}

test(
  "only the unlock key leaves the browser, and nothing stays there",
  { tag: "@no-repeat" },
  async ({ page }) => {
    const { input, output } = valueOf("V1");
    await openProbe(page);
    await page.route("**/api/vault/checks/**", (route) =>
      route.fulfill({ json: { state: "PASSED" } }),
    );
    const heads: string[] = [];
    const bodies: Buffer[] = [];
    page.on("request", (request) => {
      heads.push(
        `${request.method()} ${new URL(request.url()).pathname}`,
        request.url(),
        JSON.stringify(request.headers()),
      );
      bodies.push(request.postDataBuffer() ?? Buffer.alloc(0));
    });

    const result = await page.evaluate(
      async ({ bytes, call }) => {
        const secret = Uint8Array.from(bytes);
        const given: BodyInit[] = [];
        const load = window.fetch.bind(window);
        window.fetch = (address, request) => {
          if (request?.body != null) given.push(request.body);
          return load(address, request);
        };
        const answer = await window.unlockKeyProbe.sendUnlockKey(secret, call);
        return {
          answer,
          secret: Array.from(secret),
          given: given.map((body) =>
            body instanceof Uint8Array ? Array.from(body) : null,
          ),
          databases: await indexedDB.databases(),
          kept: [
            location.href,
            document.cookie,
            document.documentElement.outerHTML,
            JSON.stringify(history.state),
            JSON.stringify(localStorage),
            JSON.stringify(sessionStorage),
          ].join("\n"),
        };
      },
      {
        bytes: Array.from(input),
        call: { checkId: CHECK, vaultId: VAULT, kind: "VAULT_CODE" as const },
      },
    );

    expect(result.answer).toEqual({ state: "PASSED" });
    expect(result.secret).toEqual(Array(20).fill(0));
    expect(result.given).toEqual([Array(32).fill(0)]);
    // The browser took its copy before the code overwrote the array.
    expect(bodies.map((body) => body.toString("hex"))).toEqual([
      output.toString("hex"),
    ]);
    expect(heads[0]).toBe(`PUT /api/vault/checks/${CHECK}/unlock-key`);

    const code = [CODE, CODE.replaceAll("-", "")];
    const places = `${heads.join("\n")}\n${result.kept}`;
    for (const hidden of [...code, ...formsOf(input), ...formsOf(output)]) {
      expect(places).not.toContain(hidden);
    }
    expect(result.databases).toEqual([]);
  },
);

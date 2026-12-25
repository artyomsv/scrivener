// @vitest-environment node
import { readFileSync } from "node:fs";
import path from "node:path";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { connectSession } from "../api/sessionPort";
import { watchConsole } from "../test/watchConsole";
import { openPeriod } from "./openPeriod";
import { deriveUnlockKey, encodeFields, sendUnlockKey } from "./unlockKey";

// The Java tests of vault-crypto read the same file. Its secrets count from 0, so nobody can use them.
interface Vectors {
  encodings: { id: string; label: string; bytes: string }[];
  values: { id: string; input: string; output: string }[];
}

const VECTORS = JSON.parse(
  readFileSync(
    path.resolve(
      import.meta.dirname,
      "../../../vault-crypto/src/test/vectors/suite-1.json",
    ),
    "utf8",
  ),
) as Vectors;

const VAULT = "00000000-0000-4000-8000-000000000001";
const OTHER_VAULT = "00000000-0000-4000-8000-000000000002";
const CHECK = "00000000-0000-4000-8000-000000000009";
const KINDS = [
  ["V1", "VAULT_CODE"],
  ["V2", "RECOVERY_KEY"],
] as const;

function bytesOf(hex: string): Uint8Array<ArrayBuffer> {
  return Uint8Array.from(Buffer.from(hex, "hex"));
}

function hexOf(bytes: Uint8Array): string {
  return Buffer.from(bytes).toString("hex");
}

function idOf(uuid: string): Uint8Array<ArrayBuffer> {
  return bytesOf(uuid.replaceAll("-", ""));
}

function entry<Entry extends { id: string }>(list: Entry[], id: string): Entry {
  const found = list.find((each) => each.id === id);
  if (found === undefined) throw new Error(`suite-1.json has no ${id}`);
  return found;
}

function newSecret(): Uint8Array<ArrayBuffer> {
  return bytesOf(entry(VECTORS.values, "V1").input);
}

const NO_SECRET = new Uint8Array(20);
const NO_KEY = new Uint8Array(32);

describe("the fixed encoding", () => {
  it.each(KINDS)("gives the bytes of %s", (id, kind) => {
    const { label, bytes } = entry(VECTORS.encodings, id);
    const text = new TextEncoder().encode(kind);
    expect(hexOf(encodeFields(label, idOf(VAULT), text))).toBe(bytes);
  });

  it("writes the length of an empty and of a long field", () => {
    expect(hexOf(encodeFields("T", new Uint8Array(0)))).toBe("0001540000");
    const long = encodeFields("T", new Uint8Array(65_535));
    expect(long).toHaveLength(3 + 2 + 65_535);
    expect(hexOf(long.subarray(0, 6))).toBe("000154ffff00");
  });

  it("refuses a field whose length does not fit", () => {
    expect(() => encodeFields("T", new Uint8Array(65_536))).toThrow(
      /^A field is too long$/,
    );
  });
});

describe("the unlock key", () => {
  it.each(KINDS)("T-CRY-07 %s is the same as in Java", async (id, kind) => {
    const { input, output } = entry(VECTORS.values, id);
    const secret = bytesOf(input);
    const key = await deriveUnlockKey(secret, { vaultId: idOf(VAULT), kind });
    expect(hexOf(key)).toBe(output);
    expect(secret).toEqual(NO_SECRET);
  });

  it("T-CRY-07 is another one for each kind and each vault", async () => {
    const keys = new Set<string>();
    for (const vault of [VAULT, OTHER_VAULT]) {
      for (const [, kind] of KINDS) {
        const input = { vaultId: idOf(vault), kind };
        keys.add(hexOf(await deriveUnlockKey(newSecret(), input)));
      }
    }
    expect(keys.size).toBe(4);
  });

  it.each([
    ["a secret with another length", new Uint8Array(19).fill(1), idOf(VAULT)],
    ["a vault ID with another length", newSecret(), new Uint8Array(15)],
  ])(
    "refuses %s and overwrites the secret",
    async (_title, secret, vaultId) => {
      await expect(
        deriveUnlockKey(secret, { vaultId, kind: "VAULT_CODE" }),
      ).rejects.toThrow(/^The secret or the vault ID has a wrong length$/);
      expect(secret).toEqual(new Uint8Array(secret.length));
    },
  );

  it.each(["importKey", "deriveBits"] as const)(
    "overwrites the secret when %s fails",
    async (step) => {
      vi.spyOn(crypto.subtle, step).mockRejectedValueOnce(new Error("TEST"));
      const secret = newSecret();
      const input = { vaultId: idOf(VAULT), kind: "VAULT_CODE" } as const;
      await expect(deriveUnlockKey(secret, input)).rejects.toThrow("TEST");
      expect(secret).toEqual(NO_SECRET);
    },
  );
});

describe("the call with the unlock key", () => {
  const server = vi.fn<typeof fetch>();
  /** The array that the code gave to fetch, and a copy of what was in it at that time. */
  let given: Uint8Array;
  let sent: string;

  function answerWith(answer: () => Promise<Response>) {
    server.mockImplementation((_address, request) => {
      if (!(request?.body instanceof Uint8Array)) throw new Error("No bytes");
      given = request.body;
      sent = hexOf(given);
      return answer();
    });
  }

  beforeEach(() => {
    connectSession({ openPeriod });
    server.mockReset();
    vi.stubGlobal("fetch", server);
  });

  it.each(KINDS)("sends only the 32 bytes of %s", async (id, kind) => {
    const view = { state: "PASSED" };
    answerWith(() => Promise.resolve(Response.json(view)));
    const secret = newSecret();
    const call = { checkId: CHECK, vaultId: VAULT, kind };

    expect(await sendUnlockKey(secret, call)).toEqual(view);

    expect(server).toHaveBeenCalledOnce();
    const [address, request] = server.mock.calls[0] ?? [];
    expect(address).toBe(`/api/vault/checks/${CHECK}/unlock-key`);
    expect(request?.method).toBe("PUT");
    const headers = new Headers(request?.headers);
    expect(headers.get("Content-Type")).toBe("application/octet-stream");
    expect(headers.get("X-Docvault-Activity")).toBe("user");
    expect(sent).toBe(entry(VECTORS.values, id).output);
    expect(given).toEqual(NO_KEY);
    expect(secret).toEqual(NO_SECRET);
  });

  it.each([
    [
      "the server refuses the key",
      () =>
        Promise.resolve(
          Response.json(
            { code: "unlock_failed" },
            {
              status: 422,
              headers: { "Content-Type": "application/problem+json" },
            },
          ),
        ),
      "unlock_failed",
    ],
    [
      "there is no connection",
      () => Promise.reject(new TypeError("TEST")),
      "network",
    ],
  ])("overwrites both arrays when %s", async (_title, answer, code) => {
    const lines = watchConsole();
    answerWith(answer);
    const secret = newSecret();
    const call = {
      checkId: CHECK,
      vaultId: VAULT,
      kind: "VAULT_CODE",
    } as const;

    const error: unknown = await sendUnlockKey(secret, call).catch(
      (reason: unknown) => reason,
    );

    expect(error).toMatchObject({ code });
    const text = `${String(error)} ${JSON.stringify(error)}`;
    const { input, output } = entry(VECTORS.values, "V1");
    for (const hidden of [input, output, bytesOf(output).join()]) {
      expect(text).not.toContain(hidden);
    }
    expect(lines).toEqual([]);
    expect(sent).toBe(output);
    expect(given).toEqual(NO_KEY);
    expect(secret).toEqual(NO_SECRET);
  });

  it("sends nothing for a wrong vault ID, and overwrites the secret", async () => {
    const secret = newSecret();
    const call = {
      checkId: CHECK,
      vaultId: "TEST",
      kind: "VAULT_CODE",
    } as const;
    await expect(sendUnlockKey(secret, call)).rejects.toThrow(
      /^This is no ID$/,
    );
    expect(server).not.toHaveBeenCalled();
    expect(secret).toEqual(NO_SECRET);
  });
});

import { expect, it, vi } from "vitest";
import { qrSquares } from "./qrSquares";
import { makeRecoveryKey } from "./recoveryKey";
import { sendUnlockKey } from "./unlockKey";
import { readSecretText } from "./unlockSecret";

vi.mock("./unlockKey", () => ({ sendUnlockKey: vi.fn() }));

const CHECK = { checkId: "TEST-check", vaultId: "TEST-vault" };

/** The arrays that the random numbers went into. */
function watchSecrets() {
  const random = vi.spyOn(crypto, "getRandomValues");
  return () => random.mock.results.map(({ value }) => value as unknown);
}

it("gives the text of the key that the vault took, and overwrites its bytes", async () => {
  const secrets = watchSecrets();
  const sent: number[][] = [];
  vi.mocked(sendUnlockKey).mockImplementation((secret) => {
    sent.push(Array.from(secret));
    return Promise.resolve("TEST answer");
  });
  const { words, qr } = await makeRecoveryKey(7, () => Promise.resolve(CHECK));
  const read = await readSecretText(words);
  if (read.mistake !== null) throw new Error("The text is not valid");
  // Not "toEqual" with the bytes: a red test would print them.
  expect(read.kind).toBe("RECOVERY_KEY");
  expect(sent[0]?.join() === Array.from(read.secret).join()).toBe(true);
  expect(qr === `DV1:${words.replaceAll("-", "")}:7`).toBe(true);
  expect(vi.mocked(sendUnlockKey).mock.calls[0]?.[1]).toEqual({
    ...CHECK,
    kind: "RECOVERY_KEY",
  });
  expect(secrets()).toEqual([new Uint8Array(20)]);
});

it("gives no text without a check, and overwrites its bytes", async () => {
  const secrets = watchSecrets();
  const fault = new Error("TEST fault");
  await expect(makeRecoveryKey(1, () => Promise.reject(fault))).rejects.toBe(
    fault,
  );
  expect(secrets()).toEqual([new Uint8Array(20)]);
});

it("draws one square for each dark place of the QR code", () => {
  const { size, path } = qrSquares("TEST");
  // The smallest code: 21 squares, with a pattern of 7 in three corners.
  expect(size).toBe(21);
  const dark = new Set(
    [...path.matchAll(/M(\d+) (\d+)h1v1h-1z/g)].map(
      ([, x, y]) => `${x ?? ""},${y ?? ""}`,
    ),
  );
  expect(path.replaceAll(/M\d+ \d+h1v1h-1z/g, "")).toBe("");
  for (const [x, y] of [
    [0, 0],
    [14, 0],
    [0, 14],
  ] as const) {
    for (let each = 0; each < 7; each++) {
      expect(dark.has(`${String(x + each)},${String(y)}`)).toBe(true);
      expect(dark.has(`${String(x)},${String(y + each)}`)).toBe(true);
    }
    expect(dark.has(`${String(x + 1)},${String(y + 1)}`)).toBe(false);
  }
});

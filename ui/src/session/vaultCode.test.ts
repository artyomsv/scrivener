import { beforeEach, expect, it, vi } from "vitest";
import { sendUnlockKey } from "./unlockKey";
import { readSecretText } from "./unlockSecret";
import {
  makeVaultCode,
  sendVaultCode,
  type CheckStarter,
  VAULT_CODE_USES,
  type VaultCodeUse,
  vaultUserName,
} from "./vaultCode";

vi.mock("./unlockKey", () => ({ sendUnlockKey: vi.fn() }));

// V10 and V12 of part 01, section 21.2. The secret counts from 0, so nobody can use it.
const SECRET = Uint8Array.from({ length: 20 }, (_, index) => index);
const FORM = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK";
const VAULT_CODE = `${FORM}-FVAM`;
const RECOVERY_KEY = `${FORM}-PKBN`;
const CHECK = { checkId: "TEST-check", vaultId: "TEST-vault" };
const USES: readonly VaultCodeUse[] = ["SAVE", "TEST", "UNLOCK"];

const startCheck = vi.fn<CheckStarter>();
/** The bytes that the call got, and the same array after the call. */
let given: number[][] = [];
let arrays: Uint8Array[] = [];

beforeEach(() => {
  given = [];
  arrays = [];
  startCheck.mockReset().mockResolvedValue(CHECK);
  vi.mocked(sendUnlockKey)
    .mockReset()
    .mockImplementation((secret) => {
      given.push(Array.from(secret));
      arrays.push(secret);
      return Promise.resolve("TEST answer");
    });
});

it("makes another code each time, and overwrites its bytes", async () => {
  const random = vi.spyOn(crypto, "getRandomValues");
  const codes = [await makeVaultCode(), await makeVaultCode()];
  expect(new Set(codes).size).toBe(2);
  for (const code of codes) {
    expect(await readSecretText(code)).toMatchObject({ kind: "VAULT_CODE" });
  }
  expect(random).toHaveBeenCalledTimes(2);
  for (const { value } of random.mock.results) {
    expect(value).toEqual(new Uint8Array(20));
  }
});

it.each(USES)("sends the key of a vault code: %s", async (use) => {
  expect(await sendVaultCode(VAULT_CODE, use, startCheck)).toEqual({
    problem: null,
    kind: "VAULT_CODE",
    answer: "TEST answer",
  });
  // The start of the check gets the kind and nothing else.
  expect(startCheck.mock.calls).toEqual([["VAULT_CODE"]]);
  expect(given).toEqual([Array.from(SECRET)]);
  expect(vi.mocked(sendUnlockKey).mock.calls[0]?.[1]).toEqual({
    ...CHECK,
    kind: "VAULT_CODE",
  });
  expect(arrays).toEqual([new Uint8Array(20)]);
});

it("T-VCO-04 an unlock goes on with a recovery key", async () => {
  expect(await sendVaultCode(RECOVERY_KEY, "UNLOCK", startCheck)).toMatchObject(
    { problem: null, kind: "RECOVERY_KEY" },
  );
  expect(startCheck.mock.calls).toEqual([["RECOVERY_KEY"]]);
});

it.each(["SAVE", "TEST"] as const)(
  "T-VCO-04 a recovery key stops without a request: %s",
  async (use) => {
    expect(await sendVaultCode(RECOVERY_KEY, use, startCheck)).toEqual({
      problem: { mistake: "OTHER_KIND" },
    });
    expect(startCheck).not.toHaveBeenCalled();
    expect(sendUnlockKey).not.toHaveBeenCalled();
  },
);

it.each(USES)("T-VCO-04 a mistake stops without a request: %s", async (use) => {
  expect(await sendVaultCode(FORM, use, startCheck)).toEqual({
    problem: { mistake: "NO_CHECK_GROUP" },
  });
  expect(startCheck).not.toHaveBeenCalled();
});

it("gives a fault of each call and overwrites the bytes", async () => {
  const fault = new Error("TEST");
  const fill = vi.spyOn(Uint8Array.prototype, "fill");
  startCheck.mockRejectedValueOnce(fault);
  const result = { problem: { mistake: "FAULT", fault } };
  expect(await sendVaultCode(VAULT_CODE, "TEST", startCheck)).toEqual(result);
  // sendUnlockKey did not run, so only this module could overwrite the secret.
  expect(sendUnlockKey).not.toHaveBeenCalled();
  expect(
    fill.mock.contexts.filter(
      (array) => (array as Uint8Array).length === SECRET.length,
    ),
  ).toEqual([new Uint8Array(20)]);

  vi.mocked(sendUnlockKey).mockRejectedValueOnce(fault);
  expect(await sendVaultCode(VAULT_CODE, "TEST", startCheck)).toEqual(result);
});

it("T-VCO-07 one user name, and the values that a password app reads", () => {
  expect(vaultUserName("TEST app")).toBe("TEST app vault");
  expect(USES.map((use) => VAULT_CODE_USES[use].autoComplete)).toEqual([
    "new-password",
    "current-password",
    "current-password",
  ]);
});

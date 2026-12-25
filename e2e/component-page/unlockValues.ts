import { readFileSync } from "node:fs";
import path from "node:path";

// The test values of the unlock key and of the vault code. Their secrets count from 0, so nobody can
// use them.

export const REPOSITORY = path.resolve(import.meta.dirname, "../..");
export const VAULT = "00000000-0000-4000-8000-000000000001";
export const CHECK = "00000000-0000-4000-8000-000000000009";
/** V12 of part 01, section 21.2: the text of the same secret as a vault code. */
export const CODE = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM";

export function valueOf(id: string): { input: Buffer; output: Buffer } {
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

/** The forms in which a secret could be in an address, a body, a header or a storage. */
export function formsOf(bytes: Buffer): string[] {
  return [
    bytes.toString("latin1"),
    bytes.toString("hex"),
    bytes.toString("base64").replace(/=+$/, ""),
    bytes.toString("base64url"),
    bytes.join(),
  ];
}

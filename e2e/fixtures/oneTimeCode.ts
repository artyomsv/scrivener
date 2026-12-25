import { createHmac } from "node:crypto";

// The one-time code of RFC 6238 with the values of the realm: SHA-1, 6 digits, 30 seconds.

const PERIOD = 30;

/** The code that an authenticator app shows at this time, in seconds since 1970. */
export function oneTimeCode(key: string, seconds: number): string {
  const step = Buffer.alloc(8);
  step.writeBigUInt64BE(BigInt(Math.floor(seconds / PERIOD)));
  const hash = createHmac("sha1", key).update(step).digest();
  const number = hash.readUInt32BE(hash.readUInt8(19) & 15) & 0x7fffffff;
  return String(number % 1_000_000).padStart(6, "0");
}

/** A code that Keycloak does not take now and also not in the next minute. */
export function wrongCode(key: string, seconds: number): string {
  const right = [-1, 0, 1, 2, 3].map((later) =>
    oneTimeCode(key, seconds + later * PERIOD),
  );
  const samples = ["000000", "000001", "000002", "000003", "000004", "000005"];
  // Five codes cannot be six samples.
  return samples.find((sample) => !right.includes(sample)) ?? "";
}

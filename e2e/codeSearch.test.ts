import { describe, expect, it } from "vitest";
import { holdersOfKey, KEY_REQUEST } from "./fixtures/codeSearch.ts";

const ID = "00000000-0000-4000-8000-000000000001";
const APP = "https://app.localhost:8443";
/** Counts from 0, so it has a line break and signs that no text has. */
const KEY = Buffer.from([...Array(32).keys()]);

function requestOf(
  call: string,
  body = "",
  type = "application/octet-stream",
): string {
  return [call, JSON.stringify({ "content-type": type }), body].join("\n");
}

const SENT = requestOf(
  `PUT ${APP}/api/vault/checks/${ID}/unlock-key`,
  KEY.toString("latin1"),
);
const CHECK = requestOf(
  `POST ${APP}/api/vault/checks`,
  '{"purpose":"UNLOCK"}',
  "application/json",
);

describe("the requests that hold an unlock key", () => {
  it("are only the one with the 32 bytes", () => {
    expect(holdersOfKey([CHECK, SENT, CHECK])).toEqual([KEY_REQUEST]);
  });

  it("are found in each form and place", () => {
    for (const planted of [
      requestOf(`GET ${APP}/api/TEST?key=${KEY.toString("base64url")}`),
      requestOf(`POST ${APP}/api/TEST`, `{"key":"${KEY.toString("base64")}"}`),
      requestOf(`POST ${APP}/api/TEST`, "", `TEST/${KEY.toString("hex")}`),
      requestOf(`POST ${APP}/api/TEST`, JSON.stringify([...KEY])),
      SENT,
    ]) {
      expect(holdersOfKey([planted, SENT])).toHaveLength(2);
    }
  });

  it("have another name when the body is not only the key", () => {
    const text = requestOf(
      `PUT ${APP}/api/vault/checks/${ID}/unlock-key`,
      `"${KEY.toString("base64")}"`,
      "application/json",
    );
    expect(holdersOfKey([text])).not.toEqual([KEY_REQUEST]);
  });

  it("are a fault when nobody sent a key", () => {
    expect(() => holdersOfKey([CHECK])).toThrow("No request");
  });
});

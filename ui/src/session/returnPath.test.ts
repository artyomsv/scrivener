import { beforeEach, describe, expect, it, onTestFinished, vi } from "vitest";
import {
  dropDeletionEnd,
  dropLockReason,
  dropOldDeletionEnd,
  dropReturnPath,
  dropStartReason,
  isPathOf,
  keepDeletionEnd,
  keepLockReason,
  keepNewLogin,
  keepReturnPath,
  keepStartReason,
  readDeletionEnd,
  readLockReason,
  readNewLogin,
  readStartReason,
  takeReturnPath,
} from "./returnPath";

const ID = "00000000-0000-4000-8000-00000000000a";
const PATTERNS = ["/documents", "/documents/:documentId", "/years/:id/return"];
const KEY = "docvault.return";

beforeEach(() => {
  sessionStorage.clear();
});

it("gives the path back once", () => {
  keepReturnPath(`/documents/${ID}`, PATTERNS);
  expect(Object.keys(sessionStorage)).toEqual([KEY]);
  expect(takeReturnPath(PATTERNS)).toBe(`/documents/${ID}`);
  expect(sessionStorage).toHaveLength(0);
  expect(takeReturnPath(PATTERNS)).toBeNull();
});

const FOREIGN = [
  "",
  "/",
  "//evil.test",
  "//evil.test/documents",
  "/\\evil.test",
  "\\\\evil.test",
  "https://evil.test/documents",
  ["javascript", "alert(1)"].join(":"),
  "/documents?text=CANARY-query",
  "/documents#CANARY-fragment",
  "/documents/",
  "/documents\n",
  " /documents",
  "/Documents",
  "/%64ocuments",
  "/documents%2F",
  `/documents%2F${ID}`,
  `/documents/%2F${ID}`,
  `/documents/${ID.toUpperCase()}`,
  `/documents/${ID}/`,
  `/documents/${ID}\n`,
  `/documents/${ID}/../..`,
  "/documents/..",
  "/documents/CANARY-name",
  "/api/auth/logout",
  "/TEST-unknown",
];

describe("a path that is not ours", () => {
  it.each(FOREIGN)("is not kept: %j", (path) => {
    keepReturnPath(path, PATTERNS);
    expect(sessionStorage).toHaveLength(0);
  });

  it.each(FOREIGN)("is deleted and not used: %j", (path) => {
    sessionStorage.setItem(KEY, path);
    expect(takeReturnPath(PATTERNS)).toBeNull();
    expect(sessionStorage).toHaveLength(0);
  });
});

it("a pattern takes the whole path only", () => {
  expect(isPathOf("/years/:id/return", `/years/${ID}/return`)).toBe(true);
  expect(isPathOf("/years/:id/return", `/years/${ID}`)).toBe(false);
  expect(isPathOf("/", "/")).toBe(true);
  expect(isPathOf("/", "/documents")).toBe(false);
});

describe("the reason for the welcome page", () => {
  it.each(["LOGIN_ENDED", "LOGGED_OUT", "ACCOUNT_DELETED"] as const)(
    "%s stays until it is dropped",
    (reason) => {
      keepStartReason(reason);
      expect(Object.keys(sessionStorage)).toEqual(["docvault.reason"]);
      expect(readStartReason()).toBe(reason);
      expect(readStartReason()).toBe(reason);
      dropStartReason();
      expect(sessionStorage).toHaveLength(0);
      expect(readStartReason()).toBeNull();
    },
  );

  it.each(["", "CANARY-reason", "logged_out", "LOGGED_OUT\n"])(
    "is only one of the list: %j",
    (stored) => {
      sessionStorage.setItem("docvault.reason", stored);
      expect(readStartReason()).toBeNull();
    },
  );
});

it("the new login of the page of the account is one of two words, and a logout drops it", () => {
  for (const stored of ["", "asked", "https://canary.invalid/"]) {
    sessionStorage.setItem("docvault.login", stored);
    expect(readNewLogin()).toBeNull();
  }
  for (const step of ["ASKED", "AWAY"] as const) {
    keepNewLogin(step);
    expect(readNewLogin()).toBe(step);
  }
  expect(Object.keys(sessionStorage)).toEqual(["docvault.login"]);
  dropReturnPath();
  expect(sessionStorage).toHaveLength(0);
});

it("the end of a deletion is one of two words, and not every logout drops it", () => {
  for (const stored of [
    "",
    "unknown",
    "CANARY-end",
    // Without a time or a mark, it would never end.
    "UNKNOWN",
    "RUNS",
    "UNKNOWN 1",
    "UNKNOWN 1 ",
    "UNKNOWN  TEST-mark",
    "UNKNOWN NaN TEST-mark",
    "UNKNOWN -1 TEST-mark",
    "CANARY 1 TEST-mark",
    "UNKNOWN 1 TEST-mark CANARY",
    "UNKNOWN 1 TEST-mark\n",
  ]) {
    sessionStorage.setItem("docvault.deletion", stored);
    expect(readDeletionEnd()).toBeNull();
  }
  // Nobody knows whose account it is.
  sessionStorage.clear();
  keepDeletionEnd("UNKNOWN", undefined);
  expect(sessionStorage).toHaveLength(0);
  for (const end of ["UNKNOWN", "RUNS"] as const) {
    keepDeletionEnd(end, "TEST-mark");
    expect(readDeletionEnd()).toBe(end);
  }
  expect(Object.keys(sessionStorage)).toEqual(["docvault.deletion"]);
  // A tab also does this when another tab has seen the end of the login first.
  dropReturnPath();
  expect(readDeletionEnd()).toBe("RUNS");
  dropDeletionEnd();
  expect(sessionStorage).toHaveLength(0);
});

describe("an answer for a login", () => {
  const MINUTE = 60_000;

  it.each([
    ["the same login, soon", "TEST-a", false, 4, "UNKNOWN"],
    ["the same login, when no request can come late", "TEST-a", false, 6, null],
    [
      "the same login, and the account is closing",
      "TEST-a",
      true,
      6,
      "UNKNOWN",
    ],
    ["another login", "TEST-b", true, 0, null],
  ] as const)("%s", (_name, mark, isClosing, minutes, left) => {
    vi.useFakeTimers({ toFake: ["Date"] });
    onTestFinished(() => void vi.useRealTimers());
    keepDeletionEnd("UNKNOWN", "TEST-a");
    vi.setSystemTime(Date.now() + minutes * MINUTE);
    dropOldDeletionEnd(mark, isClosing);
    expect(readDeletionEnd()).toBe(left);
  });

  it("whose account is not closing: a deletion that runs is not its own", () => {
    keepDeletionEnd("RUNS", "TEST-a");
    dropOldDeletionEnd("TEST-a", true);
    expect(readDeletionEnd()).toBe("RUNS");
    dropOldDeletionEnd("TEST-a", false);
    expect(readDeletionEnd()).toBeNull();
  });

  it("is needed to refuse a time in the future: before it, the clock of the device can be behind", () => {
    const later = String(Date.now() + 60 * MINUTE);
    sessionStorage.setItem("docvault.deletion", `UNKNOWN ${later} TEST-a`);
    expect(readDeletionEnd()).toBe("UNKNOWN");
    dropOldDeletionEnd("TEST-a", false);
    expect(readDeletionEnd()).toBeNull();
  });
});

it("the reason for the unlock page has its own name and list", () => {
  sessionStorage.setItem("docvault.lock", "CANARY-reason");
  expect(readLockReason()).toBeNull();
  keepLockReason("IDLE");
  expect(Object.keys(sessionStorage)).toEqual(["docvault.lock"]);
  expect(readStartReason()).toBeNull();
  expect(readLockReason()).toBe("IDLE");
  dropLockReason();
  expect(sessionStorage).toHaveLength(0);
});

it("works in a browser that refuses the storage", () => {
  const refuse = (): never => {
    throw new Error("TEST");
  };
  vi.stubGlobal("sessionStorage", {
    getItem: refuse,
    setItem: refuse,
    removeItem: refuse,
  });
  expect(() => {
    keepReturnPath("/documents", PATTERNS);
    keepStartReason("LOGGED_OUT");
    dropStartReason();
    keepLockReason("IDLE");
    dropLockReason();
    keepDeletionEnd("UNKNOWN", "TEST-mark");
    dropDeletionEnd();
  }).not.toThrow();
  expect(readDeletionEnd()).toBeNull();
  expect(takeReturnPath(PATTERNS)).toBeNull();
  expect(readStartReason()).toBeNull();
  expect(readLockReason()).toBeNull();
});

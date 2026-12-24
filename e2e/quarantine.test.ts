import { describe, expect, it } from "vitest";
import { quarantinedIn } from "./quarantine.ts";

const ENTRY = `- file: tests/a/TestSample.spec.ts
  title: "TEST (one): page"
  issue: owner/repo#1
  reason: TEST-reason
  until: 1970-01-01
`;

function isOut(name: string): boolean {
  return quarantinedIn(ENTRY).some((pattern) => pattern.test(name));
}

describe("quarantine.yaml", () => {
  it("can be empty", () => {
    expect(quarantinedIn("# TEST\n\n[]\n")).toEqual([]);
  });

  it("takes out the named test, with and without group and tags", () => {
    expect(isOut(" pr a/TestSample.spec.ts TEST (one): page")).toBe(true);
    expect(isOut(" pr a\\TestSample.spec.ts TEST (one): page")).toBe(true);
    expect(
      isOut(" pr a/TestSample.spec.ts group TEST (one): page @pr @x"),
    ).toBe(true);
  });

  it("takes out no other test", () => {
    expect(isOut(" pr a/TestSample.spec.ts TEST (one): page two")).toBe(false);
    expect(isOut(" pr a/TestSampleXspec.ts TEST (one): page")).toBe(false);
    expect(isOut(" pr b/a/TestSample.spec.ts TEST (one): page")).toBe(false);
  });

  it("reads several entries", () => {
    expect(quarantinedIn(ENTRY + ENTRY.replace("one", "two"))).toHaveLength(2);
  });

  it.each([
    ["another order", ENTRY.replace(/( {2}issue.*\n)( {2}reason.*\n)/, "$2$1")],
    ["a missing key", ENTRY.replace(/ {2}until.*\n/, "")],
    ["another key", `${ENTRY}  other: TEST\n`],
    ["a file outside of tests", ENTRY.replace("tests/", "self-test/")],
    ["an entry after the empty list", `[]\n${ENTRY}`],
  ])("refuses %s", (_title, yaml) => {
    expect(() => quarantinedIn(yaml)).toThrow("has not the form");
  });
});

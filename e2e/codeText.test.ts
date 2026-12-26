import { describe, expect, it } from "vitest";
import { hideCodes, isCode, secretOf } from "./fixtures/codeText.ts";

// V12 of part 01, section 21.2. Its secret counts from 0.
const CODE = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM";

describe("text of a vault code", () => {
  it("holds the bytes of the secret", () => {
    expect([...secretOf(CODE)]).toEqual([...Array(20).keys()]);
  });

  it("has 9 groups of 4 characters", () => {
    expect(isCode(CODE)).toBe(true);
    expect(isCode(CODE.slice(5))).toBe(false);
    expect(isCode(`${CODE} `)).toBe(false);
    expect(isCode("")).toBe(false);
  });

  it("does not stay in a text for a log", () => {
    const plain = CODE.replaceAll("-", "");
    expect(hideCodes(`TEST "${CODE}", ${plain}.`)).toBe(
      'TEST "(a vault code)", (a vault code).',
    );
    const mark = String.fromCharCode(27);
    for (let at = 1; at < CODE.length; at++) {
      const start = `${CODE.slice(0, at)}${mark}[7m`;
      expect(hideCodes(`${start}${CODE.slice(at)}${mark}[27m`)).toBe(
        "(a vault code)",
      );
    }
    const id = "00000000-0000-4000-8000-000000000001";
    expect(hideCodes(`TEST ${id}`)).toBe(`TEST ${id}`);
  });

  it("does not stay on a sheet that the test has not read", () => {
    const groups = CODE.slice(0, -5);
    const plain = groups.replaceAll("-", "");
    const spaced = groups.replaceAll("-", " ");
    for (const shown of [
      plain,
      groups,
      groups.replaceAll("-", "\n  "),
      spaced.replace("E209 ", "E209\n  "),
      spaced.replace("E209 ", "E209\\n"),
    ]) {
      expect(hideCodes(`TEST: ${shown}Check group: FVAM`)).toBe(
        "TEST: (a vault code)Check group: FVAM",
      );
    }
    for (const other of [
      "0123456789ABCDEFGHJKMNPQRSTVWXYZ",
      "TEST 00000000-0000-4000-8000-000000000001 TEST",
    ]) {
      expect(hideCodes(other)).toBe(other);
    }
  });

  it("does not stay in a text in pieces, if the test knows it", () => {
    const [start, end] = [CODE.slice(0, 22), CODE.slice(22)];
    const known = (text: string) => hideCodes(`TEST "${text}"`, [CODE]);
    for (const inside of ["\n   ", "\\n", " │\n│ ", "\\u001b[7m", "&#45;"]) {
      expect(known(start + inside + end)).toBe('TEST "(a vault code)"');
    }
    expect(known(CODE.toLowerCase())).toBe('TEST "(a vault code)"');
    expect(known(`${CODE.slice(0, 9)}...`)).toBe('TEST "(a vault code)..."');
    expect(known(`${start}??${end}`)).toBe('TEST "(a vault code)"');
    expect(known(`${start} other ${end}`)).toBe(
      'TEST "(a vault code) other (a vault code)"',
    );
    expect(known("TEST-nobody 000G-40R")).toBe('TEST "TEST-nobody 000G-40R"');
  });
});

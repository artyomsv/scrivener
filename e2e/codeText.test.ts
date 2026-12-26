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
    const coloured = `${CODE.slice(0, 7)}${mark}[7m${CODE.slice(7, 9)}${mark}[27m${CODE.slice(9)}`;
    expect(hideCodes(coloured)).toBe("(a vault code)");
    const id = "00000000-0000-4000-8000-000000000001";
    expect(hideCodes(`TEST ${id}`)).toBe(`TEST ${id}`);
  });
});

import { describe, expect, it } from "vitest";
import { oneTimeCode, wrongCode } from "./fixtures/oneTimeCode.ts";

// The key of RFC 6238, appendix B
const KEY = "12345678901234567890";

describe("one-time code", () => {
  // The last 6 digits of the values in the standard
  it.each([
    [59, "287082"],
    [1111111109, "081804"],
    [20000000000, "353130"],
  ])("is the one of the standard after %i seconds", (seconds, code) => {
    expect(oneTimeCode(KEY, seconds)).toBe(code);
  });

  it("changes after 30 seconds", () => {
    expect(oneTimeCode(KEY, 30)).toBe("287082");
    expect(oneTimeCode(KEY, 29)).not.toBe("287082");
    expect(oneTimeCode(KEY, 60)).not.toBe("287082");
  });

  it("has a wrong one that is not right in the next minute", () => {
    const wrong = wrongCode(KEY, 59);
    expect(wrong).toMatch(/^\d{6}$/);
    for (const later of [-30, 0, 30, 60, 90]) {
      expect(oneTimeCode(KEY, 59 + later)).not.toBe(wrong);
    }
  });
});

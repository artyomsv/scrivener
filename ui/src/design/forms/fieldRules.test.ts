import { describe, expect, it } from "vitest";
import {
  checkField,
  type FieldRules,
  type FieldValue,
  type FormRules,
  isUnsaved,
} from "./fieldRules";

interface One {
  field: FieldValue;
}
type Rules = Omit<FieldRules<FieldValue, One>, "label">;

function check(field: FieldValue, rules: Rules): string | undefined {
  return checkField<One>(
    "field",
    { field },
    { field: { label: "TEST", ...rules } },
  );
}

describe("the checks of the browser", () => {
  it.each<[title: string, FieldValue, Rules, string | undefined]>([
    ["an empty text", "", { required: true }, "required"],
    ["only spaces", " \n", { required: true }, "required"],
    ["no choice", null, { required: true }, "required"],
    ["no tick", false, { required: true }, "required"],
    ["an empty list", [], { required: true }, "required"],
    ["a text", "TEST", { required: true }, undefined],
    ["a tick", true, { required: true }, undefined],
    ["a list", ["TEST"], { required: true }, undefined],
    ["a longer text", "TEST", { maxLength: 3 }, "too_long"],
    ["the longest text", "TEST", { maxLength: 4 }, undefined],
    ["no number", "TEST", { range: {} }, "wrong_format"],
    ["a power", "1e3", { range: {} }, "wrong_format"],
    ["below the limit", "-0.01", { range: { min: 0 } }, "too_small"],
    ["the lower limit", "0", { range: { min: 0, max: 1 } }, undefined],
    ["the upper limit", "1.00", { range: { min: 0, max: 1 } }, undefined],
    ["above the limit", "1.01", { range: { max: 1 } }, "too_large"],
    ["an own rule", "TEST", { check: () => "not_allowed" }, "not_allowed"],
    ["nothing for an own rule", "", { check: () => "not_allowed" }, undefined],
    ["nothing for the limits", "", { range: { min: 1 } }, undefined],
  ])("%s", (_, value, rules, code) => {
    expect(check(value, rules)).toBe(code);
  });

  it("an own rule sees the other fields", () => {
    interface Years {
      from: string;
      to: string;
    }
    const rules: FormRules<Years> = {
      from: { label: "TEST from" },
      to: {
        label: "TEST to",
        check: (to, { from }) => (to < from ? "too_small" : undefined),
      },
    };
    expect(checkField("to", { from: "1970", to: "1969" }, rules)).toBe(
      "too_small",
    );
    expect(checkField("to", { from: "1970", to: "1970" }, rules)).toBe(
      undefined,
    );
  });
});

describe("unsaved input", () => {
  it.each<[title: string, FieldValue, FieldValue, boolean]>([
    ["the same text", "TEST", "TEST", false],
    ["another text", "TEST", "TEST 2", true],
    ["a tick", true, false, true],
    ["a first choice", "TEST", null, true],
    ["the same list in another order", ["a", "b"], ["b", "a"], false],
    ["another list", ["a"], ["b"], true],
    ["a longer list", ["a", "b"], ["a"], true],
  ])("%s", (_, field, saved, expected) => {
    const rules: FormRules<One> = { field: { label: "TEST" } };
    expect(isUnsaved<One>({ field }, { field: saved }, rules)).toBe(expected);
  });
});

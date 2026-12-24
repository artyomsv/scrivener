import { fireEvent, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { renderWithText } from "../../test/renderWithText";
import { Checkbox } from "./Checkbox";
import { ComboBox } from "./ComboBox";
import { MultiSelect } from "./MultiSelect";
import { RadioGroup } from "./RadioGroup";
import { Select } from "./Select";
import { Switch } from "./Switch";

// The browser test e2e/component-page/fields.spec.ts uses the same fields with the keyboard.

const LABEL = "TEST label";
const OPTIONS = [
  { value: "a", label: "TEST A", count: 1 },
  { value: "b", label: "TEST B", count: 2 },
];

describe("Checkbox", () => {
  it("changes, and the hint is no part of the name", async () => {
    const onChange = vi.fn();
    await renderWithText(
      <Checkbox label={LABEL} hint="TEST" checked onChange={onChange} />,
      "en",
    );
    const box = screen.getByRole<HTMLInputElement>("checkbox", {
      name: LABEL,
      description: "TEST",
    });
    expect(box.checked).toBe(true);
    fireEvent.click(box);
    expect(onChange).toHaveBeenLastCalledWith(false);
  });

  it("can stand for some of its things", async () => {
    await renderWithText(
      <Checkbox
        label={LABEL}
        indeterminate
        checked={false}
        onChange={vi.fn()}
      />,
      "en",
    );
    const box = screen.getByRole<HTMLInputElement>("checkbox");
    expect(box.indeterminate).toBe(true);
  });
});

it("Switch has its own role and changes", async () => {
  const onChange = vi.fn();
  await renderWithText(
    <Switch label={LABEL} hint="TEST" on={false} onChange={onChange} />,
    "en",
  );
  fireEvent.click(
    screen.getByRole("switch", { name: LABEL, description: "TEST" }),
  );
  expect(onChange).toHaveBeenLastCalledWith(true);
});

it("RadioGroup gives the chosen value and keeps one option off", async () => {
  const onChange = vi.fn();
  await renderWithText(
    <RadioGroup
      label={LABEL}
      options={[
        { value: "a", label: "TEST A", hint: "TEST" },
        { value: "b", label: "TEST B", disabled: true },
      ]}
      value={null}
      onChange={onChange}
    />,
    "en",
  );
  const [first, second] = screen.getAllByRole<HTMLInputElement>("radio");
  expect(second?.disabled).toBe(true);
  expect(first).toBe(
    screen.getByRole("radio", { name: "TEST A", description: "TEST" }),
  );
  if (first !== undefined) fireEvent.click(first);
  expect(onChange).toHaveBeenLastCalledWith("a");
});

describe("Select", () => {
  it.each([
    ["en", "Choose TEST label"],
    ["de", "Auswählen TEST label"],
  ] as const)("without a value says so in %s", async (language, name) => {
    await renderWithText(
      <Select
        label={LABEL}
        options={OPTIONS}
        value={null}
        onChange={vi.fn()}
      />,
      language,
    );
    expect(screen.getByRole("button", { name })).toBeDefined();
  });

  it("opens a list and gives the chosen value", async () => {
    const onChange = vi.fn();
    await renderWithText(
      <Select label={LABEL} options={OPTIONS} value="a" onChange={onChange} />,
      "en",
    );
    fireEvent.click(screen.getByRole("button", { name: "TEST A TEST label" }));
    expect(screen.getByRole("listbox", { name: LABEL })).toBeDefined();
    fireEvent.click(screen.getByRole("option", { name: /TEST B/ }));
    expect(onChange).toHaveBeenLastCalledWith("b");
    expect(screen.queryByRole("listbox")).toBeNull();
  });
});

it("MultiSelect names the number of its values, and the list stays open", async () => {
  const onChange = vi.fn();
  await renderWithText(
    <MultiSelect
      label={LABEL}
      options={OPTIONS}
      values={["a"]}
      onChange={onChange}
    />,
    "en",
  );
  fireEvent.click(screen.getByRole("button", { name: "TEST label (1)" }));
  const options = screen.getAllByRole("option");
  expect(options.map((each) => each.getAttribute("aria-selected"))).toEqual([
    "true",
    "false",
  ]);
  const [first, second] = options;
  if (second !== undefined) fireEvent.click(second);
  expect(onChange).toHaveBeenLastCalledWith(["a", "b"]);
  expect(screen.getByRole("listbox")).toBeDefined();
  // The last value can go too: then the filter is off.
  if (first !== undefined) fireEvent.click(first);
  expect(onChange).toHaveBeenLastCalledWith([]);
});

describe("ComboBox", () => {
  async function showComboBox(value: string) {
    const onChange = vi.fn();
    await renderWithText(
      <ComboBox
        label={LABEL}
        suggestions={["TEST Bank", "TEST Insurer"]}
        value={value}
        onChange={onChange}
      />,
      "de",
    );
    return { onChange, input: screen.getByRole("combobox", { name: LABEL }) };
  }

  it("takes a text that is not in the list", async () => {
    const { onChange, input } = await showComboBox("TEST other");
    input.focus();
    fireEvent.change(input, { target: { value: "TEST others" } });
    expect(onChange).toHaveBeenLastCalledWith("TEST others");
    onChange.mockClear();
    input.blur();
    expect(onChange).not.toHaveBeenCalled();
  });

  it("shows its suggestions and gives the chosen one", async () => {
    const { onChange } = await showComboBox("");
    fireEvent.click(
      screen.getByRole("button", { name: "Vorschläge zeigen TEST label" }),
    );
    expect(screen.getAllByRole("option")).toHaveLength(2);
    fireEvent.click(screen.getByRole("option", { name: "TEST Insurer" }));
    expect(onChange).toHaveBeenLastCalledWith("TEST Insurer");
  });
});

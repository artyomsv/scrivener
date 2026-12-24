import { fireEvent, screen } from "@testing-library/react";
import type { ReactElement } from "react";
import { describe, expect, it, vi } from "vitest";
import { LanguageProvider } from "../../i18n/LanguageProvider";
import { renderWithText } from "../../test/renderWithText";
import { Checkbox } from "./Checkbox";
import { ComboBox } from "./ComboBox";
import { MultiSelect } from "./MultiSelect";
import { RadioGroup } from "./RadioGroup";
import { SearchField } from "./SearchField";
import { Select } from "./Select";
import { TextArea } from "./TextArea";
import { TextField } from "./TextField";
import type { FieldProps } from "./useField";

const LABEL = "TEST label";
const OPTIONS = [
  { value: "a", label: "TEST A" },
  { value: "b", label: "TEST B" },
];

function ignore(): void {
  // This test changes no value.
}

const FIELDS: [
  title: string,
  role: string,
  field: (props: FieldProps) => ReactElement,
][] = [
  [
    "TextField",
    "textbox",
    (props) => <TextField {...props} value="" onChange={ignore} />,
  ],
  [
    "TextArea",
    "textbox",
    (props) => <TextArea {...props} value="" onChange={ignore} />,
  ],
  [
    "SearchField",
    "searchbox",
    (props) => <SearchField {...props} value="" onChange={ignore} />,
  ],
  [
    "ComboBox",
    "combobox",
    (props) => (
      <ComboBox {...props} suggestions={["TEST"]} value="" onChange={ignore} />
    ),
  ],
  [
    "Select",
    "button",
    (props) => (
      <Select {...props} options={OPTIONS} value="a" onChange={ignore} />
    ),
  ],
  [
    "MultiSelect",
    "button",
    (props) => (
      <MultiSelect {...props} options={OPTIONS} values={[]} onChange={ignore} />
    ),
  ],
  [
    "RadioGroup",
    "radiogroup",
    (props) => (
      <RadioGroup {...props} options={OPTIONS} value={null} onChange={ignore} />
    ),
  ],
  [
    "Checkbox",
    "checkbox",
    (props) => <Checkbox {...props} checked={false} onChange={ignore} />,
  ],
];
const TEXT_FIELDS = FIELDS.slice(0, 4);

describe.each(FIELDS)("%s", (_, role, field) => {
  // The name of a Select starts with its value.
  const name = /TEST label$/;

  it("has a visible label, which is its name", async () => {
    await renderWithText(field({ label: LABEL, labelLang: "de" }), "en");
    expect(screen.getByRole(role, { name })).toBeDefined();
    const [label] = screen.getAllByText(LABEL);
    expect(label?.lang).toBe("de");
    expect(label?.closest("[aria-hidden]")).toBeNull();
  });

  it("is read with its error and its hint", async () => {
    await renderWithText(
      field({ label: LABEL, error: "TEST error", hint: "TEST hint" }),
      "en",
    );
    const element = screen.getByRole(role, {
      name,
      description: "TEST error TEST hint",
    });
    // A button has no state "invalid", so the words must say it.
    expect(element.getAttribute("aria-invalid")).toBe(
      role === "button" ? null : "true",
    );
  });

  it("reads a hint that comes later, and is not wrong without an error", async () => {
    const { rerender } = await renderWithText(field({ label: LABEL }), "en");
    const element = screen.getByRole(role, { name });
    expect(element.getAttribute("aria-describedby")).toBeNull();
    expect(element.getAttribute("aria-invalid")).toBeNull();

    rerender(
      <LanguageProvider>
        {field({ label: LABEL, hint: "TEST later" })}
      </LanguageProvider>,
    );
    expect(
      screen.getByRole(role, { name, description: "TEST later" }),
    ).toBeDefined();
  });

  it("takes the ID for a link to it", async () => {
    await renderWithText(field({ label: LABEL, id: "TEST-id" }), "en");
    expect(screen.getByRole(role, { name }).id).toBe("TEST-id");
  });
});

it("a field without a label does not compile", () => {
  const planted: ReactElement[] = [
    // @ts-expect-error A placeholder is no label.
    <TextField key="a" placeholder="TEST" value="" onChange={ignore} />,
    // @ts-expect-error A box needs its words.
    <Checkbox key="b" checked onChange={ignore} />,
  ];
  expect(planted).toHaveLength(2);
});

describe("fields with text", () => {
  it.each(TEXT_FIELDS)("%s offers nothing later", async (_, role, field) => {
    await renderWithText(field({ label: LABEL }), "en");
    const element = screen.getByRole(role);
    expect(element.getAttribute("autocomplete")).toBe("off");
  });

  // The spell check of some browsers sends the typed text to the vendor of the browser.
  it.each(TEXT_FIELDS)("%s has no spell check", async (_, role, field) => {
    await renderWithText(field({ label: LABEL }), "en");
    expect(screen.getByRole(role).getAttribute("spellcheck")).toBe("false");
  });

  it.each(TEXT_FIELDS)(
    "%s says that it is needed or off",
    async (_, role, field) => {
      await renderWithText(
        field({ label: LABEL, required: true, disabled: true }),
        "en",
      );
      const element = screen.getByRole(role);
      expect(element.getAttribute("aria-required")).toBe("true");
      expect(element.hasAttribute("disabled")).toBe(true);
    },
  );

  it("the hidden list of a Select offers nothing later", async () => {
    const { container } = await renderWithText(
      <Select label={LABEL} options={OPTIONS} value="a" onChange={ignore} />,
      "en",
    );
    const hidden = container.querySelectorAll("select");
    expect(
      [...hidden].map((each) => each.getAttribute("autocomplete")),
    ).toEqual(["off"]);
  });

  it("give the typed text and the end of the input", async () => {
    const onChange = vi.fn();
    const onBlur = vi.fn();
    await renderWithText(
      <TextField label={LABEL} value="" onChange={onChange} onBlur={onBlur} />,
      "en",
    );
    const element = screen.getByRole("textbox");
    element.focus();
    fireEvent.change(element, { target: { value: "TEST" } });
    expect(onChange).toHaveBeenLastCalledWith("TEST");
    expect(onBlur).not.toHaveBeenCalled();
    element.blur();
    expect(onBlur).toHaveBeenCalledTimes(1);
  });
});

describe("a counter", () => {
  it.each([
    ["en", "TEST hint 4 of 3"],
    ["de", "TEST hint 4 von 3"],
  ] as const)(
    "in %s is read with the field, and a longer text stays",
    async (language, description) => {
      await renderWithText(
        <TextArea
          label={LABEL}
          hint="TEST hint"
          maxLength={3}
          value="TEST"
          onChange={ignore}
        />,
        language,
      );
      const element = screen.getByRole("textbox", { description });
      expect(element.hasAttribute("maxlength")).toBe(false);
    },
  );
});

describe("SearchField", () => {
  async function showSearch(value: string) {
    const onChange = vi.fn();
    const onSubmit = vi.fn();
    await renderWithText(
      <SearchField
        label={LABEL}
        value={value}
        onChange={onChange}
        onSubmit={onSubmit}
      />,
      "de",
    );
    return { onChange, onSubmit };
  }

  it("is cleared by its button and by Escape", async () => {
    const { onChange } = await showSearch("TEST");
    fireEvent.click(screen.getByRole("button", { name: "Suche leeren" }));
    expect(onChange).toHaveBeenLastCalledWith("");
    expect(document.activeElement).toBe(screen.getByRole("searchbox"));

    onChange.mockClear();
    fireEvent.keyDown(screen.getByRole("searchbox"), { key: "Escape" });
    expect(onChange).toHaveBeenLastCalledWith("");
  });

  it("starts the search with Enter", async () => {
    const { onSubmit } = await showSearch("TEST");
    fireEvent.keyDown(screen.getByRole("searchbox"), { key: "Enter" });
    expect(onSubmit).toHaveBeenLastCalledWith("TEST");
  });

  it("without a text has no button", async () => {
    await showSearch("");
    expect(screen.queryByRole("button")).toBeNull();
  });
});

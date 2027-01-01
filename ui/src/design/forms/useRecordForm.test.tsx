import { act, fireEvent, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { renderWithText } from "../../test/renderWithText";
import { watchConsole } from "../../test/watchConsole";
import { RadioGroup } from "../primitives/RadioGroup";
import { TextField } from "../primitives/TextField";
import { RecordForm } from "./RecordForm";
import { SaveButton } from "./SaveButton";
import {
  type FormRequest,
  type RecordFormOptions,
  useRecordForm,
} from "./useRecordForm";

interface Note {
  label: string;
  text: string;
  person: string | null;
}
type Request = FormRequest<Note>;
type Options = Partial<RecordFormOptions<Note, unknown>>;

const VALUES: Note = { label: "TEST label", text: "", person: "a" };
const PERSONS = [
  { value: "a", label: "TEST A" },
  { value: "b", label: "TEST B" },
];
const UUID = /^[\da-f]{8}(-[\da-f]{4}){3}-[\da-f]{12}$/;

const save = vi.fn<(request: Request) => Promise<unknown>>();
const go = vi.fn();

function Page(options: Options) {
  const form = useRecordForm<Note, unknown>({
    record: { values: VALUES, version: 3 },
    fields: {
      label: { label: "Label", required: true, maxLength: 12 },
      text: { label: "Text" },
      person: { label: "Person" },
    },
    save,
    ...options,
  });
  return (
    <main>
      <RecordForm form={form}>
        <TextField {...form.input("label")} />
        <TextField {...form.input("text")} />
        <RadioGroup {...form.input("person")} options={PERSONS} />
      </RecordForm>
      <SaveButton form={form} />
      <button
        type="button"
        onClick={() => {
          form.leave(go);
        }}
      >
        TEST leave
      </button>
      <p>{form.isUnsaved ? "TEST unsaved" : "TEST same"}</p>
    </main>
  );
}

function show(options: Options = {}) {
  save.mockReset();
  save.mockResolvedValue(null);
  go.mockReset();
  return renderWithText(<Page {...options} />, "en");
}

function field(name: string): HTMLInputElement {
  return screen.getByRole<HTMLInputElement>("textbox", { name });
}

function type(name: string, value: string): void {
  fireEvent.change(field(name), { target: { value } });
}

function leaveField(name: string): void {
  act(() => {
    field(name).focus();
    field(name).blur();
  });
}

function saveButton(): HTMLElement {
  return screen.getByRole("button", { name: /^Sav/ });
}

/** All promises of the answer have their turn before it. */
function nextTask(): Promise<void> {
  return new Promise((resolve) => {
    setTimeout(resolve, 0);
  });
}

/** Lets the answer arrive too. */
async function submit(): Promise<void> {
  await act(async () => {
    fireEvent.click(saveButton());
    await nextTask();
  });
}

function requests(): Request[] {
  return save.mock.calls.map(([request]) => request);
}

/** True if the browser would ask before a reload. */
function browserAsks(): boolean {
  return !window.dispatchEvent(new Event("beforeunload", { cancelable: true }));
}

function refuse(code: string, name: string): object {
  return { code: "invalid_field", fields: [{ name, code }] };
}

describe("unsaved input", () => {
  it("is there while a value differs from the record", async () => {
    await show();
    expect(screen.getByText("TEST same")).toBeDefined();
    type("Label", "TEST other");
    expect(screen.getByText("TEST unsaved")).toBeDefined();
    type("Label", "TEST label");
    expect(screen.getByText("TEST same")).toBeDefined();
  });

  it("is saved after a good answer, with the version of the answer", async () => {
    const values = { ...VALUES, label: "TEST server" };
    await show({ recordOf: () => ({ values, version: 4 }) });
    type("Label", "TEST other");
    await submit();
    expect(screen.getByText("TEST same")).toBeDefined();
    expect(field("Label").value).toBe("TEST server");
    await submit();
    expect(requests().map(({ version }) => version)).toEqual([3, 4]);
  });
});

describe("the checks", () => {
  it("speak after the field, not while a person types", async () => {
    await show();
    act(() => {
      field("Label").focus();
    });
    type("Label", "TEST longer text");
    expect(field("Label").getAttribute("aria-invalid")).toBeNull();
    leaveField("Label");
    expect(field("Label").getAttribute("aria-invalid")).toBe("true");
    expect(
      screen.getByRole("textbox", { description: "This text is too long." }),
    ).toBe(field("Label"));
    type("Label", "TEST longer tex");
    expect(field("Label").getAttribute("aria-invalid")).toBeNull();
    expect(screen.queryByRole("group", { name: /./ })).toBeNull();
  });

  it("wait for the end of a press, so no button moves away under it", async () => {
    await show();
    type("Label", "");
    fireEvent.pointerDown(saveButton());
    leaveField("Label");
    expect(field("Label").getAttribute("aria-invalid")).toBeNull();
    await act(async () => {
      fireEvent.pointerUp(saveButton());
      await nextTask();
    });
    expect(field("Label").getAttribute("aria-invalid")).toBe("true");
  });

  it("look at the newest value when they come late", async () => {
    await show();
    type("Label", "");
    fireEvent.pointerDown(saveButton());
    leaveField("Label");
    type("Label", "TEST new");
    await act(async () => {
      fireEvent.pointerUp(saveButton());
      await nextTask();
    });
    expect(field("Label").getAttribute("aria-invalid")).toBeNull();
  });

  it("stop the submit, and the summary gets the focus", async () => {
    await show();
    type("Label", "");
    type("Text", "TEST text");
    await submit();
    expect(save).not.toHaveBeenCalled();
    const summary = screen.getByRole("group", {
      name: "Check the marked fields.",
    });
    expect(document.activeElement).toBe(summary);
    expect(summary.textContent).toContain("Label: Fill in this field.");
    expect(field("Text").value).toBe("TEST text");

    fireEvent.click(screen.getByRole("link", { name: "Label" }));
    expect(document.activeElement).toBe(field("Label"));
    await submit();
    expect(document.activeElement).toBe(summary);
  });
});

describe("NFR-68: a refusal of the server", () => {
  it("goes to its field by the name, and the input stays", async () => {
    await show();
    save.mockRejectedValueOnce(refuse("not_allowed", "label"));
    type("Label", "TEST other");
    await submit();
    expect(document.activeElement).toBe(
      screen.getByRole("group", { name: "Check the marked fields." }),
    );
    expect(
      screen.getByRole("textbox", {
        description: "This entry is not possible here.",
      }),
    ).toBe(field("Label"));
    expect(field("Label").value).toBe("TEST other");

    // The error is about this value, also when the person only looks at the field.
    leaveField("Label");
    expect(field("Label").getAttribute("aria-invalid")).toBe("true");
    type("Label", "TEST third");
    leaveField("Label");
    expect(field("Label").getAttribute("aria-invalid")).toBeNull();
  });

  it("with an unknown name goes to the summary, without a link", async () => {
    await show();
    save.mockRejectedValueOnce(refuse("too_small", "TEST-unknown"));
    await submit();
    const summary = screen.getByRole("group", {
      name: "The server refused an entry.",
    });
    expect(document.activeElement).toBe(summary);
    expect(summary.textContent).toContain(
      "TEST-unknown: This value is too small.",
    );
    expect(screen.queryByRole("link")).toBeNull();
  });

  it("a link to radio buttons goes to the chosen one", async () => {
    await show();
    save.mockRejectedValueOnce(refuse("not_allowed", "person"));
    await submit();
    fireEvent.click(screen.getByRole("link", { name: "Person" }));
    expect(document.activeElement).toBe(
      screen.getByRole("radio", { name: "TEST A" }),
    );
  });

  it.each<[title: string, fault: unknown, sentence: RegExp]>([
    ["a lost connection", { code: "network" }, /^The server cannot be reached/],
    ["an unknown code", { code: "test_code" }, /^Something went wrong/],
    ["an error of the code", new Error("CANARY-text"), /^Something went wrong/],
  ])("%s has its sentence", async (_, fault, sentence) => {
    const lines = watchConsole();
    const { container } = await show();
    save.mockRejectedValueOnce(fault);
    await submit();
    expect(document.activeElement).toBe(
      screen.getByRole("group", { name: sentence }),
    );
    expect(container.textContent).not.toContain("CANARY-");
    expect(lines).toEqual([]);
  });

  it("an error before the call does not leave the form locked", async () => {
    await show();
    save.mockImplementationOnce(() => {
      throw new Error("CANARY-text");
    });
    await submit();
    expect(document.activeElement).toBe(
      screen.getByRole("group", { name: /^Something went wrong/ }),
    );
    expect(field("Label").closest("fieldset")?.disabled).toBe(false);
    await submit();
    expect(save).toHaveBeenCalledTimes(2);
  });

  it("a stopped call shows nothing, and the form works again", async () => {
    await show();
    save.mockRejectedValueOnce(new DOMException("TEST", "AbortError"));
    await submit();
    expect(screen.queryByRole("group", { name: /./ })).toBeNull();
    await submit();
    expect(save).toHaveBeenCalledTimes(2);
  });
});

describe("while the form is saved", () => {
  it("it is locked, and a double click sends one call", async () => {
    await show();
    let end = (): void => undefined;
    save.mockImplementationOnce(
      () =>
        new Promise<null>((resolve) => {
          end = () => {
            resolve(null);
          };
        }),
    );
    await submit();
    await submit();
    expect(save).toHaveBeenCalledOnce();
    expect(saveButton().textContent).toContain("Saving...");
    expect(field("Label").closest("fieldset")?.disabled).toBe(true);
    await act(async () => {
      end();
      await nextTask();
    });
    expect(saveButton().textContent).toBe("Save");
    expect(field("Label").closest("fieldset")?.disabled).toBe(false);
  });

  it("the key stays the same until an answer is good", async () => {
    await show();
    save.mockRejectedValueOnce({ code: "network" });
    await submit();
    await submit();
    await submit();
    const [lost, again, next] = requests().map((each) => each.idempotencyKey);
    expect(lost).toMatch(UUID);
    expect(again).toBe(lost);
    expect(next).toMatch(UUID);
    expect(next).not.toBe(lost);
  });
});

describe("leaving", () => {
  it("goes at once without unsaved input", async () => {
    await show();
    fireEvent.click(screen.getByText("TEST leave"));
    expect(go).toHaveBeenCalledOnce();
    expect(browserAsks()).toBe(false);
  });

  it("asks with unsaved input, and staying changes nothing", async () => {
    await show();
    type("Label", "TEST other");
    expect(browserAsks()).toBe(true);
    fireEvent.click(screen.getByText("TEST leave"));
    expect(
      screen.getByRole("dialog", { name: "Leave without saving?" }),
    ).toBeDefined();
    fireEvent.click(screen.getByRole("button", { name: "Stay here" }));
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(go).not.toHaveBeenCalled();
    expect(field("Label").value).toBe("TEST other");
  });

  it("asks only once, also when the way out loads a page", async () => {
    await show();
    type("Label", "TEST other");
    const asked: boolean[] = [];
    go.mockImplementation(() => {
      asked.push(browserAsks());
    });
    fireEvent.click(screen.getByText("TEST leave"));
    fireEvent.click(screen.getByRole("button", { name: "Leave" }));
    expect(asked).toEqual([false]);
  });

  it("does not ask after the save", async () => {
    const asked: boolean[] = [];
    await show({
      onSaved: () => {
        asked.push(browserAsks());
      },
    });
    type("Label", "TEST other");
    await submit();
    expect(asked).toEqual([false]);
  });

  it("waits for the answer of a save, and then goes without a question", async () => {
    await show();
    type("Label", "TEST other");
    const { promise, resolve } = Promise.withResolvers<null>();
    save.mockReturnValueOnce(promise);
    await submit();
    fireEvent.click(screen.getByText("TEST leave"));
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(go).not.toHaveBeenCalled();
    const sentence = "This is saved first. Then you go on.";
    expect(screen.getByText(sentence)).toBeDefined();
    await act(async () => {
      resolve(null);
      await nextTask();
    });
    expect(screen.queryByText(sentence)).toBeNull();
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(go).toHaveBeenCalledOnce();
  });

  it("asks after a save that was refused", async () => {
    await show();
    type("Label", "TEST other");
    const { promise, reject } = Promise.withResolvers<null>();
    save.mockReturnValueOnce(promise);
    await submit();
    fireEvent.click(screen.getByText("TEST leave"));
    await act(async () => {
      reject(Object.assign(new Error("TEST"), { code: "network" }));
      await nextTask();
    });
    expect(go).not.toHaveBeenCalled();
    screen.getByRole("dialog", { name: "Leave without saving?" });
    fireEvent.click(screen.getByRole("button", { name: "Leave" }));
    expect(go).toHaveBeenCalledOnce();
  });

  it("a lock takes the form away and does not ask", async () => {
    const onSaved = vi.fn();
    const { unmount } = await show({ onSaved });
    type("Label", "TEST other");
    await act(async () => {
      fireEvent.click(saveButton());
      unmount();
      await nextTask();
    });
    expect(browserAsks()).toBe(false);
    expect(onSaved).not.toHaveBeenCalled();
  });
});

it("NFR-67: writes nothing to the storage of the browser", async () => {
  const store = vi.spyOn(Storage.prototype, "setItem");
  const { unmount } = await show();
  type("Label", "CANARY-text");
  leaveField("Label");
  save.mockRejectedValueOnce(refuse("not_allowed", "label"));
  await submit();
  await submit();
  unmount();
  expect(requests()[0]?.values.label).toBe("CANARY-text");
  expect(store).not.toHaveBeenCalled();
  expect(window.location.href).not.toContain("CANARY-");
  expect(window.history.state).toBeNull();
});

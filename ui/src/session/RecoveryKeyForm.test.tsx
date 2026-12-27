import { fireEvent, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { Language } from "../i18n/language";
import { isHeldByReact } from "../test/heldByReact";
import { renderWithText } from "../test/renderWithText";
import { RecoveryKeyForm } from "./RecoveryKeyForm";
import { sendUnlockKey } from "./unlockKey";
import type { RecoveryKeyUse } from "./recoveryKey";
import type { CheckStarter } from "./vaultCode";

vi.mock("./unlockKey", () => ({ sendUnlockKey: vi.fn() }));

// V10 and V12 of part 01, section 21.2. The secret counts from 0, so nobody can use it.
const FORM = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK";
const VAULT_CODE = `${FORM}-FVAM`;
const RECOVERY_KEY = `${FORM}-PKBN`;
const EMPTY = Array(9).fill("");

const startCheck = vi.fn<CheckStarter>();
const onPassed = vi.fn();
const onStopped = vi.fn();

beforeEach(() => {
  startCheck
    .mockReset()
    .mockResolvedValue({ checkId: "TEST-check", vaultId: "TEST-vault" });
  onPassed.mockReset();
  onStopped.mockReset();
  vi.mocked(sendUnlockKey).mockReset().mockResolvedValue("TEST answer");
});

function show(language: Language = "en", use: RecoveryKeyUse = "TEST") {
  return renderWithText(
    <RecoveryKeyForm
      use={use}
      submitLabel="TEST go"
      busyLabel="TEST busy"
      startCheck={startCheck}
      onPassed={onPassed}
      onStopped={onStopped}
      faultText={() => "TEST fault"}
      isBlocked={false}
    />,
    language,
  );
}

function fields(): HTMLInputElement[] {
  return screen.getAllByRole("textbox");
}

/** Counted from 1, as on the page. */
function field(number: number): HTMLInputElement {
  const found = fields()[number - 1];
  if (found === undefined) throw new Error("No field");
  return found;
}

function values(): string[] {
  return fields().map(({ value }) => value);
}

function invalid(): number[] {
  return fields().flatMap((each, index) =>
    each.getAttribute("aria-invalid") === "true" ? [index + 1] : [],
  );
}

function type(number: number, value: string): void {
  fireEvent.input(field(number), { target: { value } });
}

function paste(number: number, text: string): void {
  fireEvent.paste(field(number), { clipboardData: { getData: () => text } });
}

function typeAll(key: string): void {
  key.split("-").forEach((group, index) => {
    type(index + 1, group);
  });
}

function submit(): void {
  fireEvent.click(screen.getByRole("button", { name: "TEST go" }));
}

describe("the fields", () => {
  it("have a name each, and no password app knows them", async () => {
    await show();
    screen.getByRole("group", { name: "Recovery key" });
    expect(fields()).toHaveLength(9);
    screen.getByRole("textbox", { name: "Group 1 of 9" });
    screen.getByRole("textbox", { name: "Check group, group 9 of 9" });
    for (const each of fields()) {
      expect(each.autocomplete).toBe("off");
      expect(each.name).toBe("");
    }
  });

  it("go on after 4 characters, and back with Backspace in an empty one", async () => {
    await show();
    field(1).focus();
    type(1, "000");
    expect(document.activeElement).toBe(field(1));
    type(1, "000g");
    expect(document.activeElement).toBe(field(2));
    type(2, "4 -");
    expect(field(2).value).toBe("4");

    fireEvent.keyDown(field(2), { key: "Backspace" });
    expect(document.activeElement).toBe(field(2));
    type(2, "");
    fireEvent.keyDown(field(2), { key: "Backspace" });
    expect(document.activeElement).toBe(field(1));
    expect(field(1).value).toBe("000g");
    fireEvent.keyDown(field(1), { key: "Backspace" });
    expect(document.activeElement).toBe(field(1));
  });

  // Hyphen, the hyphen that keeps a line together, en dash, em dash, minus, soft hyphen, invisible space.
  it.each(["-", "\u2011", "\u2013", "\u2014", "\u2212", "\u00AD", "\u200B"])(
    "give no place to a typed dash: %j",
    async (dash) => {
      await show();
      field(1).focus();
      type(1, `00${dash}0`);
      expect(field(1).value).toBe("000");
      expect(document.activeElement).toBe(field(1));
      type(1, "000g");
      expect(document.activeElement).toBe(field(2));
    },
  );

  it("stay as they are while a phone keyboard builds a word", async () => {
    await show();
    field(1).focus();
    fireEvent.input(field(1), {
      target: { value: "00-" },
      isComposing: true,
    });
    expect(field(1).value).toBe("00-");
    fireEvent.compositionEnd(field(1));
    expect(field(1).value).toBe("00");

    fireEvent.input(field(1), {
      target: { value: "000g" },
      isComposing: true,
    });
    expect(document.activeElement).toBe(field(2));
  });

  it("go on at the end of a word when 4 characters stay", async () => {
    await show();
    field(1).focus();
    fireEvent.input(field(1), {
      target: { value: "00-0g" },
      isComposing: true,
    });
    expect(document.activeElement).toBe(field(1));
    fireEvent.compositionEnd(field(1));
    expect(field(1).value).toBe("000g");
    expect(document.activeElement).toBe(field(2));
  });

  it("are marked by the characters that count", async () => {
    await show();
    typeAll(RECOVERY_KEY);
    fireEvent.input(field(1), {
      target: { value: "00-0" },
      isComposing: true,
    });
    submit();
    await waitFor(() => {
      expect(invalid()).toEqual([1]);
    });
  });

  it("take a part of a group at the cursor", async () => {
    await show();
    type(1, "ad");
    field(1).focus();
    field(1).setSelectionRange(1, 1);
    paste(1, "b-c");
    expect(field(1).value).toBe("aBCd");
    expect(field(1).selectionStart).toBe(3);
    expect(document.activeElement).toBe(field(1));
    // Selected text goes away, as in each field.
    field(1).setSelectionRange(2, 4);
    paste(1, "EF");
    expect(field(1).value).toBe("aBEF");
    expect(document.activeElement).toBe(field(2));
  });

  it.each([RECOVERY_KEY, RECOVERY_KEY.toLowerCase().replaceAll("-", " ")])(
    "take a full key in any field",
    async (key) => {
      await show();
      paste(5, key);
      expect(values().join("-") === RECOVERY_KEY).toBe(true);
      expect(document.activeElement).toBe(field(9));
    },
  );

  it("take a part of a key from the field on", async () => {
    await show();
    paste(3, "0M30 E2");
    expect(values()).toEqual(["", "", "0M30", "E2", "", "", "", "", ""]);
    expect(document.activeElement).toBe(field(4));
  });

  it.each(["", " - \n"])(
    "stay as they are when nothing is pasted",
    async (nothing) => {
      await show();
      type(3, "0M");
      field(3).focus();
      paste(3, nothing);
      expect(values()).toEqual(["", "", "0M", "", "", "", "", "", ""]);
      expect(document.activeElement).toBe(field(3));
    },
  );
});

describe("T-VCO-04 a mistake stops before the check", () => {
  const all = [1, 2, 3, 4, 5, 6, 7, 8, 9];
  it.each<[string, (key: string) => string, string, number[]]>([
    ["nothing", () => "", "Enter the recovery key.", all],
    [
      "a wrong character behind a short group",
      (key) => key.replace("40R4", "40").replace("0M30", "0M3U"),
      "Group 3 has a wrong character.",
      [3],
    ],
    [
      "a wrong character in the check group",
      (key) => key.replace("PKBN", "PKBU"),
      "The check group has a wrong character.",
      [9],
    ],
    [
      "a short group",
      (key) => key.replace("40R4", "40R"),
      "1 character is missing. The key has 36 characters.",
      [2],
    ],
    [
      "an empty group in the middle",
      (key) => key.replace("40R4", ""),
      "4 characters are missing. The key has 36 characters.",
      [2],
    ],
    [
      "no check group",
      () => `${FORM}-`,
      "The check group is missing: the last 4 characters.",
      [9],
    ],
    [
      "a typing error",
      (key) => key.replace("E209", "E208"),
      "One of the groups has a typing error. Compare each group with the paper.",
      all,
    ],
  ])("%s", async (_title, change, sentence, wrong) => {
    await show();
    const typed = change(RECOVERY_KEY);
    typeAll(typed);
    submit();
    await screen.findByText(sentence);
    expect(invalid()).toEqual(wrong);
    await waitFor(() => {
      expect(document.activeElement).toBe(field(wrong[0] ?? 0));
    });
    // The person compares the groups with the paper.
    expect(
      values()
        .filter((each) => each !== "")
        .join("-"),
    ).toBe(
      typed
        .split("-")
        .filter((each) => each !== "")
        .join("-"),
    );
    expect(startCheck).not.toHaveBeenCalled();
    expect(onStopped).toHaveBeenCalledOnce();

    type(1, "0");
    expect(screen.queryByText(sentence)).toBeNull();
    expect(invalid()).toEqual([]);
  });

  it("the vault code does not stay in the fields", async () => {
    await show();
    typeAll(VAULT_CODE);
    submit();
    await screen.findByText("This is your vault code, not your recovery key.");
    // Not toEqual: a red test would print the code.
    expect(values().every((each) => each === "")).toBe(true);
    await waitFor(() => {
      expect(document.activeElement).toBe(field(1));
    });
    expect(startCheck).not.toHaveBeenCalled();
    expect(onStopped).toHaveBeenCalledOnce();
  });

  it("a pasted text that is too long", async () => {
    await show();
    paste(1, `${RECOVERY_KEY}00`);
    submit();
    await screen.findByText(
      "2 characters too many. The key has 36 characters.",
    );
    expect(startCheck).not.toHaveBeenCalled();
  });
});

it("T-VCO-04 a typing error stops an unlock before the check too", async () => {
  await show("en", "UNLOCK");
  typeAll(RECOVERY_KEY.replace("E209", "E208"));
  submit();
  await screen.findByText(/^One of the groups has a typing error\./);
  expect(startCheck).not.toHaveBeenCalled();
  expect(onStopped).toHaveBeenCalledOnce();
});

it("T-VCO-04 an unlock goes on with a vault code, and it does not stay in the fields", async () => {
  await show("en", "UNLOCK");
  typeAll(VAULT_CODE);
  submit();
  await waitFor(() => {
    expect(onPassed).toHaveBeenCalledOnce();
  });
  expect(startCheck.mock.calls).toEqual([["VAULT_CODE"]]);
  expect(values().every((each) => each === "")).toBe(true);
});

it("empties the fields as soon as the check starts", async () => {
  await show();
  typeAll(RECOVERY_KEY);
  submit();
  await waitFor(() => {
    expect(startCheck).toHaveBeenCalledOnce();
  });
  expect(values()).toEqual(EMPTY);
  await waitFor(() => {
    expect(onPassed).toHaveBeenCalledOnce();
  });
  expect(onStopped).not.toHaveBeenCalled();
});

it("starts one check for two submits, and shows the sentence of a fault", async () => {
  startCheck.mockRejectedValueOnce(new Error("TEST"));
  await show();
  typeAll(RECOVERY_KEY);
  submit();
  const { form } = field(1);
  if (form === null) throw new Error("No form");
  fireEvent.submit(form);
  await screen.findByText("TEST fault");
  expect(startCheck).toHaveBeenCalledOnce();
  expect(invalid()).toEqual([]);
  expect(values()).toEqual(EMPTY);
});

it("T-VCO-12 React never has a group of the key", async () => {
  const { container } = await show();
  typeAll(RECOVERY_KEY.replace("E209", "E208"));
  submit();
  await screen.findByText(/^One of the groups/);
  const page = new XMLSerializer().serializeToString(document);
  for (const group of FORM.split("-").filter((each) => each !== "E209")) {
    expect(isHeldByReact(container, group)).toBe(false);
    expect(page.includes(group)).toBe(false);
  }
});

it("has all texts in German", async () => {
  const { container } = await show("de");
  submit();
  await screen.findByText("Geben Sie den Wiederherstellungsschlüssel ein.");
  expect(container.textContent).not.toMatch(/(recovery_key|vault_code)\./);
});

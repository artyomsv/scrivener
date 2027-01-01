import { fireEvent, screen, waitFor } from "@testing-library/react";
import { createRef, type ReactElement, useState } from "react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { Language } from "../i18n/language";
import { isHeldByReact } from "../test/heldByReact";
import { renderWithText } from "../test/renderWithText";
import { watchConsole } from "../test/watchConsole";
import { sendUnlockKey } from "./unlockKey";
import type { CheckStarter } from "./vaultCode";
import {
  type CodeToSave,
  VaultCodeForm,
  type VaultCodeFormProps,
} from "./VaultCodeForm";

vi.mock("./unlockKey", () => ({ sendUnlockKey: vi.fn() }));

// V10 and V12 of part 01, section 21.2. The secret counts from 0, so nobody can use it.
const FORM = "000G-40R4-0M30-E209-185G-R38E-1W81-24GK";
const VAULT_CODE = `${FORM}-FVAM`;
const RECOVERY_KEY = `${FORM}-PKBN`;

const startCheck = vi.fn<CheckStarter>();
const onPassed = vi.fn();
const onStopped = vi.fn();
const COMMON = {
  appName: "TEST app",
  submitLabel: "TEST go",
  busyLabel: "TEST busy",
  startCheck,
  onPassed,
  onStopped,
  faultText: () => "TEST fault",
};

beforeEach(() => {
  startCheck
    .mockReset()
    .mockResolvedValue({ checkId: "TEST-check", vaultId: "TEST-vault" });
  onPassed.mockReset();
  onStopped.mockReset();
  vi.mocked(sendUnlockKey).mockReset().mockResolvedValue("TEST answer");
});

function show(
  props: Partial<VaultCodeFormProps> = {},
  language: Language = "en",
) {
  const all = { use: "UNLOCK", ...COMMON, ...props } as VaultCodeFormProps;
  return renderWithText(<VaultCodeForm {...all} />, language);
}

function field(label = "Vault code"): HTMLInputElement {
  return screen.getByLabelText(label);
}

function submit(): void {
  fireEvent.click(screen.getByRole("button", { name: "TEST go" }));
}

function enter(code: string): void {
  fireEvent.input(field(), { target: { value: code } });
  submit();
}

function pageText(): string {
  return new XMLSerializer().serializeToString(document);
}

describe("T-VCO-07 the fields that a password app needs", () => {
  it.each([
    ["SAVE", "New vault code", "new-password"],
    ["TEST", "Vault code", "current-password"],
    ["UNLOCK", "Vault code", "current-password"],
  ] as const)("%s", async (use, label, autoComplete) => {
    await show({ use });
    const code = field(label);
    expect(code.form?.method).toBe("post");
    expect(
      code.form?.contains(screen.getByRole("button", { name: "TEST go" })),
    ).toBe(true);
    expect(code.type).toBe("password");
    expect(code.value).toBe("");
    // The person can choose no own code: a new one is only shown.
    expect(code.readOnly).toBe(use === "SAVE");
    expect(code.getAttribute("autocomplete")).toBe(autoComplete);
    expect(code.getAttribute("spellcheck")).toBe("false");
    expect(code.getAttribute("autocapitalize")).toBe("characters");
    // "maxlength" would cut a code with hyphens. A "name" would send the code without our script.
    expect(code.hasAttribute("maxlength")).toBe(false);
    expect(code.hasAttribute("name")).toBe(false);

    const name = field("User name");
    expect(name.value).toBe("TEST app vault");
    expect(name.readOnly).toBe(true);
    expect(name.getAttribute("autocomplete")).toBe("username");
  });

  it("keeps the user name in German", async () => {
    await show({}, "de");
    expect(field("Benutzername").value).toBe("TEST app vault");
    expect(field("Tresorcode").type).toBe("password");
  });

  it.each([
    [
      "en",
      "For your password app",
      "It is the same code. A password app can save it from here.",
    ],
    [
      "de",
      "Für Ihre Passwort-App",
      "Es ist derselbe Code. Eine Passwort-App kann ihn von hier speichern.",
    ],
  ] as const)(
    "say why a new code stands there twice: %s",
    async (language, title, sentence) => {
      await show({ use: "SAVE" }, language);
      screen.getByRole("heading", { name: title });
      screen.getByText(sentence);
      // The sheet above shows the code, so only "TEST go" is there.
      expect(screen.getAllByRole("button")).toHaveLength(1);
    },
  );

  it("say nothing about a second code where none is shown", async () => {
    await show();
    expect(screen.queryByRole("heading")).toBeNull();
    screen.getByRole("button", { name: "Show the vault code" });
  });

  it("shows the text and hides it again before the check", async () => {
    await show();
    fireEvent.click(
      screen.getByRole("button", { name: "Show the vault code" }),
    );
    expect(field().type).toBe("text");
    fireEvent.click(
      screen.getByRole("button", { name: "Hide the vault code" }),
    );
    expect(field().type).toBe("password");

    fireEvent.click(
      screen.getByRole("button", { name: "Show the vault code" }),
    );
    enter(VAULT_CODE);
    expect(field().type).toBe("password");
    await waitFor(() => {
      expect(onPassed).toHaveBeenCalledOnce();
    });
  });
});

it("empties the field at once and gives only the answer to the page", async () => {
  await show();
  enter(VAULT_CODE);
  expect(field().value).toBe("");
  expect(field().disabled).toBe(true);
  await waitFor(() => {
    expect(onPassed.mock.calls).toEqual([["VAULT_CODE", "TEST answer"]]);
  });
  expect(onStopped).not.toHaveBeenCalled();
  expect(field().disabled).toBe(false);
});

it("starts one check for two submits", async () => {
  await show();
  enter(VAULT_CODE);
  const { form } = field();
  if (form === null) throw new Error("No form");
  fireEvent.submit(form);
  await waitFor(() => {
    expect(onPassed).toHaveBeenCalledOnce();
  });
  expect(startCheck).toHaveBeenCalledOnce();
});

describe("T-VCO-04 a mistake stops before the check", () => {
  it.each([
    ["", "Enter the vault code."],
    [VAULT_CODE.replace("0M30", "0M3U"), "Group 3 has a wrong character."],
    [FORM, "The check group is missing: the last 4 characters."],
    [
      VAULT_CODE.slice(0, -1),
      "1 character is missing. The code has 36 characters.",
    ],
    ["000G", "32 characters are missing. The code has 36 characters."],
    [`${VAULT_CODE}00`, "2 characters too many. The code has 36 characters."],
    [
      VAULT_CODE.replace("E209", "E208"),
      "There is a mistake in the code. Compare it with the one that you saved.",
    ],
    [RECOVERY_KEY, "This is your recovery key, not your vault code."],
  ])("%s", async (entered, sentence) => {
    await show({ use: "TEST" });
    enter(entered);
    await screen.findByText(sentence);
    expect(field().getAttribute("aria-invalid")).toBe("true");
    // The focus comes after the text.
    await waitFor(() => {
      expect(document.activeElement).toBe(field());
    });
    expect(field().value).toBe("");
    expect(startCheck).not.toHaveBeenCalled();
    expect(onPassed).not.toHaveBeenCalled();
    expect(onStopped).toHaveBeenCalledOnce();

    fireEvent.input(field(), { target: { value: "0" } });
    expect(screen.queryByText(sentence)).toBeNull();
  });

  it("an unlock takes a recovery key", async () => {
    await show();
    enter(RECOVERY_KEY);
    await waitFor(() => {
      expect(onPassed.mock.calls).toEqual([["RECOVERY_KEY", "TEST answer"]]);
    });
  });
});

it("shows the sentence of a fault and can start again", async () => {
  startCheck.mockRejectedValueOnce(new Error("TEST"));
  await show();
  enter(VAULT_CODE);
  await screen.findByText("TEST fault");
  expect(onStopped).toHaveBeenCalledOnce();
  enter(VAULT_CODE);
  await waitFor(() => {
    expect(onPassed).toHaveBeenCalledOnce();
  });
  expect(screen.queryByText("TEST fault")).toBeNull();
});

it("takes the code to save without React", async () => {
  const codeRef = createRef<CodeToSave>();
  const { container } = await show({ use: "SAVE", codeRef });
  codeRef.current?.put(VAULT_CODE);
  expect(field("New vault code").value).toBe(VAULT_CODE);
  expect(isHeldByReact(container, VAULT_CODE)).toBe(false);
  expect(pageText()).not.toContain(VAULT_CODE);
  submit();
  await waitFor(() => {
    expect(onPassed.mock.calls).toEqual([["VAULT_CODE", "TEST answer"]]);
  });
  expect(field("New vault code").value).toBe("");
});

it("saves no other code that a password app wrote into the field", async () => {
  const codeRef = createRef<CodeToSave>();
  await show({ use: "SAVE", codeRef });
  // Another valid code: the check group alone cannot find it.
  codeRef.current?.put("TEST other code");
  field("New vault code").value = VAULT_CODE;
  submit();
  await screen.findByText(/^There is a mistake in the code\./);
  expect(startCheck).not.toHaveBeenCalled();
  expect(onPassed).not.toHaveBeenCalled();
  expect(onStopped).toHaveBeenCalledOnce();
  expect(field("New vault code").value).toBe("");

  // The page puts its code again, and the form goes on.
  codeRef.current?.put(VAULT_CODE);
  submit();
  await waitFor(() => {
    expect(onPassed).toHaveBeenCalledOnce();
  });
});

describe("T-VCO-12 the code is not in the state of React", () => {
  it.each([
    ["a good code", VAULT_CODE],
    ["a mistake", VAULT_CODE.replace("E209", "E208")],
  ])("before and after the submit: %s", async (_title, code) => {
    const lines = watchConsole();
    const { container } = await show();
    fireEvent.input(field(), { target: { value: code } });
    fireEvent.click(
      screen.getByRole("button", { name: "Show the vault code" }),
    );
    expect(isHeldByReact(container, code)).toBe(false);
    expect(pageText()).not.toContain(code);
    submit();
    await waitFor(() => {
      expect(field().disabled).toBe(false);
    });
    expect(isHeldByReact(container, code)).toBe(false);
    expect(pageText()).not.toContain(code);
    expect(lines).toEqual([]);
  });

  /** What VaultCodeForm must not do: the field gets its text from the state. */
  function WithState(): ReactElement {
    const [value, setValue] = useState("");
    return (
      <input
        aria-label="TEST"
        value={value}
        onChange={(event) => {
          setValue(event.target.value);
        }}
      />
    );
  }

  it("finds a planted fault, in the state and in the attribute", async () => {
    const { container } = await renderWithText(<WithState />, "en");
    expect(isHeldByReact(container, VAULT_CODE)).toBe(false);
    fireEvent.change(screen.getByLabelText("TEST"), {
      target: { value: VAULT_CODE },
    });
    expect(isHeldByReact(container, VAULT_CODE)).toBe(true);
    expect(pageText()).toContain(VAULT_CODE);
  });
});

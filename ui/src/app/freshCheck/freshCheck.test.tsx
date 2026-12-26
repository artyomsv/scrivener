import { fireEvent, screen, waitFor } from "@testing-library/react";
import { type ReactElement, StrictMode, useState } from "react";
import { beforeEach, expect, it } from "vitest";
import { ApiFault } from "../../api/apiError";
import { apiFetch } from "../../api/apiFetch";
import {
  CHECK,
  confirmWith,
  press,
  PUT_KEY,
  RECOVERY_KEY,
  service,
  startService,
  VAULT,
  VAULT_CODE,
} from "../../test/fakeSetup";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import { isHeldByReact } from "../../test/heldByReact";
import { renderWithText } from "../../test/renderWithText";
import { FreshCheckDialog } from "./FreshCheckDialog";
import { useFreshCheck } from "./useFreshCheck";

const ACTION = "POST /api/exports";
const CHECKS = "POST /api/vault/checks";
const WORDS = "You want to export all your documents.";

/** A page with one action. */
function ExportPage(): ReactElement {
  const { asked, confirm } = useFreshCheck();
  const [outcome, setOutcome] = useState("");

  async function start(): Promise<void> {
    try {
      const done = await confirm(
        { purpose: "EXPORT", words: WORDS },
        async (checkId) => {
          await apiFetch("/api/exports", {
            method: "POST",
            json: {},
            userAction: true,
            checkId,
          });
          return "TEST done";
        },
      );
      setOutcome(done?.result ?? "TEST nothing");
    } catch (error) {
      setOutcome(
        `TEST fault ${error instanceof ApiFault ? error.code : "other"}`,
      );
    }
  }

  return (
    <>
      <button type="button" onClick={() => void start()}>
        Export
      </button>
      <p>{outcome}</p>
      <FreshCheckDialog appName="TEST app" asked={asked} />
    </>
  );
}

function names(): string[] {
  return service.calls.map(({ name }) => name);
}

async function openDialog(): Promise<HTMLElement> {
  const { container } = await renderWithText(
    <StrictMode>
      <LiveRegions>
        <ExportPage />
      </LiveRegions>
    </StrictMode>,
    "en",
  );
  const button = screen.getByRole("button", { name: "Export" });
  button.focus();
  fireEvent.click(button);
  await screen.findByRole("dialog", { name: "Confirm with your key" });
  return container;
}

beforeEach(() => {
  startService();
  service.answers[ACTION] = {};
});

it("runs the action once with the ID of the passed check", async () => {
  await openDialog();
  screen.getByText(WORDS);
  expect(service.calls).toEqual([]);
  await confirmWith(VAULT_CODE);
  await screen.findByText("TEST done");
  expect(service.calls).toEqual([
    { name: CHECKS, body: { purpose: "EXPORT", methodKind: "VAULT_CODE" } },
    { name: PUT_KEY, body: null },
    { name: ACTION, body: {}, checkId: CHECK },
  ]);
  expect(screen.queryByRole("dialog")).toBeNull();
  expect(service.lines).toEqual([]);
});

it("takes the recovery key in the field of the code too", async () => {
  await openDialog();
  await confirmWith(RECOVERY_KEY);
  await screen.findByText("TEST done");
  expect(service.calls[0]?.body).toEqual({
    purpose: "EXPORT",
    methodKind: "RECOVERY_KEY",
  });
});

it.each([
  ["RECOVERY_KEY", RECOVERY_KEY],
  ["VAULT_CODE", VAULT_CODE],
])("takes a key of the kind %s in the 9 fields", async (methodKind, key) => {
  await openDialog();
  press("Use the recovery key");
  await screen.findByRole("dialog", { name: "Type the recovery key" });
  const [first] = screen.getAllByRole("textbox");
  if (first === undefined) throw new Error("No field");
  await waitFor(() => {
    expect(document.activeElement).toBe(first);
  });
  fireEvent.paste(first, { clipboardData: { getData: () => key } });
  press("Confirm");
  await screen.findByText("TEST done");
  expect(service.calls[0]?.body).toEqual({
    purpose: "EXPORT",
    methodKind,
  });
});

it.each([
  [RECOVERY_KEY, "Is it an older paper? Use the newest one."],
  [VAULT_CODE, "Is it an older code? Use the newest one."],
])(
  "speaks of the key that was refused, and not of its field",
  async (key, help) => {
    await openDialog();
    service.answers[PUT_KEY] = "unlock_failed";
    await confirmWith(key);
    await screen.findByText(`Nothing was done. ${help}`);
    press("Use the recovery key");
    await screen.findByRole("dialog", { name: "Type the recovery key" });
    expect(screen.queryByText(`Nothing was done. ${help}`)).toBeNull();
    const [first] = screen.getAllByRole("textbox");
    if (first === undefined) throw new Error("No field");
    fireEvent.paste(first, { clipboardData: { getData: () => key } });
    press("Confirm");
    await screen.findByText(`Nothing was done. ${help}`);
  },
);

it("changes nothing after Escape and gives the focus back", async () => {
  await openDialog();
  fireEvent.keyDown(document.activeElement ?? document.body, { key: "Escape" });
  await screen.findByText("TEST nothing");
  await waitFor(() => {
    expect(document.activeElement?.textContent).toBe("Export");
  });
  expect(service.calls).toEqual([]);
});

it("empties the field at once, and React never has the code", async () => {
  const container = await openDialog();
  const late = Promise.withResolvers<Response>();
  service.answers[CHECKS] = late.promise;
  const field = screen.getByLabelText<HTMLInputElement>("Vault code");
  await confirmWith(VAULT_CODE);
  expect(field.value).toBe("");
  expect(isHeldByReact(container, VAULT_CODE)).toBe(false);
  // The person stops while the check runs. The late answer runs nothing.
  press("Cancel");
  await screen.findByText("TEST nothing");
  late.resolve(Response.json({ id: CHECK, vaultId: VAULT }));
  await waitFor(() => {
    expect(names()).toEqual([CHECKS, PUT_KEY]);
  });
  expect(screen.queryByText("TEST done")).toBeNull();
});

it.each([
  ["unlock_failed", "This key does not open your vault."],
  ["check_expired", "The time was over."],
])("stays open for a new try: %s", async (code, sentence) => {
  await openDialog();
  service.answers[PUT_KEY] = code;
  await confirmWith(VAULT_CODE);
  await screen.findByText(sentence);
  await waitFor(() => {
    expect(document.activeElement).toBe(screen.getByLabelText("Vault code"));
  });
  service.answers[PUT_KEY] = { state: "PASSED" };
  await confirmWith(VAULT_CODE);
  await screen.findByText("TEST done");
  expect(names().filter((name) => name === ACTION)).toHaveLength(1);
});

it("sends nothing after a mistake in the code", async () => {
  await openDialog();
  await confirmWith(VAULT_CODE.replace(/M$/, "N"));
  await screen.findByText(/^There is a mistake in the code\./);
  expect(service.calls).toEqual([]);
});

it.each([
  ["too_many_requests", "Too many tries."],
  ["method_list_damaged", "The list of your keys was changed in a wrong way."],
])("has only the button to close: %s", async (code, sentence) => {
  await openDialog();
  service.answers[PUT_KEY] = new Response(JSON.stringify({ code }), {
    status: 429,
    headers: {
      "Content-Type": "application/problem+json",
      "Retry-After": "240",
    },
  });
  await confirmWith(VAULT_CODE);
  await screen.findByText(sentence);
  expect(screen.queryByLabelText("Vault code")).toBeNull();
  expect(screen.queryByRole("button", { name: "Confirm" })).toBeNull();
  press("Close");
  await screen.findByText("TEST nothing");
});

it.each(["fresh_check_required", "check_expired"])(
  "asks once more when the check is too old, and never a third time: %s",
  async (code) => {
    await openDialog();
    service.answers[ACTION] = code;
    await confirmWith(VAULT_CODE);
    const again = "Confirm again with your key";
    await screen.findByRole("dialog", { name: again });
    screen.getByText(/This time is over\.$/);
    screen.getByText("Nothing was done.");
    await confirmWith(VAULT_CODE, again);
    await screen.findByText(`TEST fault ${code}`);
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(names().filter((name) => name === ACTION)).toHaveLength(2);
  },
);

it("gives the page a fault that another key cannot change", async () => {
  await openDialog();
  service.answers[CHECKS] = "vault_locked";
  await confirmWith(VAULT_CODE);
  await screen.findByText("TEST fault vault_locked");
  expect(screen.queryByRole("dialog")).toBeNull();
  expect(names()).toEqual([CHECKS]);
});

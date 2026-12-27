import { cleanup, waitFor } from "@testing-library/react";
import { beforeEach, expect, it, vi } from "vitest";
import {
  CODE,
  CONTINUE,
  heading,
  KEY_FOR,
  open,
  press,
  PUT_KEY,
  service,
  startService,
  unlock,
  vaultWith,
} from "../../test/fakeSetup";
import { holdActivity } from "../watchActivity";

// No activity call may run while a call replaces or ends the vault session (part 08, section 4).

vi.mock("../watchActivity", { spy: true });

const START = "POST /api/vault/checks";
const RESTART = "POST /api/vault";

function names(): string[] {
  return service.calls.map(({ name }) => name);
}

function note(name: string): void {
  service.calls.push({ name, body: null });
}

beforeEach(() => {
  startService();
  vi.mocked(holdActivity).mockImplementation(() => {
    note("hold");
    return () => {
      note("end");
    };
  });
});

it("the unlock holds the activity from before its first call until its end", async () => {
  await open();
  await heading(CONTINUE);
  unlock();
  await heading(KEY_FOR);
  expect(names()).toEqual(["hold", START, PUT_KEY, "end"]);
});

it("a refused unlock ends the hold too", async () => {
  service.answers[PUT_KEY] = "unlock_failed";
  await open();
  await heading(CONTINUE);
  unlock();
  await waitFor(() => {
    expect(names()).toEqual(["hold", START, PUT_KEY, "end"]);
  });
});

it("a page that goes away during the unlock ends the hold", async () => {
  service.answers[PUT_KEY] = new Promise(() => undefined);
  await open();
  await heading(CONTINUE);
  unlock();
  await waitFor(() => {
    expect(names()).toEqual(["hold", START, PUT_KEY]);
  });
  cleanup();
  expect(names().at(-1)).toBe("end");
});

it.each([
  ["a new start", vaultWith(), "Save the code that opens your vault"],
  ["a new start that fails", "internal_error", "Enter the code that you saved"],
])("%s holds the activity only for its call", async (_name, answer, title) => {
  service.answers["GET /api/vault"] = vaultWith({ ...CODE, state: "ENROLLED" });
  service.answers[RESTART] = answer;
  await open();
  await heading("Enter the code that you saved");
  press("Make a new code");
  await waitFor(() => {
    expect(names()).toEqual(["hold", RESTART, "end"]);
  });
  await heading(title);
});

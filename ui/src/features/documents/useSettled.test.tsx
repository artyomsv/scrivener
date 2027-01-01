import { act, fireEvent, screen } from "@testing-library/react";
import { type ReactElement, useState } from "react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { AlertDialog } from "../../design/primitives/AlertDialog";
import { renderWithText } from "../../test/renderWithText";
import { useSettled } from "./useSettled";

const SHOWN = {};

function Question(): ReactElement {
  const [hasWarning, setHasWarning] = useState(false);
  const isSettled = useSettled(SHOWN);
  return (
    <>
      <button
        type="button"
        onClick={() => {
          setHasWarning(!hasWarning);
        }}
      >
        TEST switch
      </button>
      <output aria-label="TEST question">{isSettled ? "on" : "off"}</output>
      <AlertDialog
        aboveDialogs
        title="TEST warning"
        isOpen={hasWarning}
        onClose={() => undefined}
        actions=""
      >
        TEST
      </AlertDialog>
    </>
  );
}

/** The warning opens or closes. */
function change(): void {
  fireEvent.click(screen.getByText("TEST switch"));
}

function state(): string {
  return screen.getByLabelText("TEST question").textContent;
}

async function pass(milliseconds: number): Promise<void> {
  await act(() => vi.advanceTimersByTimeAsync(milliseconds));
}

beforeEach(() => {
  vi.useFakeTimers();
});

afterEach(() => {
  vi.useRealTimers();
});

it("a question waits again after the lock warning, whose button can stand above its own", async () => {
  await renderWithText(<Question />, "en");
  await pass(699);
  expect(state()).toBe("off");
  await pass(1);
  expect(state()).toBe("on");
  change();
  expect(screen.queryByRole("alertdialog")).not.toBeNull();
  await pass(5_000);
  expect(state()).toBe("off");
  change();
  expect(screen.queryByRole("alertdialog")).toBeNull();
  await pass(699);
  expect(state()).toBe("off");
  await pass(1);
  expect(state()).toBe("on");
});

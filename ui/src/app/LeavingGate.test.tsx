import { act, fireEvent, screen } from "@testing-library/react";
import type { ReactElement } from "react";
import { createMemoryRouter, Outlet, RouterProvider } from "react-router";
import { describe, expect, it, vi } from "vitest";
import { RecordForm } from "../design/forms/RecordForm";
import { useRecordForm } from "../design/forms/useRecordForm";
import { TextField } from "../design/primitives/TextField";
import { renderWithText } from "../test/renderWithText";
import { LeavingGate } from "./LeavingGate";

const save = vi.fn<() => Promise<unknown>>();

function FormPage(): ReactElement {
  const form = useRecordForm({
    record: { values: { label: "TEST label" } },
    fields: { label: { label: "Label" } },
    save,
  });
  return (
    <RecordForm form={form}>
      <TextField {...form.input("label")} />
      <button type="submit">TEST save</button>
    </RecordForm>
  );
}

/** The form is the second page, so "Back" leads to the first one. */
async function show() {
  const router = createMemoryRouter(
    [
      {
        element: (
          <LeavingGate>
            <Outlet />
          </LeavingGate>
        ),
        children: [
          { path: "/before", element: <p>TEST before</p> },
          { path: "/form", element: <FormPage /> },
          { path: "/next", element: <p>TEST next</p> },
        ],
      },
    ],
    { initialEntries: ["/before", "/form"], initialIndex: 1 },
  );
  await renderWithText(
    <RouterProvider router={router} useTransitions={false} />,
    "en",
  );
  return router;
}

type Router = Awaited<ReturnType<typeof show>>;

function field(): HTMLInputElement {
  return screen.getByRole<HTMLInputElement>("textbox", { name: "Label" });
}

function type(value: string): void {
  fireEvent.change(field(), { target: { value } });
}

function question(): HTMLElement | null {
  return screen.queryByRole("dialog", { name: "Leave without saving?" });
}

async function answer(name: string): Promise<void> {
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name }));
    await Promise.resolve();
  });
}

const WAYS: [string, (router: Router) => Promise<void>, string][] = [
  ["a link", (router) => router.navigate("/next"), "TEST next"],
  ["Back", (router) => router.navigate(-1), "TEST before"],
];

describe.each(WAYS)("%s", (_, go, page) => {
  it("asks with unsaved input, and staying changes nothing", async () => {
    const router = await show();
    type("TEST other");
    // The second time shows that the first answer was not kept.
    for (const time of [1, 2]) {
      await act(() => go(router));
      expect(question(), String(time)).not.toBeNull();
      await answer("Stay here");
      expect(question()).toBeNull();
      expect(router.state.location.pathname).toBe("/form");
      expect(field().value).toBe("TEST other");
    }
  });

  it("goes on after the question, and asks only once", async () => {
    const router = await show();
    type("TEST other");
    await act(() => go(router));
    await answer("Leave");
    expect(await screen.findByText(page)).toBeDefined();
    expect(question()).toBeNull();
  });

  it("waits while the form is saved, and then goes on", async () => {
    const { promise, resolve } = Promise.withResolvers<null>();
    save.mockReturnValueOnce(promise);
    const router = await show();
    type("TEST other");
    await answer("TEST save");
    await act(() => go(router));
    expect(question()).toBeNull();
    expect(router.state.location.pathname).toBe("/form");
    act(() => {
      resolve(null);
    });
    expect(await screen.findByText(page)).toBeDefined();
    expect(question()).toBeNull();
  });

  it("does not ask without unsaved input", async () => {
    const router = await show();
    type("TEST other");
    type("TEST label");
    await act(() => go(router));
    expect(await screen.findByText(page)).toBeDefined();
    expect(question()).toBeNull();
  });
});

describe("a jump of the app itself", () => {
  it("does not ask", async () => {
    const router = await show();
    type("TEST other");
    await act(() => router.navigate("/next", { replace: true }));
    expect(await screen.findByText("TEST next")).toBeDefined();
    expect(question()).toBeNull();
  });

  it("also goes on while the question is open", async () => {
    const router = await show();
    type("TEST other");
    await act(() => router.navigate(-1));
    expect(question()).not.toBeNull();
    await act(() => router.navigate("/next", { replace: true }));
    expect(await screen.findByText("TEST next")).toBeDefined();
    expect(question()).toBeNull();
  });
});

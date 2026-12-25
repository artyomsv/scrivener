import { act, fireEvent, screen } from "@testing-library/react";
import type { ReactElement } from "react";
import { expect, it, vi } from "vitest";
import { apiFetch } from "../api/apiFetch";
import { connectSession } from "../api/sessionPort";
import { RecordForm } from "../design/forms/RecordForm";
import { SaveButton } from "../design/forms/SaveButton";
import { useRecordForm } from "../design/forms/useRecordForm";
import { TextField } from "../design/primitives/TextField";
import { renderWithText } from "../test/renderWithText";

// A form together with the real apiFetch. "design" itself does not know "api".

function QuestionForm(): ReactElement {
  const form = useRecordForm({
    record: { values: { question: "" } },
    fields: { question: { label: "TEST question" } },
    save: ({ values, idempotencyKey }) =>
      apiFetch("/api/open-questions", {
        method: "POST",
        json: values,
        userAction: true,
        idempotencyKey,
      }),
  });
  return (
    <RecordForm form={form} actions={<SaveButton form={form} />}>
      <TextField {...form.input("question")} />
    </RecordForm>
  );
}

function answer(status: number, body: object): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type":
        status < 400 ? "application/json" : "application/problem+json",
    },
  });
}

it("NFR-68: a double click and a second try send one key and the same bytes", async () => {
  const { signal } = new AbortController();
  connectSession({ openPeriod: () => ({ number: 1, signal }) });
  const server = vi.fn<typeof fetch>();
  server.mockResolvedValueOnce(
    answer(400, {
      code: "invalid_field",
      fields: [{ name: "question", code: "too_long" }],
    }),
  );
  server.mockResolvedValueOnce(answer(201, {}));
  vi.stubGlobal("fetch", server);

  await renderWithText(<QuestionForm />, "en");
  const field = screen.getByRole("textbox", { name: "TEST question" });
  fireEvent.change(field, { target: { value: "TEST" } });
  const button = screen.getByRole("button", { name: "Save" });
  act(() => {
    button.click();
  });
  act(() => {
    button.click();
  });
  const summary = await screen.findByRole("group", {
    name: "Check the marked fields.",
  });
  expect(server).toHaveBeenCalledTimes(1);
  expect(summary.textContent).toContain(
    "TEST question: This text is too long.",
  );

  fireEvent.click(button);
  await vi.waitFor(() => {
    expect(server).toHaveBeenCalledTimes(2);
  });
  const calls = server.mock.calls.map(([, request]) => ({
    key: new Headers(request?.headers).get("Idempotency-Key"),
    body: request?.body,
  }));
  expect(calls[0]?.key).toMatch(/^[\da-f-]{36}$/);
  expect(calls[0]?.body).toBe('{"question":"TEST"}');
  expect(calls[1]).toEqual(calls[0]);
  await vi.waitFor(() => {
    expect(screen.queryByRole("group", { name: /./ })).toBeNull();
  });
});

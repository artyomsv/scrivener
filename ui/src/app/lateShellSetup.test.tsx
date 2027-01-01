import { screen, within } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { showApp } from "../test/showApp";

const gate = vi.hoisted(() => Promise.withResolvers<undefined>());
vi.mock(import("./shell/shellParts"), async (importOriginal) => {
  await gate.promise;
  return importOriginal();
});
const setup = vi.hoisted(() => ({ isAsked: false }));
vi.mock(import("./setup/setup"), (importOriginal) => {
  setup.isAsked = true;
  return importOriginal();
});

it("before the shell, the set-up has its header and no page, and the header stays", async () => {
  await showApp("NO_VAULT", "/setup");
  await screen.findByRole("heading", { name: "The page is loading." });
  expect(screen.getAllByRole("heading")).toHaveLength(1);
  const header = screen.getByRole("banner");
  const buttons = within(header).getAllByRole("button");
  expect(buttons).toHaveLength(2);
  expect(within(header).getByRole("link", { name: "Privacy" })).toBeDefined();
  // No button of the vault, and none of the page.
  expect(screen.getAllByRole("button")).toEqual(buttons);

  // Its file comes at the same time, not after the one of the shell.
  expect(setup.isAsked).toBe(true);

  gate.resolve(undefined);
  await vi.waitFor(() => {
    expect(screen.queryByText("The page is loading.")).toBeNull();
  });
  expect(screen.getByRole("banner")).toBe(header);
  expect(within(header).getAllByRole("button")).toEqual(buttons);
});

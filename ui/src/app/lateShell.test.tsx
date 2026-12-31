import { screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { showApp } from "../test/showApp";

// The file of the shell is still on its way when the service has said who the user is.
const gate = vi.hoisted(() => Promise.withResolvers<undefined>());
vi.mock(import("./shell/shellParts"), async (importOriginal) => {
  await gate.promise;
  return importOriginal();
});

it("no page of the open vault comes before the shell with Lock now", async () => {
  await showApp("OPEN", "/activity");
  await screen.findByRole("heading", { name: "The page is loading." });
  expect(screen.queryByText("Activity")).toBeNull();
  // Not one that goes away during a press.
  expect(screen.queryAllByRole("button")).toEqual([]);
  const main = screen.getByRole("main");

  gate.resolve(undefined);
  await screen.findByRole("heading", { level: 1, name: "Activity" });
  expect(screen.getAllByRole("button", { name: "Lock now" })).not.toEqual([]);
  expect(screen.getAllByRole("navigation", { name: "Main" })).toHaveLength(2);
  expect(screen.getByRole("main")).toBe(main);
});

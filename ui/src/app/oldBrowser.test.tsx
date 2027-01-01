import { cleanup, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { showApp } from "../test/showApp";

const shell = vi.hoisted(() => ({ isAsked: false }));
vi.mock(import("./shell/shellParts"), (importOriginal) => {
  shell.isAsked = true;
  return importOriginal();
});

it("an old browser does not load the shell, and any other one does", async () => {
  const real = globalThis.BroadcastChannel;
  vi.stubGlobal("BroadcastChannel", undefined);
  await showApp("OPEN", "/activity");
  await screen.findByRole("heading", {
    level: 1,
    name: "This browser cannot open your vault.",
  });
  // The load would start in this time.
  await new Promise((resolve) => setTimeout(resolve, 50));
  expect(shell.isAsked).toBe(false);
  cleanup();

  vi.stubGlobal("BroadcastChannel", real);
  await showApp("OPEN", "/activity");
  await vi.waitFor(() => {
    expect(shell.isAsked).toBe(true);
  });
});

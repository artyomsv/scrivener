import { fireEvent, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { showApp } from "../test/showApp";
import { watchConsole } from "../test/watchConsole";

// The file of the shell does not come, for example without the network or after an update of the app.
vi.mock(import("./shell/shellParts"), () => {
  throw new TypeError("CANARY-file");
});

const NEW_VERSION = "A new version is available.";

it.each([
  ["OPEN", "/documents"],
  ["LOCKED", "/unlock"],
  ["NO_VAULT", "/setup"],
])(
  "in %s, %s says it with Lock now and a new load, and shows no page",
  async (state, path) => {
    const lines = watchConsole();
    const { onLoadAgain, onLock } = await showApp(state, path);
    await screen.findByRole("heading", { level: 1, name: NEW_VERSION });
    expect(screen.getAllByRole("heading")).toHaveLength(1);
    fireEvent.click(screen.getByRole("button", { name: "Lock now" }));
    expect(onLock).toHaveBeenCalledOnce();
    expect(onLoadAgain).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Load again" }));
    expect(onLoadAgain).toHaveBeenCalledOnce();
    expect(lines).toEqual([]);
    expect(document.documentElement.outerHTML).not.toContain("CANARY");
  },
);

it("says when Lock now did not work", async () => {
  const { onLock } = await showApp("OPEN", "/documents");
  onLock.mockRejectedValueOnce(new Error("TEST"));
  await screen.findByRole("heading", { level: 1, name: NEW_VERSION });
  fireEvent.click(screen.getByRole("button", { name: "Lock now" }));
  await screen.findByText("Not sure if your vault is locked.", {
    selector: "strong",
  });
});

it("a person without a login does not need it", async () => {
  const { router } = await showApp("ANONYMOUS", "/");
  await screen.findByRole("link", { name: "Log in" });
  expect(router.state.location.pathname).toBe("/welcome");
  expect(screen.queryByText(NEW_VERSION)).toBeNull();
});

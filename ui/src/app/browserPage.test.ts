import { afterEach, expect, it } from "vitest";
import { dropBrokenPath } from "./browserPage";

afterEach(() => {
  window.history.replaceState(null, "", "/");
});

it.each(["/CANARY%E0%A4", "/%", "/documents/%zz"])(
  "a path that nobody can read goes away: %s",
  (path) => {
    window.history.replaceState(null, "", `${path}?CANARY=1#CANARY`);
    dropBrokenPath();
    expect(window.location.href).toBe(`${window.location.origin}/not-found`);
    expect(window.history.state).toBeNull();
  },
);

it.each(["/", "/documents", "/%C3%A4", "/TEST-unknown"])(
  "each other path stays: %s",
  (path) => {
    window.history.replaceState(null, "", path);
    dropBrokenPath();
    expect(window.location.pathname).toBe(path);
  },
);

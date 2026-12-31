import { fireEvent, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import { i18n } from "../../i18n/i18n";
import { renderWithText } from "../../test/renderWithText";
import { readPreference, storePreference } from "../preferences";
import { AppFrame } from "./AppFrame";

/** All that Tab reaches, in this order. */
function stops(): Element[] {
  return [
    ...document.querySelectorAll("a[href], button, [tabindex='0'], input"),
  ];
}

describe.each(["welcome", "public"] as const)("the frame %s", (kind) => {
  it("starts with the skip link, which goes to the page", async () => {
    await renderWithText(
      <LiveRegions>
        <AppFrame kind={kind}>
          <button>TEST</button>
        </AppFrame>
      </LiveRegions>,
      "en",
    );
    const skip = screen.getByRole("link", { name: "Skip to content" });
    expect(stops()[0]).toBe(skip);
    const before = [window.location.href, window.history.length];
    fireEvent.click(skip);
    expect(document.activeElement).toBe(screen.getByRole("main"));
    expect([window.location.href, window.history.length]).toEqual(before);
  });
});

it("the welcome page has nothing between the skip link and the page", async () => {
  await renderWithText(
    <LiveRegions>
      <AppFrame kind="welcome">
        <button>TEST</button>
      </AppFrame>
    </LiveRegions>,
    "en",
  );
  expect(stops()[1]).toBe(screen.getByRole("button", { name: "TEST" }));
  expect(screen.getByRole("banner").textContent).toBe(i18n._("app.name"));
});

it("the public header has the start, the privacy page and the language", async () => {
  await renderWithText(
    <LiveRegions>
      <AppFrame kind="public">TEST</AppFrame>
    </LiveRegions>,
    "en",
  );
  const links = screen.getAllByRole("link");
  expect(links.map((link) => link.getAttribute("href"))).toEqual([
    "#main",
    "/",
    "/privacy",
  ]);
  const german = screen.getByRole("button", { name: "Deutsch" });
  expect(german.getAttribute("aria-pressed")).toBe("false");
  fireEvent.click(german);
  await screen.findByRole("group", { name: "Sprache" });
  expect(german.getAttribute("aria-pressed")).toBe("true");
  expect(readPreference("lang")).toBe("de");
  storePreference("lang", "en");
});

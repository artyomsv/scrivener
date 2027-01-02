import { screen } from "@testing-library/react";
import { expect, it } from "vitest";
import { renderWithText } from "../../test/renderWithText";
import { hasExport } from "./exportOffer";
import { TakeAlong } from "./ReadyAccount";

it("knows if the page Export can be opened", () => {
  expect(hasExport(["export"])).toBe(true);
  expect(hasExport([])).toBe(false);
  expect(hasExport(["account-deletion"])).toBe(false);
});

it("leads to the export when its page can be opened", async () => {
  await renderWithText(<TakeAlong hasExport />, "en");
  const link = screen.getByRole("link", { name: "Export first" });
  expect(link.getAttribute("href")).toBe("/settings/export");
  expect(document.body.textContent).not.toContain("cannot export");
  expect(document.body.textContent).toContain("does not have everything yet");
});

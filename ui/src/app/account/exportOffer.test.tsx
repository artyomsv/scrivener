import { screen } from "@testing-library/react";
import { expect, it } from "vitest";
import { renderWithText } from "../../test/renderWithText";
import { hasExport } from "./exportOffer";
import { TakeAlong } from "./ReadyAccount";

const BUILT = { export: ["P26"] };

it("knows if the page Export can be opened", () => {
  expect(hasExport(["export"], BUILT)).toBe(true);
  expect(hasExport([], BUILT)).toBe(false);
  // The service can have the flag before anybody has built the page.
  expect(hasExport(["export"], {})).toBe(false);
});

it("leads to the export when its page can be opened", async () => {
  await renderWithText(<TakeAlong hasExport />, "en");
  const link = screen.getByRole("link", { name: "Export first" });
  expect(link.getAttribute("href")).toBe("/settings/export");
  expect(document.body.textContent).not.toContain("cannot export");
});

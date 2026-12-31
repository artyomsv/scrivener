import { act, fireEvent, screen, within } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { beforeEach, expect, it, vi } from "vitest";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import type { Language } from "../../i18n/language";
import { renderWithText } from "../../test/renderWithText";
import PrivacyPage from "./PrivacyPage";

const scrollIntoView = vi.fn();

beforeEach(() => {
  // jsdom has no layout and does not know this function.
  scrollIntoView.mockReset();
  Element.prototype.scrollIntoView = scrollIntoView;
});

async function show(language: Language = "en") {
  const router = createMemoryRouter(
    [
      { path: "/privacy", element: <PrivacyPage /> },
      { path: "*", element: null },
    ],
    { initialEntries: ["/privacy"] },
  );
  await renderWithText(
    <LiveRegions>
      <RouterProvider router={router} />
    </LiveRegions>,
    language,
  );
  return router;
}

it.each([
  ["en", "Draft 3 of ", "This text is a draft.", "Planned"],
  ["de", "Entwurf 3 vom ", "Dieser Text ist ein Entwurf.", "Geplant"],
] as const)(
  "says in %s that it is a draft and what is planned",
  async (language, version, draft, planned) => {
    await show(language);
    expect(
      screen.getByText((words) => words.startsWith(version)).textContent,
    ).toMatch(/\d\d\.\d\d\.\d{4}$/);
    screen.getByText(draft);
    expect(screen.getAllByText(planned).length).toBeGreaterThan(10);
    expect(document.body.textContent).not.toMatch(/(privacy|promise)\.[a-z]/);
  },
);

it("marks each row of the tables", async () => {
  await show();
  const [stored] = screen.getAllByRole("table");
  if (stored === undefined) throw new Error("No table");
  const states = within(stored)
    .getAllByRole("row")
    .slice(1)
    .map((row) => within(row).getAllByRole("cell").at(-1)?.textContent);
  expect(states).toEqual([
    ...Array.from({ length: 15 }, () => "True today"),
    ...Array.from({ length: 5 }, () => "Planned"),
  ]);
});

it("does not call a danger of today planned", async () => {
  await show();
  const danger = screen.getByText(/^The server and the AI provider read text/);
  expect(danger.textContent).not.toContain("Planned");
  expect(document.body.textContent).not.toMatch(/cannot store|open a vault/);
});

it("a link of the contents moves the focus and keeps the address", async () => {
  const router = await show();
  const contents = screen.getByRole("navigation", { name: "On this page" });
  const links = within(contents).getAllByRole("link");
  expect(links).toHaveLength(7);
  for (const link of links) {
    fireEvent.click(link);
    const heading = screen.getByRole("heading", {
      level: 2,
      name: link.textContent,
    });
    expect(document.activeElement).toBe(heading);
  }
  expect(scrollIntoView).toHaveBeenCalledTimes(7);
  expect(router.state.location).toMatchObject({
    pathname: "/privacy",
    hash: "",
  });
});

it("Back goes to the page before, or home without one", async () => {
  const router = await show();
  const back = () => screen.getByRole("link", { name: "Back" });
  expect(back().getAttribute("href")).toBe("/");
  await act(() => router.navigate("/TEST"));
  await act(() => router.navigate("/privacy"));
  await act(async () => {
    fireEvent.click(back());
    await Promise.resolve();
  });
  expect(router.state.location.pathname).toBe("/TEST");
});

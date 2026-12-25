import { fireEvent, render, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { renderWithText } from "../../test/renderWithText";
import { ExternalLink } from "./ExternalLink";
import { Icon } from "./Icon";
import { Link } from "./Link";

it("a link in the app stays in its tab", () => {
  render(<Link href="/documents">TEST link</Link>);
  const link = screen.getByRole("link", { name: "TEST link" });
  expect(link.getAttribute("href")).toBe("/documents");
  expect(link.hasAttribute("target")).toBe(false);
});

it("a link that works in the page leaves the address as it is", () => {
  const onFollow = vi.fn();
  render(
    <Link href="#TEST-id" onFollow={onFollow}>
      TEST link
    </Link>,
  );
  // False: the default action was prevented.
  expect(fireEvent.click(screen.getByRole("link"))).toBe(false);
  expect(onFollow).toHaveBeenCalledOnce();
  expect(window.location.hash).toBe("");
});

it.each([
  ["en", "TEST source opens the site of TEST Office in a new tab"],
  ["de", "TEST source öffnet die Website von TEST Office in einem neuen Tab"],
] as const)("a link to another site says it in %s", async (language, name) => {
  await renderWithText(
    <ExternalLink href="https://example.invalid/" publisher="TEST Office">
      TEST source
    </ExternalLink>,
    language,
  );
  const link = screen.getByRole("link", { name });
  // The other site learns nothing about the vault, and cannot move its page.
  expect(link.getAttribute("rel")).toBe("noopener noreferrer");
  expect(link.getAttribute("target")).toBe("_blank");
});

it("an icon has a name only if it gets one", () => {
  render(<Icon name="lock" />);
  expect(screen.queryByRole("img")).toBeNull();
  render(<Icon name="lock" label="TEST locked" />);
  expect(screen.getByRole("img", { name: "TEST locked" })).toBeDefined();
});

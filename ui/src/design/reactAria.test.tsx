import { readFileSync } from "node:fs";
import path from "node:path";
import { render } from "@testing-library/react";
import { Button } from "react-aria-components";
import { beforeEach, expect, it, vi } from "vitest";

// React Aria adds a style element at run time, which the CSP blocks. It does not, if an element
// with its ID exists. The ID is internal, so an update can change it: then these tests are red.

const ROOT = path.resolve(import.meta.dirname, "../..");

function loadHead(html: string): void {
  const page = new DOMParser().parseFromString(html, "text/html");
  document.head.replaceChildren(...page.head.children);
}

/** A rule without its white space. */
function compact(css: string): string {
  return css.replaceAll(/\/\*[^]*?\*\/|\s/g, "");
}

function renderButton(): HTMLStyleElement[] {
  // React Aria leaves the style out when NODE_ENV is "test".
  vi.stubEnv("NODE_ENV", "production");
  render(<Button>TEST</Button>);
  return [...document.querySelectorAll("style")];
}

beforeEach(() => {
  document.head.replaceChildren();
});

it.each(["index.html", "components.html"])(
  "React Aria adds no style element to our %s",
  (name) => {
    loadHead(readFileSync(path.join(ROOT, name), "utf8"));
    expect(renderButton()).toEqual([]);
  },
);

it("without the element in index.html it adds one, and base.css has the same rule", () => {
  const [style, ...others] = renderButton();
  expect(others).toEqual([]);
  const own = readFileSync(path.join(ROOT, "src/design/base.css"), "utf8");
  expect(compact(own)).toContain(compact(style?.textContent ?? "no style"));
});

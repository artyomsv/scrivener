import { readFileSync } from "node:fs";
import path from "node:path";
import { expect, it } from "vitest";
import { SCROLL_FILE, withoutScrollStyle } from "./scrollStyle.ts";

const ROOT = path.resolve(import.meta.dirname, "..");
const library = readFileSync(
  path.join(ROOT, "node_modules", SCROLL_FILE),
  "utf8",
);

it("takes the style element out of React Aria and nothing else", () => {
  expect(library).toContain("document.head.prepend(style)");
  const code = withoutScrollStyle(library);
  expect(code).not.toContain("document.head.prepend");
  expect(code).not.toContain("overscroll-behavior: contain;");
  expect(code).toContain("style.remove()");
  expect(library.length - code.length).toBeLessThan(200);
});

it.each([
  ["another rule", ["behavior: contain;", "behavior: none;"]],
  ["another way into the page", ["head.prepend", "head.append"]],
] as const)("refuses %s", (_, [before, after]) => {
  const changed = library.replace(before, after);
  expect(changed).not.toBe(library);
  expect(() => withoutScrollStyle(changed)).toThrow("base.css");
});

it("base.css has the same rule while a dialog is open", () => {
  const own = readFileSync(path.join(ROOT, "src/design/base.css"), "utf8");
  expect(own).toMatch(
    /@layer \{\s*html\[style\*="overflow: hidden"\] \* \{\s*overscroll-behavior: contain;\s*\}\s*\}/,
  );
});

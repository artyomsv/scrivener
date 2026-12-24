// @vitest-environment node
import { expect, it } from "vitest";
import { ICON_SHAPES } from "../src/design/primitives/iconShapes.ts";
import { readIcons, shapesOf } from "./icons.ts";

const FRAME =
  '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="square">';

function icon(...lines: string[]): string {
  return [FRAME, ...lines, "</svg>", ""].join("\n");
}

it("iconShapes.ts has the shapes of the SVG files", () => {
  // Red: run "node scripts/icons.ts" and format the file.
  expect(ICON_SHAPES).toEqual(readIcons());
});

it("reads lines, solid shapes and dashed lines", () => {
  const svg = icon(
    '  <path d="M3 3h18"/>',
    '  <path fill="currentColor" stroke="none" d="M10 14h4v4h-4z"/>',
    '  <path stroke-dasharray="3.2 4" stroke-linecap="butt" d="M12 2v20"/>',
  );
  expect(shapesOf("test", svg)).toEqual([
    { d: "M3 3h18" },
    { d: "M10 14h4v4h-4z", solid: true },
    { d: "M12 2v20", dash: "3.2 4" },
  ]);
});

it.each([
  ["a colour", icon('  <path fill="#E4570F" d="M3 3h18"/>')],
  ["a script", icon("  <script>1</script>")],
  ["a style", icon('  <path style="top: 0" d="M3 3h18"/>')],
  ["no shape", icon()],
  ["another grid", icon('  <path d="M3 3h18"/>').replace("24 24", "16 16")],
])("refuses %s", (_, svg) => {
  expect(() => shapesOf("test", svg)).toThrow(/^test: /);
});

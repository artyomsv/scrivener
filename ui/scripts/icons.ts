// Writes src/design/primitives/iconShapes.ts from the SVG files in src/design/icons, so that a page
// can draw an icon in its own colour. Run it after a change of an icon, then format the file:
//
//   node scripts/icons.ts
import { readdirSync, readFileSync, writeFileSync } from "node:fs";
import path from "node:path";
import type { IconShape } from "../src/design/primitives/iconShape.ts";

const FOLDER = path.resolve(import.meta.dirname, "../src/design/icons");
const RESULT = path.resolve(
  import.meta.dirname,
  "../src/design/primitives/iconShapes.ts",
);

// Brand rules, section 9: a grid of 24 px, a line of 2 px with square ends. A solid shape is filled.
const START =
  '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="square">';
const SHAPE =
  /^ {2}<path(?<solid> fill="currentColor" stroke="none")?(?: stroke-dasharray="(?<dash>[\d. ]+)" stroke-linecap="butt")? d="(?<d>[A-Za-z\d., -]+)"\/>$/;

/** The shapes of one file. An icon has only lines and solid shapes in the colour of its text. */
export function shapesOf(name: string, svg: string): IconShape[] {
  const lines = svg.trimEnd().split("\n");
  if (lines[0] !== START || lines.at(-1) !== "</svg>" || lines.length < 3) {
    throw new Error(`${name}: the frame differs from the other icons`);
  }
  return lines.slice(1, -1).map((line) => {
    const groups = SHAPE.exec(line)?.groups;
    if (groups === undefined) {
      throw new Error(`${name}: not permitted in an icon: ${line.trim()}`);
    }
    const { d = "", solid, dash } = groups;
    return {
      d,
      ...(solid === undefined ? {} : { solid: true as const }),
      ...(dash === undefined ? {} : { dash }),
    };
  });
}

export function readIcons(): Record<string, IconShape[]> {
  return Object.fromEntries(
    readdirSync(FOLDER)
      .sort()
      .map((file) => {
        const name = file.replace(/\.svg$/, "");
        const svg = readFileSync(path.join(FOLDER, file), "utf8");
        return [name, shapesOf(name, svg)];
      }),
  );
}

if (import.meta.main) {
  writeFileSync(
    RESULT,
    `// Made by scripts/icons.ts from src/design/icons. Do not change it by hand.
export const ICON_SHAPES = ${JSON.stringify(readIcons())} as const;
`,
  );
}

// @vitest-environment node
import { expect, it } from "vitest";
import { type Bundle, partOf, startParts } from "./startParts.ts";

it.each([
  ["/TEST/ui/node_modules/react-dom/client.js", "react-dom"],
  ["/TEST/node_modules/a/node_modules/@scope/b/dist/c.js?v=1", "@scope/b"],
  ["C:\\TEST\\ui\\src\\app\\shell\\Frame.tsx", "src/app/shell"],
  ["/TEST/ui/src/app/errors/deep/Screen.tsx", "src/app/errors"],
  ["/TEST/ui/src/app/main.tsx", "src/app"],
  ["\0rolldown/runtime.js", "other"],
])("%s belongs to %s", (id, name) => {
  expect(partOf(id)).toBe(name);
});

const chunk = (
  isEntry: boolean,
  imports: string[],
  modules: Record<string, string>,
) => ({
  type: "chunk" as const,
  isEntry,
  imports,
  modules: Object.fromEntries(
    Object.entries(modules).map(([id, code]) => [id, { code }]),
  ),
});

it("counts each file that the start imports at once, and no later one", () => {
  const bundle: Bundle = {
    "start.js": chunk(true, ["shared.js"], {
      "/TEST/src/app/main.tsx": "console.log(1)",
    }),
    "shared.js": chunk(false, ["start.js"], {
      "/TEST/node_modules/large/a.js":
        'console.log("abcdefghijklmnopqrstuvwxyz0123456789")',
      "/TEST/node_modules/large/b.js": "console.log(2)",
    }),
    "later.js": chunk(false, ["start.js"], {
      "/TEST/node_modules/later/a.js": "console.log(3)",
    }),
    "start.css": { type: "asset" },
  };
  const parts = startParts(bundle);
  expect(parts.map(({ name }) => name)).toEqual(["large", "src/app"]);
  expect(parts.every(({ bytes }) => bytes > 20)).toBe(true);
});

it("code that is no whole program counts too", () => {
  const bundle: Bundle = {
    "start.js": chunk(true, [], { "/TEST/src/app/main.tsx": "const = 1" }),
  };
  expect(startParts(bundle)[0]?.bytes).toBeGreaterThan(20);
});

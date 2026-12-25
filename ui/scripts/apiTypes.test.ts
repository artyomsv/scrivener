// @vitest-environment node
import { readFileSync } from "node:fs";
import path from "node:path";
import { expect, it } from "vitest";
import { API_FILE, apiTypes, TYPES_FILE } from "./apiTypes.ts";

function read(name: string): string {
  return readFileSync(
    path.resolve(import.meta.dirname, "../src/api", name),
    "utf8",
  );
}

it("generated.ts is made from this openapi.json, else run: npm run api-types", async () => {
  expect(read(TYPES_FILE)).toBe(await apiTypes(read(API_FILE)));
});

it("a changed record gives other types", async () => {
  const changed = read(API_FILE).replaceAll('"appName"', '"plantedName"');
  const types = await apiTypes(changed);
  expect(types).toContain("plantedName: string;");
  expect(types).not.toBe(read(TYPES_FILE));
});

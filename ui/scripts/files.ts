import { readdirSync, readFileSync } from "node:fs";
import path from "node:path";

/** Paths with "/" and their content. */
export type Files = ReadonlyMap<string, Buffer>;

const ROOT = path.resolve(import.meta.dirname, "..");

/** All files below a folder of ui. */
export function readFiles(folder: string): Files {
  const start = path.join(ROOT, folder);
  const files = readdirSync(start, { recursive: true, withFileTypes: true })
    .filter((entry) => entry.isFile())
    .map((entry) => path.join(entry.parentPath, entry.name));
  return new Map(
    files.map((file) => [
      path.relative(start, file).replaceAll("\\", "/"),
      readFileSync(file),
    ]),
  );
}

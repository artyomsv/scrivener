import { gzipSync } from "node:zlib";
import { minifySync, type Plugin } from "vite";

// Says how much each library and each folder of ours needs in the start (part 08, section 20). So a person
// sees early what fills it. budgets.ts measures the files themselves and is the check.

interface Chunk {
  type: "chunk";
  isEntry: boolean;
  /** The files that it imports at once. */
  imports: readonly string[];
  modules: Readonly<Record<string, { code: string | null }>>;
}

export type Bundle = Readonly<Record<string, Chunk | { type: "asset" }>>;

export interface StartPart {
  name: string;
  /** Compressed alone. In the file it is a little less, because the parts share words. */
  bytes: number;
}

/** "react-dom" or "@scope/name" for a library, "src/app/shell" for a file of ours. */
export function partOf(id: string): string {
  const file = id.replaceAll("\\", "/").replace(/[?#].*$/, "");
  const library = /^.*\/node_modules\/((?:@[^/]+\/)?[^/]+)\//.exec(file)?.[1];
  if (library !== undefined) return library;
  return /\/(src(?:\/[^/]+){0,2})\/[^/]+$/.exec(file)?.[1] ?? "other";
}

/** The code of a module alone can be no whole program for the tool. Then it counts as it is. */
function compressed(code: string): number {
  const { code: small, errors } = minifySync("part.js", code);
  return gzipSync(errors.length > 0 ? code : small, { level: 6 }).length;
}

/** The parts of the start, the largest one first. */
export function startParts(bundle: Bundle, nameOf = partOf): StartPart[] {
  const start = new Set(
    Object.keys(bundle).filter((file) => {
      const chunk = bundle[file];
      return chunk?.type === "chunk" && chunk.isEntry;
    }),
  );
  const parts = new Map<string, string[]>();
  // A set also gives the files that come while the loop runs.
  for (const file of start) {
    const chunk = bundle[file];
    if (chunk?.type !== "chunk") continue;
    for (const next of chunk.imports) start.add(next);
    for (const [id, { code }] of Object.entries(chunk.modules)) {
      if (code === null || code === "") continue;
      const name = nameOf(id);
      parts.set(name, [...(parts.get(name) ?? []), code]);
    }
  }
  return [...parts]
    .map(([name, codes]) => ({ name, bytes: compressed(codes.join("\n")) }))
    .sort((one, other) => other.bytes - one.bytes);
}

export function printStartParts(): Plugin {
  return {
    name: "docvault-start-parts",
    apply: "build",
    generateBundle(_options, bundle) {
      for (const { name, bytes } of startParts(bundle)) {
        console.log(`part of the start ${name}: about ${String(bytes)} bytes`);
      }
      const short = (id: string) =>
        id.replaceAll("\\", "/").replace(/^.*\/(?=node_modules\/|src\/)/, "");
      for (const { name, bytes } of startParts(bundle, short)) {
        console.log(`module ${name}: ${String(bytes)}`);
      }
    },
  };
}

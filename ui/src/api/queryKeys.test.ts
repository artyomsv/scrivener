// @vitest-environment node
import { readFileSync } from "node:fs";
import path from "node:path";
import { describe, expect, it } from "vitest";
import { keys, READS } from "./queryKeys";

const readme = readFileSync(
  path.resolve(import.meta.dirname, "../../../docs/spec/README.md"),
  "utf8",
);

interface Endpoint {
  method: string;
  path: string;
  state: string;
}

/** The rows of README 8.1 to 8.6. */
function endpointsOf(text: string): Endpoint[] {
  const part = text.split("\n### 8.1 ")[1]?.split("\n### 8.7 ")[0] ?? "";
  const row =
    /^\| (GET|POST|PUT|PATCH|DELETE) `(\/api\/[^`?]+)[^`]*` \|[^|]*\| ([^|]+) \|/gm;
  return [...part.matchAll(row)].map((match) => ({
    method: match[1] ?? "",
    path: match[2] ?? "",
    state: match[3] ?? "",
  }));
}

/** Paths that read with POST, because no filter and no text stands in an address. */
const READS_WITH_POST = [
  "/api/documents/query",
  "/api/search",
  "/api/agent/runs/preview",
  "/api/periods/compare",
];

/** A GET without a query: a page load, the polling, or a file that is no JSON (part 08, section 3.6). */
const NO_QUERY =
  /^\/api\/(auth\/.*|changes|exports\/.*\/parts\/.*|.*\/content|.*\/image)$/;

type Reads = Readonly<Record<string, readonly [string, string]>>;

function keyProblems(endpoints: Endpoint[], reads: Reads): string[] {
  const read = endpoints.filter(
    ({ method, path: each }) =>
      (method === "GET" && !NO_QUERY.test(each)) ||
      (method === "POST" && READS_WITH_POST.includes(each)),
  );
  const known = new Set(read.map((endpoint) => endpoint.path));
  return [
    ...read.flatMap(({ path: each, state }) => {
      const scope = reads[each]?.[0];
      if (scope === undefined) return [`${each} has no key`];
      return /^V(\+F)?$/.test(state) && scope !== "open"
        ? [`${each} needs an open vault, but its key starts with ${scope}`]
        : [];
    }),
    ...Object.keys(reads)
      .filter((each) => !known.has(each))
      .map((each) => `${each} is no path of the README that a page reads`),
  ];
}

describe("NFR-67: the data of an open vault has a key that starts with open", () => {
  const endpoints = endpointsOf(readme);

  it("for each path of the README", () => {
    expect(endpoints.length).toBeGreaterThan(70);
    expect(endpoints.some(({ state }) => state.startsWith("V"))).toBe(true);
    expect(endpoints.at(-1)?.path).toBe("/api/admin/ops/system");
    expect(keyProblems(endpoints, READS)).toEqual([]);
  });

  it("finds planted faults", () => {
    const others = Object.entries(READS).filter(
      ([each]) => each !== "/api/search",
    );
    const planted: Reads = {
      ...Object.fromEntries(others),
      "/api/uploads": ["login", "upload"],
      "/api/test": ["open", "test"],
    };
    expect(keyProblems(endpoints, planted)).toEqual([
      "/api/uploads needs an open vault, but its key starts with login",
      "/api/search has no key",
      "/api/test is no path of the README that a page reads",
    ]);
  });
});

it("the second part is a kind of /api/changes, or a list that has no notice", () => {
  const list = /^- `kind`: (.+)\.$/m.exec(readme)?.[1] ?? "";
  const kinds = [...list.matchAll(/`([a-z_]+)`/g)].map((match) => match[1]);
  expect(kinds).toContain("value_set");
  const others = new Set(
    Object.values(READS)
      .map(([, kind]) => kind)
      .filter((kind) => !kinds.includes(kind)),
  );
  expect([...others]).toEqual([
    "public_config",
    "me",
    "export",
    "ai_provider",
    "corpus",
    "access_log",
    "operations",
  ]);
});

it("writes the keys of part 08, section 3.2", () => {
  expect(keys.open).toEqual(["open"]);
  expect(keys.document("TEST")).toEqual(["open", "document", "TEST"]);
  expect(keys.values("TEST")).toEqual(["open", "value_set", "TEST"]);
  expect(keys.documentList({ offset: 0 })).toEqual([
    "open",
    "document",
    "list",
    { offset: 0 },
  ]);
  expect(keys.jobs()).toEqual(["login", "job"]);
  expect(keys.consents()).toEqual(["login", "consent"]);
});

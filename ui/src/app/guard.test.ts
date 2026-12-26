import { describe, expect, it } from "vitest";
import { type Decision, decide, isJump } from "./guard";
import { type Needs, PAGES } from "./pages";

const ALL_ROLES = ["corpus-editor", "operator"];
const NEEDS: readonly Needs[] = ["A", "L", "S", "V", "CE", "OP"];

/** The same answer for all pages that are not for everybody. */
function all(decision: Decision): Decision[] {
  return NEEDS.slice(1).map(() => decision);
}

// One row for each app state, in the order of NEEDS. The user has both roles.
const TABLE = new Map<string, readonly Decision[]>([
  ["ANONYMOUS", ["page", ...all("/welcome")]],
  ["NO_VAULT", ["page", "page", "/setup", "/setup", "page", "page"]],
  ["SETUP", ["page", "page", "/setup", "/setup", "page", "page"]],
  ["LOCKED", ["page", "page", "page", "/unlock", "page", "page"]],
  ["OPEN", ["page", "page", "page", "page", "page", "page"]],
  ["CLOSING", ["page", ...all("/settings/account")]],
  ["TEST_UNKNOWN", ["page", ...all("unknown")]],
  ["", ["page", ...all("unknown")]],
  ["open", ["page", ...all("unknown")]],
]);

describe.each([...TABLE])("in the state %j", (appState, decisions) => {
  it.each(NEEDS.map((needs, index) => [needs, decisions[index]] as const))(
    "a page that needs %s: %s",
    (needs, decision) => {
      const page = { pageId: "TEST-page", needs };
      expect(decide(page, { appState, roles: ALL_ROLES })).toBe(decision);
    },
  );
});

it("the set-up does not start again when the vault is ready", () => {
  const setup = (appState: string) =>
    decide({ pageId: "P02", needs: "L" }, { appState, roles: [] });
  expect(setup("NO_VAULT")).toBe("page");
  expect(setup("SETUP")).toBe("page");
  expect(setup("LOCKED")).toBe("/unlock");
});

it("a missing role looks like a page that does not exist", () => {
  const roles = (needs: Needs, ...given: string[]) =>
    decide({ pageId: "P28", needs }, { appState: "OPEN", roles: given });
  expect(roles("CE")).toBe("not_found");
  expect(roles("CE", "operator")).toBe("not_found");
  expect(roles("CE", "corpus-editor")).toBe("page");
  expect(roles("OP")).toBe("not_found");
  expect(roles("OP", "corpus-editor")).toBe("not_found");
  expect(roles("OP", "operator")).toBe("page");
});

it("only some pages stay open while the account is being deleted", () => {
  const open = PAGES.filter(
    (page) =>
      decide(page, { appState: "CLOSING", roles: ALL_ROLES }) === "page",
  );
  expect(open.map(({ pageId }) => pageId)).toEqual([
    "P01",
    "P21",
    "P22",
    "P24",
    "P25",
    "P27",
    "P31",
    "P32",
  ]);
});

it("no jump leads to another jump", () => {
  for (const appState of TABLE.keys()) {
    const user = { appState, roles: ALL_ROLES };
    for (const page of PAGES) {
      const decision = decide(page, user);
      if (!isJump(decision)) continue;
      const target = PAGES.find(({ path }) => path === decision);
      expect(target && decide(target, user)).toBe("page");
    }
  }
});

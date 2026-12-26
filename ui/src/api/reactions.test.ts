// @vitest-environment node
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { ApiFault } from "./apiError";
import { apiFetch } from "./apiFetch";
import { REACTIONS, registerReactions } from "./reactions";
import { connectSession } from "./sessionPort";

const calls: string[] = [];
let ends: (() => void)[] = [];

function named(name: string) {
  return (...values: unknown[]) => {
    const first = typeof values[0] === "string" ? ` ${values[0]}` : "";
    calls.push(`${name}${first}`);
  };
}

/** One call that the server refuses with this code. */
async function refusedWith(code: string): Promise<unknown> {
  const answer = new Response(JSON.stringify({ code }), {
    status: 409,
    headers: { "Content-Type": "application/problem+json" },
  });
  vi.stubGlobal("fetch", () => Promise.resolve(answer));
  return apiFetch("/api/me", { userAction: false }).catch((error: unknown) => {
    calls.push("the page sees the error");
    return error;
  });
}

beforeEach(() => {
  const { signal } = new AbortController();
  connectSession({ openPeriod: () => ({ number: 1, signal }) });
  calls.length = 0;
  ends = [
    // As session and app do it, each with its own part.
    registerReactions({ clear: named("clear") }),
    registerReactions({
      goTo: named("go to"),
      conflict: named("conflict"),
      consent: named("consent"),
    }),
  ];
});

afterEach(() => {
  for (const end of ends) end();
});

it.each([
  ["login_required", ["clear all", "go to /welcome"]],
  ["vault_locked", ["clear opened", "go to /unlock"]],
  ["vault_setup_incomplete", ["go to /setup"]],
  ["account_closing", ["go to /settings/account"]],
  ["version_conflict", ["conflict"]],
  ["consent_required", ["consent"]],
  ["consent_outdated", ["consent"]],
  // Only the one who started the action can run it again (app/freshCheck).
  ["fresh_check_required", []],
  ["check_expired", []],
  ["state_conflict", []],
  ["constructor", []],
])("%s: %j, and then the page sees the error", async (code, expected) => {
  const error = await refusedWith(code);
  expect(calls).toEqual([...expected, "the page sees the error"]);
  expect(error).toBeInstanceOf(ApiFault);
});

it("login_required never goes to Keycloak, and vault_locked never to the login", () => {
  const pages = [...REACTIONS].flatMap(([code, { goTo }]) =>
    goTo === undefined ? [] : [`${code} ${goTo}`],
  );
  expect(pages).toEqual([
    "login_required /welcome",
    "vault_locked /unlock",
    "vault_setup_incomplete /setup",
    "account_closing /settings/account",
  ]);
});

it("a page takes the conflict over while it is there", async () => {
  const end = registerReactions({ conflict: named("comparison") });
  await refusedWith("version_conflict");
  await refusedWith("vault_locked");
  end();
  await refusedWith("version_conflict");
  expect(calls.filter((call) => !call.startsWith("the page"))).toEqual([
    "comparison",
    "clear opened",
    "go to /unlock",
    "conflict",
  ]);
});

it("without a handler the page still gets the error", async () => {
  for (const end of ends) end();
  expect(await refusedWith("vault_locked")).toMatchObject({
    code: "vault_locked",
  });
});

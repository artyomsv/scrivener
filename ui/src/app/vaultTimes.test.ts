import type { QueryClient } from "@tanstack/react-query";
import { beforeEach, expect, it, vi } from "vitest";
import { makeQueryClient } from "../api/queryClient";
import { connectSession } from "../api/sessionPort";
import { meQuery } from "./startQueries";
import { keepEnds, userOf } from "./vaultTimes";

const END = "1970-01-01T00:15:00Z";
const NEWER = {
  idleEndsAt: "1970-01-01T00:20:00Z",
  totalEndsAt: "1970-01-01T01:00:00Z",
};

let client: QueryClient;

beforeEach(() => {
  const { signal } = new AbortController();
  connectSession({ openPeriod: () => ({ number: 1, signal }) });
  client = makeQueryClient();
  client.setQueryData(
    meQuery.queryKey,
    { ...NEWER, appState: "OPEN", roles: [], version: "TEST", idleEndsAt: END },
    { updatedAt: 1 },
  );
});

it("takes newer ends, and the answer does not look newer than it is", () => {
  keepEnds(client, NEWER);
  expect(userOf(client)).toMatchObject({ ...NEWER, appState: "OPEN" });
  expect(client.getQueryState(meQuery.queryKey)?.dataUpdatedAt).toBe(1);
});

it("a poll does not tell the end of the login, so the known one stays", () => {
  const loginEndsAt = "1970-01-01T10:00:00Z";
  keepEnds(client, { ...NEWER, loginEndsAt });
  keepEnds(client, { ...NEWER, idleEndsAt: END });
  expect(userOf(client)).toMatchObject({ idleEndsAt: END, loginEndsAt });
});

it("an answer that is old stays old, so the page asks again", async () => {
  await client.invalidateQueries({ queryKey: meQuery.queryKey });
  keepEnds(client, NEWER);
  expect(userOf(client)?.idleEndsAt).toBe(END);
  expect(client.getQueryState(meQuery.queryKey)?.isInvalidated).toBe(true);
});

it("a question that runs now brings its own ends", async () => {
  const { promise, resolve } = Promise.withResolvers<Response>();
  vi.stubGlobal("fetch", () => promise);
  const question = client.query({ ...meQuery, staleTime: 0 });
  keepEnds(client, NEWER);
  expect(userOf(client)?.idleEndsAt).toBe(END);
  resolve(Response.json({ appState: "LOCKED", roles: [], version: "TEST" }));
  await question;
  expect(userOf(client)?.appState).toBe("LOCKED");
});

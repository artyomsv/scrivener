// @vitest-environment node
import { readFileSync } from "node:fs";
import path from "node:path";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { codeKeys } from "../test/catalogueProblems";
import { watchConsole } from "../test/watchConsole";
import { ApiFault, type Method } from "./apiError";
import { apiFetch, apiFile, type CallOptions } from "./apiFetch";
import { registerReactions } from "./reactions";
import { connectSession, type OpenPeriod } from "./sessionPort";

const REQUEST_ID = "00000000-0000-4000-8000-000000000000";
const server = vi.fn<typeof fetch>();
let period: OpenPeriod;
let endPeriod: () => void;

function newPeriod(number: number): void {
  const end = new AbortController();
  period = { number, signal: end.signal };
  endPeriod = () => {
    newPeriod(number + 1);
    end.abort();
  };
}

function json(body: unknown, status = 200, type = "application/json") {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": `${type}; charset=utf-8` },
  });
}

function problem(status: number, body: object, headers = {}) {
  return new Response(JSON.stringify({ type: "about:blank", ...body }), {
    status,
    headers: { "Content-Type": "application/problem+json", ...headers },
  });
}

/** What the server got in its only call. */
function sent() {
  expect(server).toHaveBeenCalledOnce();
  const [address, request] = server.mock.calls[0] ?? [];
  return { address, request, headers: new Headers(request?.headers) };
}

async function faultOf(answer: Response | Error): Promise<ApiFault> {
  if (answer instanceof Error) server.mockRejectedValueOnce(answer);
  else server.mockResolvedValueOnce(answer);
  const fault: unknown = await apiFetch("/api/me", { userAction: false }).then(
    () => null,
    (error: unknown) => error,
  );
  if (!(fault instanceof ApiFault)) throw new Error("There was no ApiFault");
  return fault;
}

beforeEach(() => {
  newPeriod(1);
  connectSession({ openPeriod: () => period });
  server.mockReset();
  server.mockImplementation(() => Promise.resolve(json({ name: "TEST" })));
  vi.stubGlobal("fetch", server);
});

describe("the request", () => {
  it("asks our origin only, keeps nothing and follows no redirect", async () => {
    const answer = await apiFetch("/api/me", { userAction: false });
    expect(answer).toEqual({ name: "TEST" });
    const { address, request, headers } = sent();
    expect(address).toBe("/api/me");
    expect(request).toMatchObject({
      method: "GET",
      cache: "no-store",
      credentials: "same-origin",
      redirect: "error",
    });
    expect([...headers]).toEqual([["x-requested-with", "JavaScript"]]);
  });

  it.each<[Method, string | null]>([
    ["GET", null],
    ["POST", "1"],
    ["PUT", "1"],
    ["PATCH", "1"],
    ["DELETE", "1"],
  ])("%s has the CSRF header %s", async (method, value) => {
    await apiFetch("/api/account", { method, userAction: false });
    expect(sent().headers.get("X-Docvault-Request")).toBe(value);
    expect(sent().headers.get("X-Requested-With")).toBe("JavaScript");
  });

  it("names the action of a person, the check and the key", async () => {
    await apiFetch("/api/exports", {
      method: "POST",
      json: { note: "TEST" },
      userAction: true,
      checkId: "TEST-check",
      idempotencyKey: "TEST-key",
      loginMark: "TEST-mark",
    });
    const { request, headers } = sent();
    expect(headers.get("X-Docvault-Activity")).toBe("user");
    expect(headers.get("X-Docvault-Check")).toBe("TEST-check");
    expect(headers.get("Idempotency-Key")).toBe("TEST-key");
    expect(headers.get("X-Docvault-Login")).toBe("TEST-mark");
    expect(headers.get("Content-Type")).toBe("application/json");
    expect(request?.body).toBe('{"note":"TEST"}');
  });

  it("sends raw bytes as they are", async () => {
    const raw = new Uint8Array(32);
    await apiFetch("/api/vault/checks/{checkId}/unlock-key", {
      method: "PUT",
      ids: { checkId: "TEST" },
      raw,
      userAction: true,
    });
    const { request, headers } = sent();
    expect(request?.body).toBe(raw);
    expect(headers.get("Content-Type")).toBe("application/octet-stream");
  });

  it("fills the path and the query", async () => {
    await apiFetch("/api/documents/{documentId}/pages/{page}/text", {
      ids: { documentId: "TEST/1?", page: 2 },
      query: { offset: 0, confirm: "frozen" },
      userAction: false,
    });
    expect(sent().address).toBe(
      "/api/documents/TEST%2F1%3F/pages/2/text?offset=0&confirm=frozen",
    );
  });

  it("refuses a path without its ID", async () => {
    await expect(
      apiFetch("/api/jobs/{jobId}", { userAction: false }),
    ).rejects.toThrow("The path needs jobId");
    expect(server).not.toHaveBeenCalled();
  });

  it("does not compile without userAction", () => {
    // @ts-expect-error The caller must decide.
    const options: CallOptions = { method: "GET" };
    expect(options.userAction).toBeUndefined();
  });
});

describe("the answer", () => {
  it("is undefined for 204", async () => {
    server.mockResolvedValueOnce(new Response(null, { status: 204 }));
    await expect(
      apiFetch("/api/vault/lock", { method: "POST", userAction: true }),
    ).resolves.toBeUndefined();
  });

  it.each([
    ["another type", new Response("{}")],
    [
      "broken JSON",
      new Response("{CANARY-text", {
        headers: { "Content-Type": "application/json" },
      }),
    ],
  ])("that is not readable is internal_error: %s", async (_title, answer) => {
    const fault = await faultOf(answer);
    expect(fault).toMatchObject({ status: 200, code: "internal_error" });
  });
});

describe("a file", () => {
  const PATH = "/api/documents/{documentId}/content";
  const options = { ids: { documentId: "TEST" }, userAction: true };

  it("comes as it is, whatever its type says", async () => {
    server.mockResolvedValueOnce(
      new Response("%PDF-1.4 TEST", {
        headers: { "Content-Type": "application/octet-stream" },
      }),
    );
    const file = await apiFile(PATH, options);
    expect(await file.text()).toBe("%PDF-1.4 TEST");
    const { address, headers } = sent();
    expect(address).toBe("/api/documents/TEST/content");
    expect(headers.get("X-Docvault-Activity")).toBe("user");
  });

  it("that ends too early is no file", async () => {
    const broken = new Response("TEST");
    vi.spyOn(broken, "blob").mockRejectedValue(new TypeError("CANARY-text"));
    server.mockResolvedValueOnce(broken);
    const fault: unknown = await apiFile(PATH, options).catch(
      (error: unknown) => error,
    );
    expect(fault).toMatchObject({ status: 0, code: "network" });
    expect(String(fault)).not.toContain("CANARY");
  });

  it("that the service refuses keeps the code", async () => {
    server.mockResolvedValueOnce(problem(409, { code: "old_key_missing" }));
    await expect(apiFile(PATH, options)).rejects.toMatchObject({
      status: 409,
      code: "old_key_missing",
    });
  });

  it("of an old period is thrown away", async () => {
    server.mockImplementationOnce(() => {
      endPeriod();
      return Promise.resolve(new Response("CANARY-file"));
    });
    await expect(apiFile(PATH, options)).rejects.toMatchObject({
      name: "AbortError",
    });
  });
});

describe("an error", () => {
  it("has all facts of problem+json", async () => {
    const fields = [{ name: "limit", code: "too_large" }];
    const fault = await faultOf(
      problem(
        400,
        {
          code: "invalid_field",
          requestId: REQUEST_ID,
          fields: [...fields, "TEST", { name: 1 }],
        },
        { "Retry-After": "5" },
      ),
    );
    expect(fault).toMatchObject({
      status: 400,
      code: "invalid_field",
      requestId: REQUEST_ID,
      retryAfterSeconds: 5,
      fields,
      method: "GET",
    });
  });

  it("NFR-68: keeps each code of README 11.2", async () => {
    const readme = readFileSync(
      path.resolve(import.meta.dirname, "../../../docs/spec/README.md"),
      "utf8",
    );
    const codes = codeKeys(readme)
      .filter((key) => key.startsWith("error."))
      .map((key) => key.replace("error.", ""));
    expect(codes).toContain("vault_locked");
    for (const code of codes) {
      expect((await faultOf(problem(409, { code }))).code).toBe(code);
    }
  });

  it.each([
    [401, "login_required"],
    [499, "login_required"],
    [413, "file_too_large"],
    [429, "too_many_requests"],
    [502, "service_unavailable"],
    [503, "service_unavailable"],
    [504, "service_unavailable"],
    [500, "internal_error"],
    [404, "internal_error"],
  ])("%d without a body is %s", async (status, code) => {
    expect(await faultOf(new Response(null, { status }))).toMatchObject({
      status,
      code,
    });
    // A page of nginx itself
    const page = new Response("<h1>TEST</h1>", {
      status,
      headers: { "Content-Type": "text/html" },
    });
    expect((await faultOf(page)).code).toBe(code);
  });

  it("without a connection is network", async () => {
    const fault = await faultOf(new TypeError("CANARY-host"));
    expect(fault).toMatchObject({ status: 0, code: "network" });
  });

  it("takes the request ID of the header, and no other text", async () => {
    const headers = { "X-Request-Id": REQUEST_ID };
    const fromHeader = await faultOf(
      new Response(null, { status: 500, headers }),
    );
    expect(fromHeader.requestId).toBe(REQUEST_ID);
    const other = await faultOf(
      problem(500, { requestId: "CANARY-1" }, { "Retry-After": "CANARY-2" }),
    );
    expect(other.requestId).toBeUndefined();
    expect(other.retryAfterSeconds).toBeUndefined();
  });

  it("NFR-67: with a CANARY- text leaves nothing in the console or in the error text", async () => {
    const lines = watchConsole();
    const answers = [
      problem(500, { code: "internal_error", detail: "CANARY-1" }),
      new Response('{"code": CANARY-2', {
        status: 500,
        headers: { "Content-Type": "application/problem+json" },
      }),
      new TypeError("CANARY-3"),
    ];
    for (const answer of answers) {
      const fault = await faultOf(answer);
      expect(
        `${String(fault)} ${fault.stack ?? ""} ${JSON.stringify(fault)}`,
      ).not.toContain("CANARY-");
      expect(fault.cause).toBeUndefined();
    }
    expect(lines).toEqual([]);
  });
});

describe("the open period", () => {
  /** A server that answers when the test says so, and that ignores the abort signal. */
  function lateServer() {
    const late = Promise.withResolvers<Response>();
    server.mockReturnValueOnce(late.promise);
    return late;
  }

  it("throws a late answer of an old period away", async () => {
    const late = lateServer();
    const call = apiFetch("/api/vault", { userAction: false });
    endPeriod();
    late.resolve(json({ name: "CANARY-1" }));
    await expect(call).rejects.toMatchObject({ name: "AbortError" });
  });

  it("looks also at the number of the period", async () => {
    const late = lateServer();
    const call = apiFetch("/api/vault", { userAction: false });
    newPeriod(2);
    late.resolve(json({ name: "CANARY-1" }));
    await expect(call).rejects.toMatchObject({ name: "AbortError" });
  });

  it("does not react to a late error of an old period", async () => {
    const clear = vi.fn();
    const end = registerReactions({ clear });
    const late = lateServer();
    const call = apiFetch("/api/vault", { userAction: false });
    endPeriod();
    late.resolve(problem(423, { code: "vault_locked" }));
    await expect(call).rejects.toMatchObject({ name: "AbortError" });
    expect(clear).not.toHaveBeenCalled();
    end();
  });

  it("leaves only the own code of the caller to the caller", async () => {
    const clear = vi.fn();
    const end = registerReactions({ clear, goTo: vi.fn() });
    const options = { userAction: false, ownCode: "vault_locked" };
    server.mockResolvedValueOnce(problem(423, { code: "vault_locked" }));
    await expect(apiFetch("/api/me", options)).rejects.toMatchObject({
      code: "vault_locked",
    });
    expect(clear).not.toHaveBeenCalled();
    server.mockResolvedValueOnce(problem(401, { code: "login_required" }));
    await expect(apiFetch("/api/me", options)).rejects.toMatchObject({
      code: "login_required",
    });
    expect(clear).toHaveBeenCalledExactlyOnceWith("all");
    end();
  });

  it("joins its signal with the one of the caller", async () => {
    const caller = new AbortController();
    const options = { userAction: false, signal: caller.signal };
    const late = lateServer();
    const call = apiFetch("/api/me", options);
    const signal = sent().request?.signal;
    expect(signal?.aborted).toBe(false);
    caller.abort();
    expect(signal?.aborted).toBe(true);
    late.reject(new Error("TEST"));
    await expect(call).rejects.toMatchObject({ name: "AbortError" });

    server.mockClear();
    const next = lateServer();
    const other = new AbortController();
    const second = apiFetch("/api/me", { ...options, signal: other.signal });
    endPeriod();
    expect(sent().request?.signal?.aborted).toBe(true);
    next.reject(new Error("TEST"));
    await expect(second).rejects.toMatchObject({ name: "AbortError" });
  });
});

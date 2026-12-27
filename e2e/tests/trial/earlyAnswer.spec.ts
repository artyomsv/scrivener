import type { Page } from "@playwright/test";
import { signIn } from "../../fixtures/login.ts";
import { expectRefusal } from "../../fixtures/listeners.ts";
import { test } from "../../fixtures/login.ts";

// TRIAL, never merge. A wrong file, and then at once the next POST. What does the browser lose or double?

interface Round {
  delay: number;
  put: string;
  post: string;
}

async function openVault(page: Page): Promise<void> {
  await page.evaluate(async () => {
    const send = async (
      method: string,
      path: string,
      body: BodyInit,
      type: string,
      wanted: number,
    ) => {
      const answer = await fetch(path, {
        method,
        body,
        headers: {
          "Content-Type": type,
          "X-Docvault-Request": "1",
          "X-Requested-With": "JavaScript",
          "Idempotency-Key": crypto.randomUUID(),
        },
      });
      const text = await answer.text();
      if (answer.status !== wanted)
        throw new Error(`TRIAL ${path}: ${String(answer.status)}`);
      return text === "" ? {} : (JSON.parse(text) as { id: string });
    };
    const json = "application/json";
    await send("POST", "/api/vault", "{}", json, 201);
    for (const kind of ["VAULT_CODE", "RECOVERY_KEY"]) {
      const key = `TEST-key-${kind}`.padEnd(32, "0").slice(0, 32);
      const method = (await send(
        "POST",
        "/api/vault/methods",
        JSON.stringify({ kind }),
        json,
        201,
      )) as { id: string };
      for (const purpose of ["ENROL_METHOD", "TEST_METHOD"]) {
        const check = (await send(
          "POST",
          "/api/vault/checks",
          JSON.stringify({ purpose, methodKind: kind, methodId: method.id }),
          json,
          201,
        )) as { id: string };
        await send(
          "PUT",
          `/api/vault/checks/${check.id}/unlock-key`,
          key,
          "application/octet-stream",
          200,
        );
      }
    }
  });
}

async function rounds(
  page: Page,
  way: "xhr" | "fetch",
  size: number,
  count: number,
): Promise<{ sent: number; result: Round[] }> {
  return page.evaluate(
    async ([way, size, count]) => {
      const common = {
        "X-Docvault-Request": "1",
        "X-Requested-With": "JavaScript",
      };
      const wait = (ms: number) =>
        new Promise((resolve) => setTimeout(resolve, ms));
      let sent = 0;
      let id = "";
      const announce = async () => {
        sent += 1;
        try {
          const answer = await fetch("/api/uploads", {
            method: "POST",
            headers: {
              ...common,
              "Content-Type": "application/json",
              "Idempotency-Key": crypto.randomUUID(),
            },
            body: JSON.stringify({
              name: "TEST-wrong.pdf",
              sizeBytes: size,
              mediaType: "application/pdf",
            }),
          });
          const text = await answer.text();
          if (answer.status === 201) id = (JSON.parse(text) as { id: string }).id;
          return String(answer.status);
        } catch (e) {
          return `LOST ${String(e)}`;
        }
      };
      const file = new File([new Uint8Array(size)], "TEST-wrong.pdf");
      const put = () => {
        const path = `/api/uploads/${id}/content`;
        const headers = { ...common, "Content-Type": "application/octet-stream" };
        if (way === "fetch") {
          return fetch(path, { method: "PUT", headers, body: file }).then(
            async (answer) => {
              await answer.text();
              return String(answer.status);
            },
            (e: unknown) => `LOST ${String(e)}`,
          );
        }
        return new Promise<string>((resolve) => {
          const request = new XMLHttpRequest();
          request.open("PUT", path);
          for (const [name, value] of Object.entries(headers))
            request.setRequestHeader(name, value);
          request.onload = () => {
            resolve(String(request.status));
          };
          request.onerror = () => {
            resolve("LOST");
          };
          request.send(file);
        });
      };
      const result = [];
      await announce();
      for (let number = 0; number < count; number += 1) {
        // Below the limit of 20 requests in a second.
        await wait(150);
        const delay = number % 2 === 0 ? 0 : number % 20;
        const first = await put();
        if (delay > 0) await wait(delay);
        const post = await announce();
        result.push({ delay, put: first, post });
        if (post !== "201") await announce();
      }
      return { sent, result };
    },
    [way, size, count] as const,
  );
}

function countOf(values: string[]): Record<string, number> {
  const counts: Record<string, number> = {};
  for (const value of values) counts[value] = (counts[value] ?? 0) + 1;
  return counts;
}

test("TRIAL early answer", async ({ page, makeUser, browserName }) => {
  test.setTimeout(400_000);
  await signIn(page, await makeUser("is set up"));
  await openVault(page);
  await page.goto("/privacy");
  for (let number = 0; number < 600; number += 1)
    expectRefusal(page, { path: /content$/, status: 422 });

  const connections: Record<string, number> = {};
  if (browserName === "chromium") {
    const session = await page.context().newCDPSession(page);
    await session.send("Network.enable");
    let last = -1;
    const methods = new Map<string, string>();
    session.on("Network.requestWillBeSent", ({ requestId, request }) =>
      methods.set(requestId, request.method),
    );
    const note = (name: string) => {
      connections[name] = (connections[name] ?? 0) + 1;
    };
    session.on("Network.responseReceived", ({ requestId, response }) => {
      const { pathname } = new URL(response.url);
      if (pathname.endsWith("/content")) {
        last = response.connectionId;
        const kept = Object.entries(response.headers).find(
          ([name]) => name.toLowerCase() === "connection",
        );
        note(`PUT ${response.protocol ?? "?"} Connection: ${kept?.[1] ?? "none"}`);
      } else if (
        pathname === "/api/uploads" &&
        methods.get(requestId) === "POST"
      ) {
        note(
          response.connectionId === last
            ? "POST on the connection of the PUT"
            : `POST on another connection, reused ${String(response.connectionReused)}`,
        );
      }
    });
  }
  let total = 0;
  for (const [way, size, count] of [
    ["xhr", 6_000_000, 200],
    ["fetch", 6_000_000, 200],
    ["xhr", 40_000_000, 50],
  ] as const) {
    const { sent, result } = await rounds(page, way, size, count);
    total += sent;
    console.log(
      `TRIAL ${browserName} ${way} ${String(size)} rounds ${String(result.length)}`,
      "PUT",
      JSON.stringify(countOf(result.map(({ put }) => put))),
      "POST",
      JSON.stringify(countOf(result.map(({ post }) => post))),
      "delays of the lost",
      JSON.stringify(
        result.filter(({ post }) => post !== "201").map(({ delay }) => delay),
      ),
    );
  }
  console.log(`TRIAL ${browserName} POST sent by the page: ${String(total)}`);
  console.log(`TRIAL ${browserName} ${JSON.stringify(connections)}`);
});

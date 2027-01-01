import type { Page } from "@playwright/test";
import { formsOf, secretOf } from "./codeText.ts";

// T-VCO-12: each place in which a vault code could stay after its use. A line in the console is no
// place here, because the listeners make each test with one red, and e2e/self-test plants it. Nobody
// can search the memory of JavaScript: a text that was in a field stays there for some time.

/** Collects each request of the browser from now on: address, headers and body. */
export function watchRequests(page: Page): string[] {
  const requests: string[] = [];
  page.context().on("request", (request) => {
    requests.push(
      [
        `${request.method()} ${request.url()}`,
        JSON.stringify(request.headers()),
        request.postDataBuffer()?.toString("latin1") ?? "",
      ].join("\n"),
    );
  });
  return requests;
}

/** Without the files of the page: a font comes with its first letter. */
export function callsOf(requests: readonly string[]): readonly string[] {
  return requests.filter((request) => !/^GET \S+\/assets\//.test(request));
}

const KEY_CALL = /^PUT \S+\/api\/vault\/checks\/[^/\s]+\/unlock-key$/;
/** The one request that may hold an unlock key: its body is the 32 bytes and nothing else. */
export const KEY_REQUEST =
  "PUT /api/vault/checks/(id)/unlock-key, application/octet-stream, 32 bytes";

/** A name for a message. It has no ID, and no value of a header or a body. */
function nameOf(call: string, headers: string, body: string): string {
  const [method = "", address = ""] = call.split(" ");
  const path = new URL(address).pathname.replaceAll(/[^/]*\d[^/]*/g, "(id)");
  const { "content-type": type = "no type" } = JSON.parse(headers) as Record<
    string,
    string
  >;
  return `${method} ${path}, ${type}, ${String(body.length)} bytes`;
}

/** Each request that holds the unlock key of the last key call, in any usual form. One is the call itself. */
export function holdersOfKey(requests: readonly string[]): string[] {
  const parts = requests.map((text) => {
    const [call = "", headers = "", ...body] = text.split("\n");
    return { text, call, headers, body: body.join("\n") };
  });
  const key = parts.findLast(({ call }) => KEY_CALL.test(call))?.body ?? "";
  if (key === "") throw new Error("No request took an unlock key.");
  const forms = formsOf(Buffer.from(key, "latin1"));
  return parts
    .filter(({ text }) => forms.some((form) => text.includes(form)))
    .map(({ call, headers, body }) => nameOf(call, headers, body));
}

/** What the page keeps, by the name of the place. */
export function keptBy(page: Page): Promise<Record<string, string[]>> {
  return page.evaluate(async () => {
    const { navigation } = window as unknown as {
      navigation: { entries: () => { url: string | null }[] };
    };
    const fields = [...document.forms].flatMap((form) => [...form.elements]);
    const textOfField = (field: Element): string =>
      field instanceof HTMLInputElement ? field.value : "";
    // Without the getters of the browser: some of them write a warning.
    const globals = Object.values(
      Object.getOwnPropertyDescriptors<object>(window),
    ).map(({ value }: { value?: unknown }): string => {
      if (typeof value !== "string" && typeof value !== "object") return "";
      try {
        return JSON.stringify(value);
      } catch {
        // A list that holds itself, for example the window.
        return "";
      }
    });
    return {
      address: [location.href],
      title: [document.title],
      // The recovery key is typed into 9 fields, so also look at all fields of a form together.
      field: [
        ...fields.map(textOfField),
        ...[...document.forms].map((form) =>
          [...form.elements].map(textOfField).join(""),
        ),
      ],
      history: [
        JSON.stringify(history.state),
        ...navigation.entries().map(({ url }) => url ?? ""),
      ],
      "local storage": [JSON.stringify(localStorage)],
      "session storage": [JSON.stringify(sessionStorage)],
      global: [window.name, ...globals],
      // The app has none of them (part 08, section 2.2), so each one is a finding.
      database: (await indexedDB.databases()).map(() => "ANY"),
      cache: (await caches.keys()).map(() => "ANY"),
    };
  });
}

/** Pages with a sheet write a code in parts, so nobody finds the whole text in the HTML. */
async function textOf(page: Page): Promise<string> {
  const text = await page.evaluate(() => document.body.textContent);
  return text.replaceAll(/[\s-]/g, "");
}

/** True as long as the page shows the parts of the code. The last group can stand apart. */
export async function isShown(page: Page, code: string): Promise<boolean> {
  const groups = code.split("-").slice(0, -1).join("");
  return (await textOf(page)).includes(groups);
}

/** The places that hold the code or its 20 bytes, in any usual form. */
export async function placesOfCode(
  page: Page,
  requests: readonly string[],
  code: string,
): Promise<string[]> {
  const plain = code.replaceAll("-", "");
  const hidden = [code, plain, ...formsOf(secretOf(code))].concat(
    [code, plain].flatMap((text) => formsOf(Buffer.from(text))),
  );
  const places: Record<string, readonly string[]> = {
    request: requests,
    page: [await page.content()],
    cookie: [JSON.stringify(await page.context().cookies())],
    ...(await keptBy(page)),
  };
  return Object.entries(places)
    .filter(([, texts]) =>
      texts.some(
        (text) =>
          text === "ANY" ||
          hidden.some((each) =>
            text.toUpperCase().includes(each.toUpperCase()),
          ),
      ),
    )
    .map(([place]) => place)
    .sort();
}

import { readFileSync } from "node:fs";
import path from "node:path";
import { beforeEach, expect, it } from "vitest";
import { orStartHelp } from "./startHelp";

const HTML = readFileSync(
  path.resolve(import.meta.dirname, "../../index.html"),
  "utf8",
);
const TITLE = "Die App lädt nicht. The app does not load.";

function help(): Element {
  const element = document.querySelector(".start-help");
  if (element === null) throw new Error("index.html has no start help");
  return element;
}

beforeEach(() => {
  const { body, title } = new DOMParser().parseFromString(HTML, "text/html");
  document.head.replaceChildren();
  document.title = title;
  expect(document.title).toBe("Start");
  document.body.replaceChildren(...body.childNodes);
});

it("shows the text at once when a file does not load", async () => {
  expect(await orStartHelp(Promise.reject(new TypeError("TEST")))).toBe(false);
  expect(help().hasAttribute("data-failed")).toBe(true);
  expect(document.title).toBe(TITLE);
});

it("a good start leaves no trace", async () => {
  expect(await orStartHelp(Promise.resolve())).toBe(true);
  help().dispatchEvent(new Event("animationstart"));
  expect(help().hasAttribute("data-failed")).toBe(false);
  expect(document.querySelector("title")).toBeNull();
});

it("a slow start names the tab only until the app is there", async () => {
  const { promise, resolve } = Promise.withResolvers<undefined>();
  const start = orStartHelp(promise);
  help().dispatchEvent(new Event("animationstart"));
  expect(document.title).toBe(TITLE);
  resolve(undefined);
  expect(await start).toBe(true);
  expect(document.querySelector("title")).toBeNull();
});

it("each text is there in German and in English", () => {
  for (const name of ["h1", "a"]) {
    const parts = help().querySelectorAll(`${name} span`);
    expect([...parts].map((part) => part.getAttribute("lang"))).toEqual([
      "de",
      "en",
    ]);
  }
  expect(help().querySelectorAll("p[lang=de], p[lang=en]")).toHaveLength(2);
});

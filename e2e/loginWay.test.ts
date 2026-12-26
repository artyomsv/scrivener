import { expect, it } from "vitest";
import { LoginWay } from "./fixtures/loginWay.ts";

const APP = "https://app.localhost";
const LOGIN = "https://id.localhost";

it("knows a file of the login page only while the tab goes there", () => {
  const way = new LoginWay<object>(LOGIN);
  const tab = {};
  expect(way.isFile(tab, LOGIN, "firefox")).toBe(false);
  way.starts(tab, APP);
  expect(way.isFile(tab, LOGIN, "firefox")).toBe(false);
  way.starts(tab, LOGIN);
  expect(way.isFile(tab, LOGIN, "firefox")).toBe(true);
  way.ends(tab);
  expect(way.isFile(tab, LOGIN, "firefox")).toBe(false);
});

it("finds each planted other request on the way to the login page", () => {
  const way = new LoginWay<object>(LOGIN);
  const tab = {};
  way.starts(tab, LOGIN);
  expect(way.isFile(tab, "https://other.localhost", "firefox")).toBe(false);
  expect(way.isFile({}, LOGIN, "firefox")).toBe(false);
  expect(way.isFile(tab, LOGIN, "chromium")).toBe(false);
  expect(way.isFile(tab, LOGIN, "webkit")).toBe(false);
  // The way goes back to the app.
  way.starts(tab, APP);
  expect(way.isFile(tab, LOGIN, "firefox")).toBe(false);
});

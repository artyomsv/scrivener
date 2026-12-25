import { describe, expect, it } from "vitest";
import { targetOf } from "./target.ts";

const LOCAL_STACK = {
  baseUrl: "https://app.localhost:8443",
  loginUrl: "https://id.localhost:8444",
  userSource: "local",
};

describe("target of the tests", () => {
  it("is the local stack without a variable", () => {
    expect(targetOf({})).toEqual(LOCAL_STACK);
  });

  it("comes from the three variables", () => {
    expect(
      targetOf({
        E2E_BASE_URL: "https://test-app.localhost",
        E2E_LOGIN_URL: "https://test-id.localhost/test",
        E2E_USER_SOURCE: "stage",
      }),
    ).toEqual({
      baseUrl: "https://test-app.localhost",
      loginUrl: "https://test-id.localhost/test",
      userSource: "stage",
    });
  });

  it("takes the folder and the name of the run from the script", () => {
    expect(
      targetOf({ E2E_SECRETS_FOLDER: "TEST-folder", E2E_RUN: "TEST-run" }),
    ).toEqual({
      ...LOCAL_STACK,
      secretsFolder: "TEST-folder",
      run: "TEST-run",
    });
  });

  it.each([
    ["E2E_BASE_URL", ""],
    ["E2E_BASE_URL", "test-app.localhost"],
    ["E2E_BASE_URL", "http://test-app.localhost"],
    ["E2E_LOGIN_URL", ""],
    ["E2E_LOGIN_URL", "http://test-id.localhost"],
    ["E2E_USER_SOURCE", ""],
    ["E2E_USER_SOURCE", "TEST-unknown"],
    ["E2E_USER_SOURCE", "Local"],
  ])("refuses %s with the value '%s'", (name, value) => {
    expect(() => targetOf({ [name]: value })).toThrow(`${name} must be`);
  });

  it("does not show a wrong address", () => {
    const wrong = { E2E_BASE_URL: "http://test-app.localhost" };
    expect(() => targetOf(wrong)).not.toThrow("test-app");
  });
});

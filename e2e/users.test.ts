import { mkdtempSync, readFileSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { nameOf, SecretValues, Users } from "./fixtures/users.ts";

describe("users of the browser tests", () => {
  let folder = "";
  beforeEach(() => {
    folder = mkdtempSync(path.join(tmpdir(), "TEST-"));
  });
  afterEach(() => {
    rmSync(folder, { recursive: true });
  });

  it("have a name with the run, the worker and a number", () => {
    expect(nameOf("run", 2, 13)).toBe("TEST-e2e-run-2-13");
    expect(nameOf("run", 21, 3)).not.toBe(nameOf("run", 2, 13));
  });

  it("have one line in their file for each secret value", () => {
    const place = path.join(folder, "e2e");
    const secrets = new SecretValues(place, "TEST-user", "CANARY-password");
    secrets.add("CANARY-key", "", "CANARY-password");
    secrets.add("CANARY-key", "CANARY-cookie");
    expect(readFileSync(path.join(place, "TEST-user"), "utf8")).toBe(
      "CANARY-password\nCANARY-key\nCANARY-cookie\n",
    );
  });

  it("are never used by a second worker", () => {
    new SecretValues(folder, "TEST-user", "CANARY-password");
    expect(() => new SecretValues(folder, "TEST-user", "CANARY-other")).toThrow(
      "EEXIST",
    );
  });

  it("are not made without the script that knows the secrets folder", async () => {
    await expect(new Users(0).make("is missing")).rejects.toThrow(
      "only with ci/browser-tests.sh",
    );
  });
});

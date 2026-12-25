import { randomBytes } from "node:crypto";
import { appendFileSync, mkdirSync, writeFileSync } from "node:fs";
import { readFile } from "node:fs/promises";
import path from "node:path";
import { target } from "../target.ts";

// Users for the browser tests (part 11, section 7.3). They are made in the Keycloak of the local stack
// by the client docvault-accounts, which can only manage users.

const CLIENT = "docvault-accounts";
const LIMIT_MS = 20_000;

export interface TestUser {
  readonly id: string;
  readonly name: string;
  readonly password: string;
  /** The key of the second factor. Undefined: the first login sets it up. */
  readonly key: string | undefined;
  readonly secrets: SecretValues;
}

/** No other worker and no other run has this name. */
export function nameOf(run: string, worker: number, count: number): string {
  return ["TEST-e2e", run, String(worker), String(count)].join("-");
}

/**
 * The secret values of one user, one in each line of an own file in the secrets folder of the stack. No
 * artifact takes this folder. ci/report-guard.sh and ci/hide-secrets.sh search for each line of it.
 */
export class SecretValues {
  readonly #file: string;
  readonly #known = new Set<string>();

  /** Stops when the file exists, so two workers never have the same user. */
  constructor(folder: string, name: string, first: string) {
    mkdirSync(folder, { recursive: true, mode: 0o700 });
    this.#file = path.join(folder, name);
    writeFileSync(this.#file, `${first}\n`, { flag: "wx", mode: 0o600 });
    this.#known.add(first);
  }

  add(...values: string[]): void {
    for (const value of values) {
      if (value === "" || this.#known.has(value)) continue;
      this.#known.add(value);
      appendFileSync(this.#file, `${value}\n`);
    }
  }
}

function fromTheScript(value: string | undefined): string {
  if (value === undefined) {
    throw new Error("Start tests with a user only with ci/browser-tests.sh.");
  }
  return value;
}

/** No message of this file holds a value or an answer. */
async function answerOf(place: string, request: RequestInit) {
  return fetch(new URL(place, target.loginUrl), {
    ...request,
    signal: AbortSignal.timeout(LIMIT_MS),
  });
}

async function accessToken(): Promise<string> {
  const file = path.join(fromTheScript(target.secretsFolder), "oidc_accounts");
  const answer = await answerOf(
    "/realms/docvault/protocol/openid-connect/token",
    {
      method: "POST",
      body: new URLSearchParams({
        grant_type: "client_credentials",
        client_id: CLIENT,
        client_secret: await readFile(file, "utf8"),
      }),
    },
  );
  if (!answer.ok) {
    throw new Error(`${CLIENT} gets no token: ${String(answer.status)}`);
  }
  const { access_token: token } = (await answer.json()) as {
    access_token: string;
  };
  return token;
}

async function manage(method: string, place: string, body: object | null) {
  return answerOf(`/admin/realms/docvault/users${place}`, {
    method,
    headers: {
      Authorization: `Bearer ${await accessToken()}`,
      "Content-Type": "application/json",
    },
    body: body === null ? null : JSON.stringify(body),
  });
}

function expectStatus(title: string, wanted: number, { status }: Response) {
  if (status !== wanted) {
    throw new Error(`${title}: Keycloak answers ${String(status)}`);
  }
}

const random = () => randomBytes(16).toString("hex");

function credentialsOf(password: string, key: string | undefined): object[] {
  const first = { type: "password", value: password, temporary: false };
  if (key === undefined) return [first];
  const kind = {
    subType: "totp",
    algorithm: "HmacSHA1",
    digits: 6,
    period: 30,
    counter: 0,
  };
  return [
    first,
    {
      type: "otp",
      secretData: JSON.stringify({ value: key }),
      credentialData: JSON.stringify(kind),
    },
  ];
}

/** The users of one worker. */
export class Users {
  readonly #worker: number;
  readonly #ids: string[] = [];
  #count = 0;

  constructor(worker: number) {
    if (target.userSource !== "local") {
      throw new Error("Only the local stack can make users (E33-13).");
    }
    this.#worker = worker;
  }

  async make(secondFactor: "is set up" | "is missing"): Promise<TestUser> {
    this.#count += 1;
    const name = nameOf(fromTheScript(target.run), this.#worker, this.#count);
    const folder = path.join(fromTheScript(target.secretsFolder), "e2e");
    const key = secondFactor === "is set up" ? random() : undefined;
    let password = random();
    const secrets = new SecretValues(folder, name, password);
    if (key !== undefined) secrets.add(key);

    const send = () =>
      manage("POST", "", {
        username: name,
        enabled: true,
        credentials: credentialsOf(password, key),
      });
    let answer = await send();
    // The list of refused passwords also refuses about 1 of 1800 random ones (part 09, section 11).
    for (let more = 2; answer.status === 400 && more > 0; more -= 1) {
      password = random();
      secrets.add(password);
      answer = await send();
    }
    expectStatus("make a user", 201, answer);
    const id = answer.headers.get("Location")?.split("/").at(-1) ?? "";
    this.#ids.push(id);
    if (key !== undefined) {
      // Keycloak gives this task to each new user, also when the second factor is there.
      const done = await manage("PUT", `/${id}`, { requiredActions: [] });
      expectStatus("take away the set-up of the second factor", 204, done);
    }
    return { id, name, password, key, secrets };
  }

  async deleteAll(): Promise<void> {
    for (const id of this.#ids) {
      const answer = await manage("DELETE", `/${id}`, null);
      expectStatus("delete a user", 204, answer);
    }
  }
}

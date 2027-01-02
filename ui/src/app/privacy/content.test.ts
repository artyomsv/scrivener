// @vitest-environment node
import { readFileSync } from "node:fs";
import path from "node:path";
import PO from "pofile";
import { describe, expect, it } from "vitest";
import { KEPT, READERS, RIGHTS, STORED } from "./content";

const ROOT = path.resolve(import.meta.dirname, "../../../..");

function read(file: string): string {
  return readFileSync(path.join(ROOT, file), "utf8");
}

function textsOf(language: string): Map<string, string> {
  const file = read(`ui/src/i18n/locales/${language}.po`);
  return new Map(
    PO.parse(file).items.map(({ msgid, msgstr }) => [msgid, msgstr.join("")]),
  );
}

const PROMISES = [
  "promise.copy",
  "promise.no_key",
  "promise.session",
  "promise.ai",
];

describe("the promises", () => {
  const section = read("docs/architecture.md")
    .split("## 4.2 ")[1]
    ?.split("\n## ")[0];

  it("are the true sentences of the architecture, all of them", () => {
    const sentences = [
      ...(section ?? "").matchAll(/^- \*\*True:\*\* "(.+)"$/gm),
    ].map((match) => match[1]);
    const texts = textsOf("en");
    expect(PROMISES.map((key) => texts.get(key))).toEqual(sentences);
  });

  it("name who can still read, in the words of the architecture", () => {
    const sentence = textsOf("en").get("privacy.reads_while") ?? "";
    expect(sentence).toMatch(/^The server and the AI provider read text/);
    expect(section).toContain(sentence);
  });

  it.each(["en", "de"])("are the texts of part 08 in %s", (language) => {
    const specification = read("docs/spec/08-user-interface.md");
    const texts = textsOf(language);
    for (const key of PROMISES) {
      const row = specification
        .split("\n")
        .find((line) => line.startsWith(`| \`${key}\` |`));
      expect(row).toContain(`| ${texts.get(key) ?? "TEST no text"} |`);
    }
  });
});

it("only these facts are true today", () => {
  // Who finishes a function changes its mark, the text version and this list.
  const facts = [...STORED, ...READERS, ...KEPT, ...RIGHTS];
  expect(
    facts.filter(({ state }) => state === "now").map(({ id }) => id),
  ).toEqual([
    "stored_login",
    "stored_password",
    "stored_events",
    "stored_device",
    "stored_account",
    "stored_cookie",
    "stored_browser",
    "stored_keys",
    "stored_sessions",
    "stored_files",
    "stored_sizes",
    "stored_log",
    "stored_deletions",
    "stored_requests",
    "stored_backups",
    "read_login",
    "read_times",
    "read_files",
    "read_sizes",
    "kept_account",
    "kept_events",
    "kept_device",
    "kept_cookie",
    "kept_browser",
    "kept_files",
    "kept_backups",
    "kept_log",
    "kept_deletions",
    "kept_sessions",
    "kept_requests",
    "kept_technical",
    "right_files",
    "right_rename",
    "right_delete_document",
    "right_export",
  ]);
});

/** Each record of architecture.md 4.9 and the row of the page that names it. */
const ROW_OF: Record<string, string> = {
  User: "stored_account",
  // Its locked part (name, people, canton) has no row, because no page writes it yet. The change that
  // writes it adds the row.
  Vault: "stored_account",
  "Unlock method": "stored_keys",
  "Old vault key, key change": "stored_keys",
  "Data key": "stored_sizes",
  "Vault session": "stored_sessions",
  "Unlock check": "stored_requests",
  "Stored object": "stored_sizes",
  Upload: "stored_files",
  "Page set": "stored_texts",
  Document: "stored_files",
  "Value set": "stored_texts",
  "Split plan": "stored_texts",
  "Search index": "stored_texts",
  Job: "stored_jobs",
  "Job attempt": "stored_jobs",
  "Job result": "stored_jobs",
  Consent: "stored_ai",
  "AI use": "stored_ai",
  "Agent run": "stored_questions",
  "Proposal, open question": "stored_questions",
  "Period (a year)": "stored_years",
  Return: "stored_years",
  "Frozen return": "stored_years",
  "Deletion task": "stored_deletions",
  "Idempotency key": "stored_requests",
  "Access log": "stored_log",
  "Login account (Keycloak)": "stored_login",
};

/** Records without a row, each with its reason. */
const NO_ROW: Record<string, string> = {
  "Mail queue (later)": "No table yet, and the app sends no mail",
  Installation: "Belongs to the installation and to no person",
  "File without a row": "A random name that leads to no person",
  "Runner state": "Belongs to a machine",
  Corpus: "Public sources, and the names of its editors are for the operator",
};

// T-ARC-11 compares the same list with the database. So a new table makes this test red until the page has
// its row, or this file has the reason why not.
it("each record of the list of readable data has its row on the page", () => {
  const section = read("docs/architecture.md")
    .split("## 4.9 ")[1]
    ?.split("\n## ")[0];
  const records = [
    ...(section ?? "").matchAll(/^\| (?!Record )([^|]+) \|/gm),
  ].map((match) => (match[1] ?? "").replace(/ \(one record .*\)$/, ""));
  expect(records.toSorted()).toEqual(
    [...Object.keys(ROW_OF), ...Object.keys(NO_ROW)].toSorted(),
  );
  const rows = STORED.map(({ id }) => id);
  expect(Object.values(ROW_OF).filter((id) => !rows.includes(id))).toEqual([]);
});

/** What the login service stores of a person (architecture.md 4.9), with its row and its words. */
const LOGIN_WORDS: Record<string, [row: string, en: string, de: string]> = {
  Name: ["stored_login", "name", "Name"],
  "login name": ["stored_events_how", "login name", "Anmeldename"],
  email: ["stored_login", "email", "E-Mail-Adresse"],
  "key and name of the second factor": [
    "stored_password_how",
    "the key and the name",
    "der Schlüssel und der Name",
  ],
  "times of the logins": ["stored_events_how", "time", "Zeit"],
  "number of wrong passwords and codes": [
    "stored_events_how",
    "After a wrong password or a wrong one-time code also the number of tries",
    "Nach einem falschen Passwort oder Einmalcode auch die Zahl der Versuche",
  ],
  "network address": [
    "stored_device_how",
    "network address",
    "Netzwerkadresse",
  ],
  "first and last use of an open login": [
    "stored_device_how",
    "the first and the last use",
    "die erste und die letzte Nutzung",
  ],
  browser: ["stored_device_how", "browser", "Browser"],
  "operating system": [
    "stored_device_how",
    "operating system",
    "Betriebssystem",
  ],
  "kind of device": [
    "stored_device_how",
    "the kind of the device",
    "die Art des Geräts",
  ],
};

// ci/test-keycloak-realm.sh looks into the real login service: its row of a login and its tokens.
it("the page names all that the login service stores of a person", () => {
  const row = /^\| Login account \(Keycloak\) \| ([^|.]+)\. /m.exec(
    read("docs/architecture.md"),
  );
  expect(row?.[1]?.split(", ")).toEqual(Object.keys(LOGIN_WORDS));
  const english = textsOf("en");
  const german = textsOf("de");
  for (const [id, en, de] of Object.values(LOGIN_WORDS)) {
    expect(english.get(`privacy.${id}`)).toContain(en);
    expect(german.get(`privacy.${id}`)).toContain(de);
  }
});

it("the row of the login cookie names what the token of the realm holds", () => {
  const realm = JSON.parse(read("deploy/keycloak/realm-docvault.json")) as {
    clients: {
      clientId: string;
      defaultClientScopes: string[];
      optionalClientScopes: string[];
    }[];
  };
  const app = realm.clients.find(({ clientId }) => clientId === "docvault-web");
  // Another scope brings other data into the cookie. Then the text changes too.
  expect(app?.defaultClientScopes).toEqual([
    "acr",
    "basic",
    "profile",
    "roles",
  ]);
  expect(app?.optionalClientScopes).toEqual([]);
  const english = textsOf("en").get("privacy.stored_cookie_how");
  const german = textsOf("de").get("privacy.stored_cookie_how");
  expect(english).toMatch(/your name, your login name, the ID .*tokens/);
  expect(german).toMatch(/Ihr Name, Ihr Anmeldename, die ID .*Tokens/);
  expect(english).not.toContain("mail");
  expect(german).not.toContain("Mail");
});

// ci/test-keycloak-realm.sh reads the cookies of the real login service before and after a logout.
it("the page says which cookies stay after the logout, and how long", () => {
  const english = textsOf("en");
  const german = textsOf("de");
  expect(english.get("privacy.stored_cookie_how")).toContain(
    "a cookie with an ID stays: mostly a new random ID, in rare cases still the ID of the ended login. An encrypted cookie about a login page can stay too. They open nothing",
  );
  expect(german.get("privacy.stored_cookie_how")).toContain(
    "bleibt ein Cookie mit einer ID: meist eine neue zufällige ID, in seltenen Fällen noch die ID der beendeten Anmeldung. Auch ein verschlüsseltes Cookie zu einer Anmeldeseite kann bleiben. Beide Cookies öffnen nichts",
  );
  expect(english.get("privacy.kept_cookie_time")).toContain(
    "The cookies that stay after the logout: until you close the browser",
  );
  expect(german.get("privacy.kept_cookie_time")).toContain(
    "Die Cookies, die nach der Abmeldung bleiben: bis Sie den Browser schliessen",
  );
});

it("a short time of data that each dump takes along names the backups", () => {
  // The unlocks are in a table that no dump holds, the orders are not (V7, V9).
  for (const id of [
    "kept_events",
    "kept_device",
    "kept_log",
    "kept_requests",
  ]) {
    expect(textsOf("en").get(`privacy.${id}_time`)).toMatch(
      /Copies .*stay longer in the backups/,
    );
    expect(textsOf("de").get(`privacy.${id}_time`)).toMatch(
      /Kopien .*bleiben länger in den Backups/,
    );
  }
});

it("a time that needs the backup job says that the job must end well", () => {
  // A job that runs and fails each day deletes nothing (part 09, section 20.2).
  for (const id of ["kept_backups_time", "kept_deletions_time"]) {
    expect(textsOf("en").get(`privacy.${id}`)).toContain(
      "when the backup job of the operator ends well each day",
    );
    expect(textsOf("de").get(`privacy.${id}`)).toContain(
      "wenn der Backup-Auftrag des Betreibers jeden Tag gut endet",
    );
  }
});

// L84 and L85: more than 20% and more than 10. One deleted file of a few is not enough. And no longest time
// without a condition: after a fault nobody knows the end. Only a person ends the stop, and then the time starts.
it.each([
  [
    "en",
    "more than 10 stored files and more than a fifth of all stored files",
    "old copies stay until the operator has repaired it",
    "until the operator has looked and confirmed it. This can take longer than 35 days, and it does not end by itself. Only after that the time of the deleted files starts",
    ["one deleted file", "can happen by itself"],
  ],
  [
    "de",
    "mehr als 10 gespeicherte Dateien und mehr als ein Fünftel aller gespeicherten Dateien",
    "bleiben alte Kopien, bis der Betreiber ihn behoben hat",
    "bis der Betreiber nachgesehen und es bestätigt hat. Das kann länger als 35 Tage dauern und endet nicht von selbst. Erst danach beginnt die Zeit der gelöschten Dateien",
    ["eine gelöschte Datei", "kann von selbst geschehen"],
  ],
])(
  "the time of the backups says in %s when the job stops",
  (language, limits, fault, end, old) => {
    const time = textsOf(language).get("privacy.kept_backups_time");
    expect(time).toContain(limits);
    expect(time).toContain(fault);
    expect(time).toContain(end);
    expect(old.filter((words) => time?.includes(words))).toEqual([]);
  },
);

/** Where the page says how long the data of a row stays. */
const TIME_OF: Record<string, string> = {
  stored_login: "kept_account",
  stored_password: "kept_account",
  stored_events: "kept_events",
  stored_device: "kept_device",
  stored_account: "kept_account",
  stored_cookie: "kept_cookie",
  stored_browser: "kept_browser",
  stored_keys: "kept_account",
  stored_sessions: "kept_sessions",
  stored_files: "kept_files",
  stored_sizes: "kept_files",
  stored_log: "kept_log",
  stored_deletions: "kept_deletions",
  stored_requests: "kept_requests",
  stored_backups: "kept_backups",
};

it("each kind of data that is stored today has its time", () => {
  const stored = STORED.filter(({ state }) => state === "now");
  expect(stored.map(({ id }) => id)).toEqual(Object.keys(TIME_OF));
  const times = KEPT.filter(({ state }) => state === "now").map(({ id }) => id);
  expect(Object.values(TIME_OF).filter((id) => !times.includes(id))).toEqual(
    [],
  );
});

it.each([
  ["en", /not encrypted/, /text .*values.*returns.*questions/],
  ["de", /nicht verschlüsselt/, /Text .*Werte.*Erklärungen.*Fragen/],
])(
  "says in %s that the files of an export are readable, and what it lacks",
  (language, warning, rest) => {
    const texts = textsOf(language);
    expect(texts.get("privacy.right_export")).toMatch(warning);
    expect(texts.get("privacy.right_export_rest")).toMatch(rest);
  },
);

it("each fact has its texts", () => {
  const texts = textsOf("en");
  const keys = [
    ...[...STORED, ...READERS, ...KEPT, ...RIGHTS].map(({ id }) => id),
    ...STORED.map(({ id }) => `${id}_how`),
    ...KEPT.map(({ id }) => `${id}_time`),
  ];
  expect(keys.filter((key) => !texts.has(`privacy.${key}`))).toEqual([]);
});

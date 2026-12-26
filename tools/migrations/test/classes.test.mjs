// T-OPS-16: which Flyway files let an older version of the app work, and which need a restore.

import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { test } from "node:test";
import {
  commit,
  makeRepository,
  REPOSITORY,
} from "../../changelog/test/kit.mjs";
import { classify, readAge } from "../classes.mjs";
import { MIGRATIONS } from "../files.mjs";
import { readStatements } from "../statements.mjs";

const ageOf = (number) =>
  `CREATE OR REPLACE FUNCTION ops.oldest_app_schema() RETURNS integer LANGUAGE sql STABLE\n  RETURN ${number};\n`;

const reasonsOf = (sql) => classify(sql).reasons;

function areAdditions(...files) {
  for (const sql of files) assert.deepEqual(reasonsOf(sql), [], sql);
}

/** Each of them is one statement that breaks the older version. */
function areBreaking(...files) {
  for (const sql of files) assert.equal(reasonsOf(sql).length, 1, sql);
}

test("a new table with its index, rights and policies is an addition", () => {
  areAdditions(
    `CREATE SCHEMA test;
     CREATE TABLE test.a (
       id uuid PRIMARY KEY, -- DROP TABLE test.b;
       owner text NOT NULL REFERENCES vault.test (id) ON DELETE CASCADE,
       parent uuid REFERENCES test.a (id),
       state text NOT NULL DEFAULT 'DROP; RENAME' CHECK (state IN ('A', 'B')),
       CONSTRAINT a_uq UNIQUE (owner, state)
     );
     INSERT INTO test.a DEFAULT VALUES;
     CREATE UNIQUE INDEX a_state_uq ON test.a (state) WHERE state = 'A';
     CREATE INDEX a_owner_ix ON test.a (owner, id DESC);
     GRANT SELECT (id, owner), INSERT ON test.a TO docvault_app;
     ALTER TABLE test.a ENABLE ROW LEVEL SECURITY;
     ALTER TABLE test.a FORCE ROW LEVEL SECURITY;
     CREATE POLICY a_rows ON test.a FOR ALL TO docvault_app USING (owner = 'TEST');
     CREATE FUNCTION test.f(a uuid) RETURNS trigger LANGUAGE plpgsql AS $x$
       BEGIN DROP TABLE a; END $x$;
     REVOKE ALL ON FUNCTION test.f(uuid) FROM PUBLIC;
     CREATE TRIGGER a_tr BEFORE INSERT OR UPDATE OF state ON test.a
       FOR EACH ROW EXECUTE FUNCTION test.f();`,
    "CREATE UNLOGGED TABLE test.a (id uuid);",
    "CREATE INDEX CONCURRENTLY a_ix ON vault.test USING btree (id) WHERE id IS NULL;",
    "COMMENT ON TABLE vault.test IS 'DROP';",
    "",
  );
});

test("a new column that older versions need not fill is an addition", () => {
  areAdditions(
    "ALTER TABLE vault.test ADD COLUMN a text;",
    "alter table vault.test add a numeric(12, 2), add column b text[];",
    "ALTER TABLE vault.test ADD COLUMN a text NOT NULL DEFAULT 'TEST';",
    "ALTER TABLE vault.test ADD COLUMN a jsonb DEFAULT '{}'::jsonb NOT NULL;",
    "ALTER TABLE vault.test ADD COLUMN a timestamptz NOT NULL DEFAULT now();",
    "ALTER TABLE vault.test ADD COLUMN a text CHECK (length(a) BETWEEN 1 AND 9 AND a <> 'B');",
  );
});

test("DROP, RENAME, a changed type and SET NOT NULL give restore, with their line", () => {
  const cases = [
    ["ALTER TABLE vault.test DROP COLUMN a;", "DROP"],
    ["DROP TABLE vault.test;", "DROP"],
    ["DROP INDEX vault.test_ix;", "DROP"],
    ["ALTER TABLE vault.test RENAME COLUMN a TO b;", "RENAME"],
    ["ALTER TABLE vault.test RENAME TO other;", "RENAME"],
    [
      "ALTER TABLE vault.test ALTER a SET DATA TYPE bigint;",
      "a changed column type",
    ],
    [
      "ALTER TABLE vault.test ALTER COLUMN a TYPE text;",
      "a changed column type",
    ],
    ["ALTER TABLE vault.test ALTER COLUMN a SET NOT NULL;", "SET NOT NULL"],
    ["ALTER TABLE vault.test ADD COLUMN b text, DROP COLUMN a;", "DROP"],
  ];
  for (const [sql, reason] of cases) {
    const found = reasonsOf(`-- TEST\nCREATE SCHEMA test;\n${sql}\n`);
    assert.deepEqual(found, [{ line: 3, reason }], sql);
  }
});

test("a change that refuses a row of an older version gives restore", () => {
  areBreaking(
    "ALTER TABLE vault.test ADD COLUMN a text NOT NULL;",
    "ALTER TABLE vault.test ADD COLUMN a text NOT NULL DEFAULT NULL;",
    "ALTER TABLE vault.test ADD COLUMN a text UNIQUE;",
    "ALTER TABLE vault.test ADD COLUMN a bigserial;",
    "ALTER TABLE vault.test ADD COLUMN a bigint DEFAULT nextval('test');",
    "ALTER TABLE vault.test ADD COLUMN a text CHECK (a IS NOT NULL);",
    "ALTER TABLE vault.test ADD COLUMN a text CHECK (NOT (a IS NULL));",
    "ALTER TABLE vault.test ADD COLUMN a integer CHECK (a > b);",
    'ALTER TABLE vault.test ADD COLUMN a text CHECK (a = 0 OR "B" = 0);',
    "ALTER TABLE vault.test ADD COLUMN a uuid REFERENCES vault.other (id);",
    "ALTER TABLE vault.test ADD CONSTRAINT a_ck CHECK (a > 0);",
    "ALTER TABLE vault.test ENABLE ROW LEVEL SECURITY;",
    "CREATE UNIQUE INDEX a_uq ON vault.test (a);",
    "CREATE INDEX a_ix ON vault.test ((a::int));",
    "CREATE POLICY a_rows ON vault.test AS RESTRICTIVE USING (true);",
    "CREATE TRIGGER a_tr BEFORE INSERT ON vault.test FOR EACH ROW EXECUTE FUNCTION f();",
  );
});

test("a new table that stops the deletion of older rows gives restore", () => {
  areBreaking(
    "CREATE TABLE test.a (id uuid REFERENCES vault.test (id));",
    "CREATE TABLE test.a (id uuid REFERENCES vault.test ON UPDATE CASCADE);",
    'CREATE TABLE test.a (id uuid REFERENCES "Test" (id));',
    "CREATE TABLE test.a (id uuid, FOREIGN KEY (id) REFERENCES vault.test (id) ON DELETE RESTRICT);",
  );
});

test("an unknown statement gives restore", () => {
  areBreaking(
    "SELECT 0;",
    "SELECT 0",
    "UPDATE vault.test SET a = 0;",
    "INSERT INTO vault.test DEFAULT VALUES;",
    "CREATE TABLE test.a (id uuid); INSERT INTO test.a SELECT vault.f();",
    "DO $$ BEGIN NULL; END $$;",
    "CREATE TABLE test.a (id uuid) INHERITS (vault.test);",
    "CREATE TABLE test.a PARTITION OF vault.test DEFAULT;",
    "CREATE OR REPLACE FUNCTION vault.f() RETURNS int LANGUAGE sql RETURN 0;",
    "REVOKE SELECT ON vault.test FROM docvault_app;",
    "GRANT docvault_migrate TO docvault_app;",
    "ALTER ROLE docvault_app SUPERUSER;",
    "CREATE EXTENSION test;",
    'CREATE TABLE "Test" (id uuid);',
    "CREATE TABLE test.a (id uuid;",
  );
});

test("a text, a name or a comment never ends a statement", () => {
  const cases = [
    ["SELECT 'a;''b' , E'\\';' ;", "select 's' , 's'"],
    ['SELECT "a;""b";', 'select "a;""b"'],
    ["SELECT $a$ ; $b$ ; $a$;", "select 's'"],
    ["/* a /* b; */ c; */ SELECT -- d;\n 1.5;", "select 1.5"],
  ];
  for (const [sql, text] of cases) {
    const found = readStatements(`${sql} SELECT 2;`).map((one) => one.text);
    assert.deepEqual(found, [text, "select 2"]);
  }
});

const file = (number, text) => ({ name: `V${number}__TEST`, number, text });
const DROP = "DROP TABLE vault.test;\n";
const ADD = "CREATE SCHEMA test;\n";

test("the function says the number of the newest file that breaks older versions", () => {
  const files = [
    file(1, DROP),
    file(2, ageOf(2)),
    file(3, ADD),
    file(5, DROP + ageOf(5)),
    file(6, ADD),
  ];
  const { oldest, problems, files: read } = readAge(files);
  assert.deepEqual(problems, []);
  assert.equal(oldest, 5);
  assert.deepEqual(
    read.map(({ wayBack }) => wayBack),
    ["restore", "restore", "previous-images", "restore", "previous-images"],
  );
});

test("a file that breaks older versions and does not say it is a problem", () => {
  const cases = [
    [[file(1, ADD)], /no file makes ops\.oldest_app_schema\(\)/],
    [
      [file(1, ageOf(1)), file(2, DROP)],
      /V2__TEST: line 1: DROP\. So .* with 2$/,
    ],
    [
      [file(1, ageOf(1)), file(2, "SELECT 0;")],
      /V2__TEST: line 1: a statement/,
    ],
    [
      [file(1, ageOf(1)), file(2, DROP + ageOf(1))],
      /V2__TEST: .* must return 2/,
    ],
    [[file(1, ageOf(1) + ageOf(1))], /V1__TEST: .* written twice/],
    [
      [
        file(1, ageOf(1)),
        file(2, DROP + ageOf(2).replace("STABLE", "VOLATILE")),
      ],
      /V2__TEST: line 1: DROP/,
    ],
    [
      [file(1, ageOf(1)), file(2, "DROP FUNCTION ops.oldest_app_schema();")],
      /V2__TEST: line 1: DROP/,
    ],
  ];
  for (const [files, reason] of cases) {
    const { oldest, problems } = readAge(files);
    assert.equal(oldest, null);
    assert.equal(problems.length, 1, problems.join("\n"));
    assert.match(problems[0], reason);
  }
});

/** The answer of ci/migration-check.sh in a repository with these Flyway files. */
function check(files) {
  const { root } = makeRepository();
  fs.cpSync(
    path.join(REPOSITORY, "ci/migration-check.sh"),
    path.join(root, "ci/migration-check.sh"),
  );
  const places = Object.entries(files).map(([name, text]) => [
    MIGRATIONS + name,
    text,
  ]);
  commit(root, Object.fromEntries(places));
  const script = path.join(root, "ci/migration-check.sh");
  const result = spawnSync("bash", [script], { encoding: "utf8" });
  return { ...result, code: result.status };
}

test("the script prints the class of each file and is red for a planted DROP COLUMN", () => {
  const good = { "V1__test_a.sql": ageOf(1), "V2__test_b.sql": ADD };
  const green = check(good);
  assert.equal(green.code, 0, green.stderr);
  assert.match(green.stdout, /^V2__test_b\.sql: previous-images$/m);
  assert.match(green.stdout, /^oldest app schema: 1$/m);

  const drop = "ALTER TABLE vault.test DROP COLUMN a;\n";
  const red = check({ ...good, "V3__test_c.sql": drop });
  assert.equal(red.code, 1, red.stdout);
  assert.match(red.stdout, /^V3__test_c\.sql: restore\n {2}line 1: DROP$/m);
  assert.match(red.stderr, /must replace ops\.oldest_app_schema\(\) with 3/);
  const told = check({ ...good, "V3__test_c.sql": drop + ageOf(3) });
  assert.equal(told.code, 0, told.stderr);
  assert.match(told.stdout, /^V3__test_c\.sql: restore$/m);

  assert.equal(check({ ...good, "TEST.sql": ADD }).code, 1);
  assert.equal(check({}).code, 1);
});

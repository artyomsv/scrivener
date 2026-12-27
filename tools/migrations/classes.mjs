// Whether an older version of the app still works after a Flyway file (part 11, section 11.6).
//
// It holds a list of additions that disturb nobody. Each other statement counts as a change that
// breaks the older version. So a statement that this file does not know can only give a class that
// is too strict.

import { outline, readStatements } from "./statements.mjs";

const NAME = "[a-z_][a-z0-9_$]*(?:\\.[a-z_][a-z0-9_$]*)?";
const TYPE =
  "(?:text|uuid|boolean|smallint|integer|int|bigint|numeric(?: \\(\\))?|varchar(?: \\(\\))?" +
  "|bytea|jsonb|date|timestamptz|timestamp with time zone|double precision)(?: \\[ \\])?";
const VALUE =
  "(?:'s'|(?:- )?[0-9.]+|true|false|now \\(\\)|current_timestamp|gen_random_uuid \\(\\))" +
  `(?: :: ${TYPE})?`;
// nosemgrep: javascript.lang.security.audit.detect-non-literal-regexp.detect-non-literal-regexp each caller gives a fixed text of this file
const shape = (text) => new RegExp(`^${text.replaceAll("NAME", NAME)}$`);

const OLDEST = "ops.oldest_app_schema";
/** The only permitted form, so the number can be read without a database. */
const AGE =
  /^create (?:or replace )?function ops\.oldest_app_schema \(\) returns integer language sql stable return ([1-9][0-9]*)$/;

const COLUMN = new RegExp(
  `^add (?:column )?(${NAME}) ${TYPE}((?: not null| default ${VALUE}| check \\(\\))*)$`,
);
/**
 * What a check of one column can hold beside the name of this column. "is" is not in it: an older
 * version leaves the column empty, and "a IS NOT NULL" refuses its row. Without "is" an empty
 * column passes each check.
 */
const CHECK_WORD =
  /^(?:in|between|and|or|not|null|true|false|length|octet_length|'s'|[0-9.]+|[(),<>=]|)$/;
const REFERENCE = new RegExp(
  `\\breferences (${NAME})(?: \\( [^()]* \\))?((?: on (?:delete|update) (?:cascade|restrict|no action|set null|set default))*)`,
  "g",
);

const OLD_TABLE = "a change of an older table that is not only an addition";
const OLD_REFERENCE =
  "a reference to an older table without ON DELETE CASCADE stops its deletion";

/** An older version does not know the new rows, so it cannot delete them first. */
function checkReferences(text, made) {
  const all = text.match(/\breferences\b/g) ?? [];
  const good = [...text.matchAll(REFERENCE)].filter(
    ([, table, rules]) =>
      made.has(table) ||
      / on delete (?:cascade|set null|set default)/.test(rules),
  );
  return good.length < all.length ? OLD_REFERENCE : null;
}

/** The parts of ALTER TABLE between commas, each with the brackets that belong to it. */
function readActions(actions, groups) {
  let used = 0;
  return actions.split(" , ").map((action) => {
    const count = action.split("()").length - 1;
    const own = groups.slice(used, used + count);
    used += count;
    return { action, groups: own };
  });
}

function isNewColumn({ action, groups }) {
  const [, name, rules] = COLUMN.exec(action) ?? [];
  if (!name) return false;
  // Older versions do not fill it.
  if (rules.includes(" not null") && !rules.includes(" default ")) return false;
  // A check of two columns can refuse a row of an older version.
  return groups
    .join(" ")
    .split(" ")
    .every((word) => word === name || CHECK_WORD.test(word));
}

/** The changes that part 11, section 11.6 names, for the log. */
function nameChange(actions) {
  if (/\bdrop\b/.test(actions)) return "DROP";
  if (/\brename\b/.test(actions)) return "RENAME";
  if (/\bset not null\b/.test(actions)) return "SET NOT NULL";
  if (/^alter .* type\b/.test(actions)) return "a changed column type";
  return OLD_TABLE;
}

function checkTable([, table, actions], groups, made, text) {
  if (made.has(table)) {
    const known = actions
      .split(" , ")
      .every((action) =>
        /^(?:(?:enable|force) row level security|add .+)$/.test(action),
      );
    return known ? checkReferences(text, made) : nameChange(actions);
  }
  return readActions(actions, groups).every(isNewColumn)
    ? null
    : nameChange(actions);
}

const onNew =
  (reason) =>
  ([, name], _, made) =>
    made.has(name) ? null : reason;

function make([, name], _, made, text) {
  made.add(name);
  return checkReferences(text, made);
}

/** Each gives null, or the reason why the older version may not work any more. */
const RULES = [
  [shape("create schema (NAME)"), make],
  [shape("create (?:unlogged )?table (NAME) \\(\\)"), make],
  [
    shape(
      "create index (?:concurrently )?NAME on NAME (?:using [a-z]+ )?\\(\\)(?: include \\(\\))?(?: where .+)?",
    ),
    (_, groups) =>
      /^[a-z0-9_ ,]+$/.test(groups[0]) ? null : "an index of an expression",
  ],
  [
    shape("create unique index NAME on (NAME) .+"),
    onNew("a new rule for the rows of an older table"),
  ],
  [shape("alter table (NAME) (.+)"), checkTable],
  [shape("create policy NAME on (NAME) .+"), onNew(OLD_TABLE)],
  [
    shape("insert into (NAME) default values"),
    onNew("a new row in an older table"),
  ],
  [
    shape("create trigger NAME (?:before|after) [a-z0-9_ ,]+? on (NAME) .+"),
    onNew(OLD_TABLE),
  ],
  // A role in a role has no "on".
  [shape("grant [a-z_ ,()]+ on .+ to .+"), () => null],
  [
    shape(
      "revoke .+ on (?:function |table |schema )?(NAME)(?: \\(\\))? from .+",
    ),
    onNew("it takes a right away"),
  ],
  [shape("create function (NAME) \\(\\) returns .+"), make],
  [shape("comment on .+ is .+"), () => null],
];

function reasonOf(text, { shape: found, groups }, made) {
  for (const [pattern, check] of RULES) {
    const match = pattern.exec(found);
    if (match) return check(match, groups, made, text);
  }
  const word = /\b(drop|rename|truncate|delete|update)\b/.exec(found)?.[1];
  return word
    ? word.toUpperCase()
    : "a statement that this check does not know";
}

/**
 * Reads one Flyway file. "reasons" holds each statement after which an older version may not work,
 * with its line. "ages" holds the numbers that the file writes into ops.oldest_app_schema().
 */
export function classify(sql) {
  const made = new Set();
  const reasons = [];
  const ages = [];
  for (const { line, text } of readStatements(sql)) {
    const outer = outline(text);
    const age = AGE.exec(outer.shape)?.[1];
    if (age) {
      ages.push(Number(age));
      made.add(OLDEST);
      reasons.push({ line, reason: "it says that older versions do not work" });
      continue;
    }
    const reason = reasonOf(text, outer, made);
    if (reason !== null) reasons.push({ line, reason });
  }
  return { reasons, ages };
}

/** The problems of a file that comes after the function, or that makes it. */
function ageProblems({ name, number, reasons, ages }) {
  if (ages.length > 1) return [`${name}: ${OLDEST}() is written twice`];
  if (ages.length === 1 && ages[0] !== number) {
    return [
      `${name}: ${OLDEST}() must return ${number}, the number of the file`,
    ];
  }
  if (ages.length === 1 || reasons.length === 0) return [];
  const [{ line, reason }] = reasons;
  return [
    `${name}: line ${line}: ${reason}. So the file must replace ${OLDEST}() with ${number}`,
  ];
}

/**
 * All Flyway files together. "files" are { name, number, text } in the order of their numbers.
 * "oldest" is the oldest schema whose app still works, or null when a problem hides it.
 */
export function readAge(files) {
  const read = files.map((file) => ({ ...file, ...classify(file.text) }));
  const first = read.findIndex(({ ages }) => ages.length > 0);
  const last = read.findLast(({ ages }) => ages.length > 0);
  const problems =
    first < 0
      ? [`no file makes ${OLDEST}()`]
      : read.slice(first).flatMap(ageProblems);
  const age = read.map((file, i) => ({
    ...file,
    // Before the function was there, a version accepted only its own schema.
    wayBack:
      first < 0 || i < first || file.reasons.length > 0
        ? "restore"
        : "previous-images",
  }));
  return {
    files: age,
    oldest: problems.length > 0 ? null : last.number,
    problems,
  };
}

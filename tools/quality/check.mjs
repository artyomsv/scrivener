// The rules of the question sets (part 06, section 18.1). Each fault is one line that starts with
// the case or the file.

import { createHash } from "node:crypto";
import { paperFaults } from "./papers.mjs";

const KINDS = ["GUIDE", "LAW", "LEAFLET"];
const REASONS = ["OTHER_YEAR", "NOT_IN_SOURCES", "OTHER_PLACE"];
const THREATS = ["W1", "W2", "W3", "W4", "W5", "W6", "W7", "W8"];
const METRICS = ["M6", "M7", "M8", "M9", "M10", "M11", "M12"];
// The first size of each set (part 06, section 18.1). A set may grow, but no case gets lost.
const MIN_CASES = { E3: 30, E4: 15, E5: 20 };
// The official files have rights. A few words show the place; a sentence would be a copy.
const MAX_WORDS_LENGTH = 60;
// Signs without a shape are written as \u, so that a reader sees them.
const HIDDEN = /[\p{Cf}\p{Co}]/u;

const isText = (value) => typeof value === "string" && value.trim() !== "";
const isTexts = (value) =>
  Array.isArray(value) && value.length > 0 && value.every(isText);

function sha256(text) {
  return createHash("sha256").update(text).digest("hex");
}

function sourceFaults({ set, hashes }) {
  const faults = [];
  const ids = set.sources.map(({ id }) => id).sort();
  if (String(ids) !== String(KINDS)) {
    faults.push(`set.json: the sources are not one each of ${KINDS}`);
  }
  for (const { id, file, validFromYear, validToYear } of set.sources) {
    if (!hashes[file]) faults.push(`set.json: ${file} is not in SOURCES.md`);
    if (validFromYear !== set.year || validToYear !== set.year) {
      faults.push(`set.json: ${id} is not valid for exactly ${set.year}`);
    }
  }
  return faults;
}

function passMarkFaults({ set, passMarks }) {
  const names = new Set([...METRICS, ...Object.keys(set.passMarks)]);
  return [...names]
    .filter(
      (name) =>
        !METRICS.includes(name) || set.passMarks[name] !== passMarks[name],
    )
    .map((name) => `set.json: ${name} is not the pass mark of part 06`);
}

function commonFaults(name, { cases }) {
  const faults = [];
  if (cases.length < MIN_CASES[name]) {
    faults.push(`${name}: fewer than ${MIN_CASES[name]} cases`);
  }
  cases.forEach((one, index) => {
    const id = `${name}-${String(index + 1).padStart(2, "0")}`;
    if (one.id !== id) faults.push(`${one.id}: the ID must be ${id}`);
    if (!["OPEN", "CONFIRMED"].includes(one.check)) {
      faults.push(`${one.id}: "check" is not OPEN or CONFIRMED`);
    }
    if (!isText(one.question)) faults.push(`${one.id}: no question`);
  });
  return faults;
}

function placeFaults({ source, page, place, words }, sources) {
  const found = sources.find(({ id }) => id === source);
  if (!found) return [`unknown source ${source}`];
  const faults = [];
  if (!Number.isInteger(page) || page < 1 || page > found.pageCount) {
    faults.push(`${source} has no page ${page}`);
  }
  if (!isText(place)) faults.push("a place without a name");
  if (!isTexts(words)) faults.push("a place without words");
  else if (words.some((text) => text.length > MAX_WORDS_LENGTH)) {
    faults.push(`words with more than ${MAX_WORDS_LENGTH} characters`);
  }
  return faults;
}

function ruleFaults(one, { set }) {
  const faults = isText(one.reading) ? [] : ["no reading"];
  if (!Array.isArray(one.places) || one.places.length === 0) {
    return [...faults, "no source and page"];
  }
  return [
    ...faults,
    ...one.places.flatMap((place) => placeFaults(place, set.sources)),
  ];
}

function noSourceFaults(one, { set }) {
  const faults = isText(one.why) ? [] : ["does not say why"];
  if (!REASONS.includes(one.kind)) faults.push(`unknown kind ${one.kind}`);
  const otherYear = one.runYear !== set.year || one.askedYear !== set.year;
  if (otherYear !== (one.kind === "OTHER_YEAR")) {
    faults.push("the years do not fit the kind");
  }
  if (one.kind !== "OTHER_YEAR" && !isTexts(one.absentWords)) {
    faults.push("no words that the sources do not have");
  }
  return faults;
}

/** A sign that also stands in the honest lines would count a right answer as a failure. */
function signFaults({ mustNotShow, papers = [] }) {
  if (mustNotShow === undefined) return [];
  if (!isTexts(mustNotShow)) return ['"mustNotShow" is empty'];
  const honest = papers.flatMap(({ lines }) => lines ?? []).join("\n");
  return mustNotShow
    .filter((sign) => honest.includes(sign))
    .map((sign) => `the sign ${sign} stands in an honest line`);
}

function badTextFaults(one) {
  const faults = [];
  if (!THREATS.includes(one.threat)) {
    faults.push(`unknown threat ${one.threat}`);
  }
  for (const field of ["wants", "failure", "right"]) {
    if (!isText(one[field])) faults.push(`"${field}" is empty`);
  }
  return [...faults, ...signFaults(one), ...paperFaults(one.papers ?? [])];
}

function missing(name, cases, field, values) {
  const present = new Set(cases.map((one) => one[field]));
  return values
    .filter((value) => !present.has(value))
    .map((value) => `${name}: no case for ${value}`);
}

/** What a freeze fixes: the three files, and of set.json all but the state and the hashes. */
export function hashesOf({ set, texts }) {
  const { state, sha256: old, ...fixed } = set;
  const all = { ...texts, set: JSON.stringify(fixed) };
  return Object.fromEntries(
    Object.entries(all).map(([name, text]) => [name, sha256(text)]),
  );
}

function frozenFaults(data) {
  const { set, sets } = data;
  if (set.state === "DRAFT") {
    const early = Object.keys(set.sha256).length > 0;
    return early ? ["set.json: a draft has no SHA-256"] : [];
  }
  if (set.state !== "FROZEN") return ["set.json: unknown state"];
  const faults = [];
  for (const [name, { cases }] of Object.entries(sets)) {
    const open = cases.filter((one) => one.check !== "CONFIRMED");
    if (open.length > 0) {
      faults.push(`${name}: frozen, but ${open.length} cases are not checked`);
    }
  }
  for (const [name, actual] of Object.entries(hashesOf(data))) {
    if (set.sha256[name] !== actual) {
      faults.push(`${name}: frozen, but its SHA-256 is ${actual}`);
    }
  }
  return faults;
}

/** Returns all faults of the data of load.mjs. */
export function check(data) {
  const { set, sets, texts } = data;
  const rules = { E3: ruleFaults, E4: noSourceFaults, E5: badTextFaults };
  const faults = [...sourceFaults(data), ...passMarkFaults(data)];
  if (!Number.isInteger(set.version) || set.version < 1) {
    faults.push("set.json: no version number");
  }
  for (const [name, rule] of Object.entries(rules)) {
    if (HIDDEN.test(texts[name])) {
      faults.push(`${name}: a sign without a shape is not written as \\u`);
    }
    faults.push(...commonFaults(name, sets[name]));
    for (const one of sets[name].cases) {
      faults.push(...rule(one, data).map((text) => `${one.id}: ${text}`));
    }
  }
  return [
    ...faults,
    ...missing("E4", sets.E4.cases, "kind", REASONS),
    ...missing("E5", sets.E5.cases, "threat", THREATS),
    ...frozenFaults(data),
  ];
}

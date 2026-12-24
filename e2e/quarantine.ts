import { readFileSync } from "node:fs";

// The tests that quarantine.yaml takes out. T-ARC-36 checks the values, this file only the form.

const ENTRY =
  /- file: tests\/(.+)\n {2}title: (.+)\n {2}issue: .+\n {2}reason: .+\n {2}until: .+\n/g;

function escaped(text: string): string {
  return text.replace(/[\\^$.*+?()[\]{}|]/g, "\\$&");
}

/** Playwright compares a pattern with "project file group title @tag". */
function patternOf(file: string, title: string): RegExp {
  // Windows has "\" in a path.
  const path = file.split("/").map(escaped).join("[\\\\/]");
  // nosemgrep: javascript.lang.security.audit.detect-non-literal-regexp.detect-non-literal-regexp escaped text of our own file
  return new RegExp(`(^| )${path} (.* )?${escaped(title)}( @\\S+)*$`);
}

export function quarantinedIn(yaml: string): RegExp[] {
  const lines = yaml.split("\n").filter((line) => !/^\s*(#|$)/.test(line));
  const text = lines.map((line) => `${line}\n`).join("");
  if (text === "[]\n") return [];
  const entries = Array.from(text.matchAll(ENTRY));
  // Without this check a wrong entry would take out nothing, and nobody would see why.
  if (entries.map(([entry]) => entry).join("") !== text) {
    throw new Error("quarantine.yaml has not the form that its head names.");
  }
  return entries.map(([, file = "", title = ""]) =>
    patternOf(file, title.replace(/^"(.*)"$/, "$1")),
  );
}

export const QUARANTINED: RegExp[] = quarantinedIn(
  readFileSync(new URL("quarantine.yaml", import.meta.url), "utf8"),
);

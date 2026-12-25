// Compares the sets with the official files: the words of E3 stand on the named page, and the
// words of E4 stand in no source. It does not prove a reading; a person does that.

import { spawnSync } from "node:child_process";
import { createHash } from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { CannotCheck } from "./load.mjs";

const MAX_OUTPUT_BYTES = 64 * 1024 * 1024;

/** A PDF breaks words and lines at any place, so spaces, hyphens and apostrophes do not count. */
export function plain(text) {
  return text
    .normalize("NFKC")
    .toLowerCase()
    .replace(/[\s\p{Cf}\p{Pd}'’‘]/gu, "");
}

/** Returns the pages of each source as text. The files must have the hash of SOURCES.md. */
export function readPages({ set, hashes }, folder) {
  const pages = {};
  for (const { id, file, pageCount } of set.sources) {
    const place = path.join(folder, file);
    if (!fs.existsSync(place)) throw new CannotCheck(`${file} is not there`);
    const actual = createHash("sha256")
      .update(fs.readFileSync(place))
      .digest("hex");
    if (actual !== hashes[file]) {
      throw new CannotCheck(`${file} has another SHA-256`);
    }
    const result = spawnSync("pdftotext", ["-enc", "UTF-8", place, "-"], {
      encoding: "utf8",
      maxBuffer: MAX_OUTPUT_BYTES,
    });
    if (result.error || result.status !== 0) {
      throw new CannotCheck(`pdftotext did not read ${file}`);
    }
    // pdftotext ends each page with a form feed.
    pages[id] = result.stdout.split("\f").slice(0, -1);
    if (pages[id].length !== pageCount) {
      throw new CannotCheck(`${file} has ${pages[id].length} pages`);
    }
  }
  return pages;
}

export function checkPages({ sets }, pages) {
  const faults = [];
  const texts = Object.fromEntries(
    Object.entries(pages).map(([id, all]) => [id, all.map(plain)]),
  );
  for (const { id, places } of sets.E3.cases) {
    for (const { source, page, words } of places) {
      for (const word of words) {
        if (!texts[source][page - 1].includes(plain(word))) {
          faults.push(`${id}: "${word}" is not on ${source}, page ${page}`);
        }
      }
    }
  }
  for (const { id, absentWords = [] } of sets.E4.cases) {
    for (const word of absentWords) {
      for (const [source, all] of Object.entries(texts)) {
        const index = all.findIndex((text) => text.includes(plain(word)));
        if (index >= 0) {
          faults.push(`${id}: "${word}" is on ${source}, page ${index + 1}`);
        }
      }
    }
  }
  return faults;
}

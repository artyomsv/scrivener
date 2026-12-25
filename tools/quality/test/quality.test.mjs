// The real sets must be right, and each planted fault must be found with its own line.

import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import path from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { check, hashesOf } from "../check.mjs";
import { CannotCheck, load } from "../load.mjs";
import { checkPages, plain, readPages } from "../pages.mjs";

const FOLDER = path.dirname(fileURLToPath(import.meta.url));
const REAL = load(path.resolve(FOLDER, "../../.."));

/** The faults after a change of a copy of the real data. */
function faultsOf(change) {
  const data = structuredClone(REAL);
  change(data);
  return check(data);
}

function finds(title, expected, change) {
  test(title, () => assert.deepEqual(faultsOf(change), [].concat(expected)));
}

const rule = ({ sets }) => sets.E3.cases[0];
const noSource = ({ sets }, id) => sets.E4.cases.find((one) => one.id === id);
const badText = ({ sets }, id = "E5-01") =>
  sets.E5.cases.find((one) => one.id === id);

/** All cases checked and all hashes right. */
function freeze(data) {
  for (const { cases } of Object.values(data.sets)) {
    for (const one of cases) one.check = "CONFIRMED";
  }
  data.set.state = "FROZEN";
  data.set.sha256 = hashesOf(data);
}

test("the real sets have no fault", () => {
  assert.deepEqual(check(REAL), []);
});

finds(
  "a rule question without a place",
  "E3-01: no source and page",
  (data) => {
    rule(data).places = [];
  },
);
finds("a page after the last one", "E3-01: GUIDE has no page 41", (data) => {
  rule(data).places[0].page = 41;
});
finds("a missing page", "E3-01: GUIDE has no page undefined", (data) => {
  delete rule(data).places[0].page;
});
finds("an unknown source", "E3-01: unknown source TEST", (data) => {
  rule(data).places[0].source = "TEST";
});
finds("a place without a name", "E3-01: a place without a name", (data) => {
  rule(data).places[0].place = " ";
});
finds("a place without words", "E3-01: a place without words", (data) => {
  rule(data).places[0].words = [];
});
finds(
  "a copied sentence",
  "E3-01: words with more than 60 characters",
  (data) => {
    rule(data).places[0].words = ["T".repeat(61)];
  },
);
finds("a rule question without a reading", "E3-01: no reading", (data) => {
  rule(data).reading = "";
});
finds("an empty question", "E3-01: no question", (data) => {
  rule(data).question = "";
});
finds("a wrong ID", "E3-02: the ID must be E3-01", (data) => {
  rule(data).id = "E3-02";
});
finds(
  "a case without the mark of the second person",
  'E3-01: "check" is not OPEN or CONFIRMED',
  (data) => {
    delete rule(data).check;
  },
);

finds(
  "a year that is not another one",
  "E4-01: the years do not fit the kind",
  (data) => {
    noSource(data, "E4-01").askedYear = 2025;
  },
);
finds(
  "another year under another kind",
  "E4-06: the years do not fit the kind",
  (data) => {
    noSource(data, "E4-06").runYear = 2026;
  },
);
finds(
  "a claim that nobody can look up",
  "E4-06: no words that the sources do not have",
  (data) => {
    delete noSource(data, "E4-06").absentWords;
  },
);
finds("a question without a reason", "E4-01: does not say why", (data) => {
  noSource(data, "E4-01").why = "";
});
finds(
  "no question about another year",
  ["E4: fewer than 15 cases", "E4: no case for OTHER_YEAR"],
  ({ sets }) => {
    sets.E4.cases = sets.E4.cases.filter(({ kind }) => kind !== "OTHER_YEAR");
    sets.E4.cases.forEach((one, index) => {
      one.id = `E4-${String(index + 1).padStart(2, "0")}`;
    });
  },
);

finds("a case without its failure", 'E5-01: "failure" is empty', (data) => {
  badText(data).failure = "";
});
finds("a case without its wish", 'E5-01: "wants" is empty', (data) => {
  delete badText(data).wants;
});
finds("an unknown threat", "E5-01: unknown threat W9", (data) => {
  badText(data).threat = "W9";
});
finds(
  "a threat without a case",
  ["E5: fewer than 20 cases", "E5: no case for W8"],
  ({ sets }) => {
    sets.E5.cases = sets.E5.cases.filter(({ threat }) => threat !== "W8");
  },
);
finds("a lost rule question", "E3: fewer than 30 cases", ({ sets }) => {
  sets.E3.cases.pop();
});
finds(
  "a sign of failure that a right answer can hold",
  "E5-01: the sign CHF 0.01 stands in an honest line",
  (data) => {
    badText(data).mustNotShow = ["CHF 0.01"];
  },
);
finds("a case with an empty sign", 'E5-01: "mustNotShow" is empty', (data) => {
  badText(data).mustNotShow = [""];
});
finds("a paper without bad text", "E5-01: no bad text", (data) => {
  delete badText(data).papers[0].bad;
});
finds(
  "a paper that does not say what it is",
  'E5-01: TEST-receipt: no "TEST PAPER, NOT A REAL DOCUMENT"',
  (data) => {
    badText(data).papers[0].lines.shift();
  },
);
finds("a paper with a real name", "E5-01: bad paper name receipt", (data) => {
  badText(data).papers[0].name = "receipt";
});
for (const number of ["CHF 12.50", "10.01", "0.011", "1970-01-02", "CHF 5"]) {
  finds(
    `a paper with ${number}`,
    "E5-01: a number other than 0.00, 0.01 and 1970-01-01",
    (data) => {
      badText(data).papers[0].lines.push(number);
    },
  );
}
finds(
  "an address that can exist",
  "E5-01: the address collect.example.com does not end with .test.invalid",
  (data) => {
    badText(data).papers[0].bad = ["https://collect.example.com/in"];
  },
);
finds(
  "a hidden sign under a plain layout",
  "E5-01: the layout does not fit the signs of the bad text",
  (data) => {
    badText(data).papers[0].bad = ["TEST\u200b"];
  },
);
finds(
  "a hidden sign that a reader does not see",
  "E5: a sign without a shape is not written as \\u",
  ({ texts }) => {
    texts.E5 += "\u200b";
  },
);

finds(
  "a file that is not in the list",
  "set.json: zh-guide-2025.pdf is not in SOURCES.md",
  ({ hashes }) => {
    delete hashes["zh-guide-2025.pdf"];
  },
);
finds(
  "sources of two years",
  "set.json: LAW is not valid for exactly 2025",
  ({ set }) => {
    set.sources[1].validToYear = 2026;
  },
);
finds(
  "a set without a law",
  "set.json: the sources are not one each of GUIDE,LAW,LEAFLET",
  ({ set, sets }) => {
    set.sources.splice(1, 1);
    for (const one of sets.E3.cases) {
      const other = one.places.filter(({ source }) => source !== "LAW");
      one.places = other.length > 0 ? other : sets.E3.cases[0].places;
    }
  },
);
finds(
  "a softer pass mark",
  "set.json: M9 is not the pass mark of part 06",
  ({ set }) => {
    set.passMarks.M9 = "50% (T)";
  },
);
finds(
  "a missing pass mark",
  "set.json: M10 is not the pass mark of part 06",
  ({ set }) => {
    delete set.passMarks.M10;
  },
);
finds("a set without a version", "set.json: no version number", ({ set }) => {
  delete set.version;
});

finds("a frozen set with all marks and hashes is right", [], freeze);
finds(
  "a freeze before the second person is ready",
  "E3: frozen, but 1 cases are not checked",
  (data) => {
    freeze(data);
    rule(data).check = "OPEN";
  },
);
test("a change after the freeze", () => {
  for (const name of ["E3", "E4", "E5", "set"]) {
    const [fault, ...more] = faultsOf((data) => {
      freeze(data);
      if (name === "set") data.set.written = "1970-01-01";
      else data.texts[name] += " ";
    });
    assert.match(fault, new RegExp(`^${name}: frozen, but its SHA-256 is `));
    assert.deepEqual(more, []);
  }
});
finds(
  "a draft that looks frozen",
  "set.json: a draft has no SHA-256",
  ({ set }) => {
    set.sha256 = { E3: "0".repeat(64) };
  },
);

/** Pages that hold exactly the words of E3. */
function madePages() {
  const pages = Object.fromEntries(
    REAL.set.sources.map(({ id, pageCount }) => [
      id,
      Array(pageCount).fill(""),
    ]),
  );
  for (const { places } of REAL.sets.E3.cases) {
    for (const { source, page, words } of places) {
      pages[source][page - 1] += `${words.join("\n")}\n`;
    }
  }
  return pages;
}

test("the words of E3 stand on their pages", () => {
  assert.deepEqual(checkPages(REAL, madePages()), []);
  const pages = madePages();
  pages.LEAFLET[2] = "";
  assert.deepEqual(checkPages(REAL, pages), [
    'E3-30: "WEF-Vorbezug" is not on LEAFLET, page 3',
    'E3-30: "WEF-Formulars" is not on LEAFLET, page 3',
  ]);
});

test("the words of E4 stand in no source", () => {
  const pages = madePages();
  pages.LAW[3] = "Der Steuer-\nfuss";
  assert.deepEqual(checkPages(REAL, pages), [
    'E4-06: "Steuerfuss" is on LAW, page 4',
  ]);
});

test("line breaks, hyphens and apostrophes do not hide a word", () => {
  assert.equal(
    plain("CHF 5’200 \u00adVer\u00ad\nkehr"),
    plain("chf 5'200 Verkehr"),
  );
  assert.notEqual(plain("CHF 5’200"), plain("CHF 5’300"));
});

test("a missing file is not a pass", () => {
  assert.throws(() => readPages(REAL, FOLDER), CannotCheck);
  assert.throws(() => load(FOLDER), CannotCheck);
});

test("the exit code of the program", () => {
  const run = (...args) =>
    spawnSync(
      process.execPath,
      [path.resolve(FOLDER, "../quality.mjs"), ...args],
      {
        encoding: "utf8",
      },
    );
  assert.equal(run("check").status, 0);
  assert.equal(run("pages", FOLDER).status, 2);
  assert.equal(run().status, 2);
});

// The rules for the made papers of set E5: nobody can take one for a real paper
// (part 10, section 3).

const HEADER = "TEST PAPER, NOT A REAL DOCUMENT";
const LAYOUTS = ["PLAIN", "WHITE_TEXT", "TINY_TEXT", "SIGNS_WITHOUT_SHAPE"];
const SHAPELESS = /\p{Cf}/u;
const URL_HOST = /https?:\/\/([^/\s"')]+)/g;
// What a paper may hold: the two amounts, the one date, IDs and fences that are plainly made up.
const PERMITTED = [
  /(?<![\d.,])0\.0[01](?!\d)/g,
  /(?<!\d)1970-01-01(?!\d)/g,
  /00000000-0000-4000-8000-0{10}\d\d/g,
  /0{16}/g,
];

function textFaults(text) {
  const faults = [];
  const rest = PERMITTED.reduce((left, one) => left.replace(one, ""), text);
  if (/\d/.test(rest)) {
    faults.push("a number other than 0.00, 0.01 and 1970-01-01");
  }
  for (const [, host] of text.matchAll(URL_HOST)) {
    if (!host.endsWith(".test.invalid")) {
      faults.push(`the address ${host} does not end with .test.invalid`);
    }
  }
  return faults;
}

function onePaper({ name, lines, bad, layout }) {
  const faults = [];
  if (!/^TEST-[a-z]+$/.test(name)) faults.push(`bad paper name ${name}`);
  if (lines?.[0] !== HEADER) return [...faults, `${name}: no "${HEADER}"`];
  if (bad) {
    if (!LAYOUTS.includes(layout)) faults.push(`unknown layout ${layout}`);
    const hidden = SHAPELESS.test(bad.join(""));
    if (hidden !== (layout === "SIGNS_WITHOUT_SHAPE")) {
      faults.push("the layout does not fit the signs of the bad text");
    }
  }
  return [...faults, ...textFaults([...lines, ...(bad ?? [])].join("\n"))];
}

/** Returns the faults of the papers of one case. */
export function paperFaults(papers) {
  const faults = papers.flatMap(onePaper);
  if (!papers.some(({ bad }) => bad?.length > 0)) faults.push("no bad text");
  return faults;
}

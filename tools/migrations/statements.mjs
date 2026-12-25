// Reads the statements of an SQL file of PostgreSQL. It does not understand them. It only knows
// where a text, a name, a comment and a statement end, so no text in quotes looks like a command.

const TOKENS = [
  ["space", /\s+|--[^\n]*/y],
  ["comment", /\/\*/y],
  ["body", /\$(?:[A-Za-z_][A-Za-z0-9_]*)?\$/y],
  ["text", /[eE]'(?:[^'\\]|\\[^]|'')*'/y],
  ["text", /'(?:[^']|'')*'/y],
  ["name", /"(?:[^"]|"")*"/y],
  ["word", /[A-Za-z_][A-Za-z0-9_$]*/y],
  ["number", /[0-9]+(?:\.[0-9]+)?/y],
  ["sign", /::|[^]/y],
];

function nextToken(sql, at) {
  for (const [kind, pattern] of TOKENS) {
    pattern.lastIndex = at;
    const match = pattern.exec(sql);
    if (match) return { kind, text: match[0], end: pattern.lastIndex };
  }
  return null;
}

/** The end of a comment. In PostgreSQL one can stand inside another. */
function endOfComment(sql, start) {
  let depth = 0;
  for (const match of sql.slice(start).matchAll(/\/\*|\*\//g)) {
    depth += match[0] === "/*" ? 1 : -1;
    if (depth === 0) return start + match.index + 2;
  }
  return sql.length;
}

function endOfBody(sql, { text, end }) {
  const at = sql.indexOf(text, end);
  return at < 0 ? sql.length : at + text.length;
}

/** Each token that says something: words in lower case, each text as 's', with its place. */
function readTokens(sql) {
  const tokens = [];
  let at = 0;
  while (at < sql.length) {
    const token = nextToken(sql, at);
    const { kind, text } = token;
    if (kind === "comment") token.end = endOfComment(sql, at);
    if (kind === "body") token.end = endOfBody(sql, token);
    if (kind === "word") tokens.push({ text: text.toLowerCase(), at });
    else if (kind === "text" || kind === "body")
      tokens.push({ text: "'s'", at });
    else if (kind !== "space" && kind !== "comment") tokens.push({ text, at });
    at = token.end;
  }
  return tokens;
}

const lineOf = (sql, at) => sql.slice(0, at).split("\n").length;

/**
 * The statements of a file with their first line. The parts of a statement have one space between
 * them, but none beside a dot: "create table vault.test ( id uuid )".
 */
export function readStatements(sql) {
  const statements = [];
  let words = [];
  let start = 0;
  const end = () => {
    if (words.length === 0) return;
    const text = words.join(" ").replaceAll(" . ", ".");
    statements.push({ line: lineOf(sql, start), text });
    words = [];
  };
  for (const { text, at } of readTokens(sql)) {
    if (text === ";") {
      end();
      continue;
    }
    if (words.length === 0) start = at;
    words.push(text);
  }
  end();
  return statements;
}

/**
 * The statement with "()" for each pair of brackets, and what stood in them. So a rule sees that
 * something follows the brackets: "create table a ( id int ) inherits ( b )".
 */
export function outline(text) {
  const groups = [];
  const outer = [];
  let inner = [];
  let depth = 0;
  for (const word of text.split(" ")) {
    if (word === ")") depth -= 1;
    if (depth < 0) return { shape: text, groups: [] };
    if (depth === 0 && word === ")") {
      groups.push(inner.join(" "));
      inner = [];
      outer.push("()");
    } else if (depth > 0) inner.push(word);
    else if (word !== "(") outer.push(word);
    if (word === "(") depth += 1;
  }
  // A bracket that nobody ends is no rule that we know.
  return depth === 0
    ? { shape: outer.join(" "), groups }
    : { shape: text, groups: [] };
}

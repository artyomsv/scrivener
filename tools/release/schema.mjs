// Checks a value against a JSON schema, without a library. It knows only the keywords that
// deploy/release/release-v1.schema.json uses. Each other keyword is an error, so no rule of the schema
// is skipped in silence.

const NO_RULE = ["$schema", "$id", "$defs", "title", "description"];

const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);
const isObject = (value) =>
  value !== null && typeof value === "object" && !Array.isArray(value);

const TYPES = {
  object: isObject,
  array: Array.isArray,
  string: (value) => typeof value === "string",
  integer: Number.isSafeInteger,
  boolean: (value) => typeof value === "boolean",
};

/** Each returns whether the value keeps the rule. A rule for another type is kept. */
const RULES = {
  type: (type, value) => TYPES[type](value),
  const: same,
  enum: (list, value) => list.some((one) => same(one, value)),
  pattern: (text, value) =>
    // nosemgrep: javascript.lang.security.audit.detect-non-literal-regexp.detect-non-literal-regexp the pattern comes from our own schema
    typeof value !== "string" || new RegExp(text, "u").test(value),
  maxLength: (most, value) => typeof value !== "string" || value.length <= most,
  minimum: (least, value) => typeof value !== "number" || value >= least,
  minItems: (least, value) => !Array.isArray(value) || value.length >= least,
  uniqueItems: (_, value) =>
    !Array.isArray(value) ||
    new Set(value.map((one) => JSON.stringify(one))).size === value.length,
};

/** Each returns the problems of the parts of the value. */
const PARTS = {
  required: (names, value, place) =>
    isObject(value)
      ? names
          .filter((name) => !Object.hasOwn(value, name))
          .map((name) => `${place}: the field ${name} is missing`)
      : [],
  properties: (fields, value, place, root) =>
    isObject(value)
      ? Object.entries(fields)
          .filter(([name]) => Object.hasOwn(value, name))
          .flatMap(([name, schema]) =>
            walk(schema, value[name], `${place}.${name}`, root),
          )
      : [],
  // It needs the names in "properties", so walk() does the work.
  additionalProperties: () => [],
  items: (schema, value, place, root) =>
    Array.isArray(value)
      ? value.flatMap((one, i) => walk(schema, one, `${place}[${i}]`, root))
      : [],
  anyOf: (schemas, value, place, root) =>
    schemas.some((schema) => walk(schema, value, place, root).length === 0)
      ? []
      : [`${place}: breaks the rule anyOf`],
  $ref: (ref, value, place, root) => {
    const schema = root.$defs?.[ref.replace("#/$defs/", "")];
    if (!schema) throw new Error(`the schema has no ${ref}`);
    return walk(schema, value, place, root);
  },
};

/** The names of unknown fields come from the file, so a message only counts them. */
function unknownFields(schema, value, place) {
  if (!Object.hasOwn(schema, "additionalProperties")) return [];
  if (schema.additionalProperties !== false) {
    throw new Error("additionalProperties can only be false");
  }
  if (!isObject(value)) return [];
  const known = Object.keys(schema.properties);
  const other = Object.keys(value).filter((name) => !known.includes(name));
  return other.length === 0 ? [] : [`${place}: ${other.length} unknown fields`];
}

function walk(schema, value, place, root) {
  const problems = unknownFields(schema, value, place);
  for (const [keyword, rule] of Object.entries(schema)) {
    if (NO_RULE.includes(keyword)) continue;
    if (Object.hasOwn(PARTS, keyword)) {
      problems.push(...PARTS[keyword](rule, value, place, root));
    } else if (!Object.hasOwn(RULES, keyword)) {
      throw new Error(`the schema has the unknown keyword ${keyword}`);
    } else if (!RULES[keyword](rule, value)) {
      problems.push(`${place}: breaks the rule ${keyword}`);
    }
  }
  return problems;
}

/** Every problem with its place, never with the value: the log is public. */
export function findProblems(schema, value) {
  return walk(schema, value, "release.json", schema);
}

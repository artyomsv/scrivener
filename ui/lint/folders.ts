import path from "node:path";
import {
  AST_NODE_TYPES,
  ESLintUtils,
  type TSESTree,
} from "@typescript-eslint/utils";

interface Place {
  /** The row of the table in part 08, section 2.2. */
  folder: string;
  /** Files of one unit may import each other: a folder, one feature or one pack. */
  unit: string;
  path: string;
}

const SOURCE = path.resolve(import.meta.dirname, "../src");
const REGISTRY = "packs/registry";
const TEST_FILE = /\.test\.tsx?$/;

const EVERYTHING = ["api", "session", "design", "i18n", "features", REGISTRY];

const MAY_IMPORT: Readonly<Record<string, readonly string[]>> = {
  design: ["i18n"],
  i18n: [],
  // It gets the session through the interface SessionPort, from app.
  api: [],
  session: ["api", "design", "i18n"],
  features: ["api", "session", "design", "i18n", REGISTRY],
  packs: ["api", "design", "i18n"],
  [REGISTRY]: ["packs", "api", "design", "i18n"],
  app: EVERYTHING,
  test: ["app", ...EVERYTHING],
};

// Part 08, section 5: only session handles the unlock secret and the unlock key.
const ONLY_FOR_SESSION = ["session/unlockSecret", "session/unlockKey"];

/** Null: the file is not in src. */
function placeOf(file: string): Place | null {
  const relative = path.relative(SOURCE, file).replaceAll("\\", "/");
  if (relative.startsWith("../") || path.isAbsolute(relative)) return null;
  // A test belongs to the place of the file that it tests.
  const name = relative.replace(/(\.test)?\.tsx?$/, "");
  if (name === REGISTRY) {
    return { folder: REGISTRY, unit: REGISTRY, path: name };
  }
  const [folder = "", inner = ""] = name.split("/");
  const hasUnits = folder === "features" || folder === "packs";
  const unit = hasUnits ? `${folder}/${inner}` : folder;
  return { folder, unit, path: name };
}

function problemOf(file: string, specifier: string): string | null {
  const from = placeOf(file);
  if (from === null) return null;
  if (specifier.startsWith("/")) {
    return "Import own files with a relative path.";
  }
  if (!specifier.startsWith(".")) return null;
  const to = placeOf(path.resolve(path.dirname(file), specifier));
  if (to === null) return "A file in src does not import a file outside src.";
  if (ONLY_FOR_SESSION.includes(to.path) && from.folder !== "session") {
    return "Only session handles the unlock secret and the unlock key.";
  }
  if (from.unit === to.unit) return null;
  if (to.folder === "test" && TEST_FILE.test(file)) return null;
  if (MAY_IMPORT[from.folder]?.includes(to.folder) === true) return null;
  return `"${from.unit}" must not import "${to.unit}" (part 08, section 2.2).`;
}

/** The table of part 08, section 2.2. */
export const folders = ESLintUtils.RuleCreator.withoutDocs({
  meta: {
    type: "problem",
    messages: {
      forbidden: "{{problem}}",
      unknown: "Write the path of an import as fixed text.",
    },
    schema: [],
  },
  create(context) {
    function check(source: TSESTree.Node | null): void {
      if (source === null) return;
      if (
        source.type !== AST_NODE_TYPES.Literal ||
        typeof source.value !== "string"
      ) {
        context.report({ node: source, messageId: "unknown" });
        return;
      }
      const problem = problemOf(context.filename, source.value);
      if (problem === null) return;
      context.report({
        node: source,
        messageId: "forbidden",
        data: { problem },
      });
    }
    return {
      ImportDeclaration: (node) => {
        check(node.source);
      },
      ExportAllDeclaration: (node) => {
        check(node.source);
      },
      ExportNamedDeclaration: (node) => {
        check(node.source);
      },
      ImportExpression: (node) => {
        check(node.source);
      },
      TSImportType: (node) => {
        check(node.source);
      },
      // import.meta.glob reads files without an import.
      "MemberExpression[object.type='MetaProperty'][property.name=/^glob/]": (
        node: TSESTree.MemberExpression,
      ) => {
        context.report({ node, messageId: "unknown" });
      },
    };
  },
});

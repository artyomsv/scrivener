import { readFileSync } from "node:fs";
import js from "@eslint/js";
import jsxA11y from "eslint-plugin-jsx-a11y";
import reactHooks from "eslint-plugin-react-hooks";
import { defineConfig, globalIgnores } from "eslint/config";
import tseslint from "typescript-eslint";
import { fixedText } from "./lint/fixedText.ts";
import { folders } from "./lint/folders.ts";

// Each rule of this file has a planted fault in lint/rules.test.ts, or in ci/test-npm-projects.sh if
// it needs types.

const TESTS = ["src/**/*.test.{ts,tsx}", "src/test/**"];
const GLOBAL_OBJECTS = ["window", "self", "globalThis"];

/** A name, and why only the files named in "permit" may use it. */
const GLOBALS = {
  fetch: "Only api calls the server.",
  XMLHttpRequest: "Only api calls the server.",
  WebSocket: "The app asks the server, it opens no stream.",
  EventSource: "The app asks the server, it opens no stream.",
  localStorage: "Only app/preferences.ts uses localStorage.",
  sessionStorage: "Only session/returnPath.ts uses sessionStorage.",
  indexedDB: "No opened data in the storage of the browser.",
  caches: "No opened data in the storage of the browser.",
  cookieStore: "No opened data in the storage of the browser.",
  console: "The console can keep content.",
};

const RAW_HTML =
  "/^(innerHTML|outerHTML|insertAdjacentHTML|setHTML|setHTMLUnsafe|createContextualFragment|srcdoc|srcDoc|dangerouslySetInnerHTML)$/";
const SECRET = "/^unlock(Secret|Key)(Bytes|Text)?$/i";

const RESTRICTED_CODE = [
  ...[
    `MemberExpression[property.name=${RAW_HTML}]`,
    `MemberExpression[property.value=${RAW_HTML}]`,
    `Property[key.name=${RAW_HTML}]`,
    `Property[key.value=${RAW_HTML}]`,
    `JSXAttribute[name.name=${RAW_HTML}]`,
    "MemberExpression[object.name='document'][property.name=/^writeln?$/]",
  ].map((selector) => ({ selector, message: "No raw HTML." })),
  {
    selector: "JSXOpeningElement[name.name=/^(style|script)$/]",
    message: "The CSP blocks style and script elements.",
  },
  {
    selector:
      "MemberExpression[object.name='document'][property.name='cookie']",
    message: "No opened data in the storage of the browser.",
  },
  {
    selector: "MemberExpression[property.name='sendBeacon']",
    message: "A beacon cannot send our headers.",
  },
  // The rule no-restricted-globals does not see "const { fetch } = window".
  {
    selector: `VariableDeclarator[init.name=/^(${GLOBAL_OBJECTS.join("|")})$/] > ObjectPattern`,
    message: "Write window.name, so that the rules for names see it.",
  },
];
const INLINE_STYLE = {
  selector: "JSXAttribute[name.name='style']",
  message: "No inline style. Use a class.",
};
const SECRET_NAMES = [
  { selector: `Identifier[name=${SECRET}]` },
  { selector: "MemberExpression[property.name='subtle']" },
].map((entry) => ({
  ...entry,
  message: "Only session handles the unlock secret and the unlock key.",
}));

const { components } = JSON.parse(
  readFileSync(`${import.meta.dirname}/src/api/openapi.json`, "utf8"),
);
const API_NAME = `/^(${Object.keys(components.schemas).join("|")})$/`;
const API_TYPES = [
  {
    selector: `:matches(TSInterfaceDeclaration, TSTypeAliasDeclaration, TSEnumDeclaration)[id.name=${API_NAME}]`,
    message: "Nobody writes an API type by hand. Import it from api/generated.",
  },
  ...["expression", "expression.argument"].map((call) => ({
    selector: `:matches(TSAsExpression, TSTypeAssertion)[${call}.callee.name='apiFetch']`,
    message: "The answer has its type from the OpenAPI file.",
  })),
];

/** Forbids all names of GLOBALS except these. */
function globalsExcept(...permitted) {
  const globals = Object.entries(GLOBALS)
    .filter(([name]) => !permitted.includes(name))
    .map(([name, message]) => ({ name, message }));
  return {
    "no-restricted-globals": [
      "error",
      { globals, checkGlobalObject: true, globalObjects: GLOBAL_OBJECTS },
    ],
  };
}

function restrictedCode(...entries) {
  return {
    "no-restricted-syntax": ["error", ...RESTRICTED_CODE, ...entries],
  };
}

const typeChecked = {
  files: ["**/*.{ts,tsx}"],
  extends: [
    js.configs.recommended,
    tseslint.configs.strictTypeChecked,
    tseslint.configs.stylisticTypeChecked,
  ],
  languageOptions: {
    parserOptions: {
      projectService: true,
      tsconfigRootDir: import.meta.dirname,
    },
  },
};

const source = {
  files: ["src/**/*.{ts,tsx}"],
  extends: [reactHooks.configs.flat.recommended, jsxA11y.flatConfigs.strict],
  plugins: { docvault: { rules: { folders, "fixed-text": fixedText } } },
  languageOptions: {
    globals: Object.fromEntries(
      ["document", "navigator", ...GLOBAL_OBJECTS, ...Object.keys(GLOBALS)].map(
        (name) => [name, "readonly"],
      ),
    ),
  },
  rules: {
    "no-eval": "error",
    "no-new-func": "error",
    "no-script-url": "error",
    "@typescript-eslint/no-implied-eval": "error",
    "docvault/folders": "error",
    "docvault/fixed-text": "error",
    ...globalsExcept(),
    ...restrictedCode(INLINE_STYLE, ...SECRET_NAMES, ...API_TYPES),
  },
};

export default defineConfig(
  globalIgnores(["build/", "dist/", "src/api/generated.ts"]),
  // A comment cannot switch off a rule. An exception is a line in this file.
  { linterOptions: { noInlineConfig: true } },
  {
    files: ["**/*.js"],
    extends: [js.configs.recommended],
  },
  typeChecked,
  source,
  {
    files: ["src/design/**"],
    rules: restrictedCode(...SECRET_NAMES, ...API_TYPES),
  },
  {
    files: ["src/session/**"],
    rules: restrictedCode(INLINE_STYLE, ...API_TYPES),
  },
  {
    // i18n imports nothing of ours. app/apiLanguage.test.ts compares its type with the one of the API.
    files: ["src/i18n/language.ts"],
    rules: restrictedCode(INLINE_STYLE, ...SECRET_NAMES),
  },
  {
    files: ["src/api/**"],
    rules: globalsExcept("fetch", "XMLHttpRequest"),
  },
  {
    files: ["src/app/preferences{,.test}.ts"],
    rules: globalsExcept("localStorage"),
  },
  {
    files: ["src/session/returnPath{,.test}.ts"],
    rules: globalsExcept("sessionStorage"),
  },
  {
    // Tests look with it if the code writes a line.
    files: ["src/test/watchConsole.ts"],
    rules: globalsExcept("console"),
  },
  {
    // Tests look with it if the code keeps something.
    files: ["src/test/browserStorage.ts"],
    rules: globalsExcept("localStorage", "sessionStorage"),
  },
  // Tests show TEST- texts, and only developers read the component page.
  {
    files: [...TESTS, "src/app/componentPage/**"],
    rules: { "docvault/fixed-text": "off" },
  },
  {
    // The page loads this file as it is, without "type=module".
    files: ["public/theme.js"],
    languageOptions: {
      sourceType: "script",
      globals: {
        document: "readonly",
        localStorage: "readonly",
        navigator: "readonly",
      },
    },
  },
);

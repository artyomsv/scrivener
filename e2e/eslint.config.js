import js from "@eslint/js";
import { defineConfig, globalIgnores } from "eslint/config";
import tseslint from "typescript-eslint";
import { byRole } from "./lint/byRole.ts";

// Part 11, section 7.2. Each rule of this file has a planted fault in lint/rules.test.ts.

const BYPASS = "/bypassCSP/i";
// "\x2f" is "/", which cannot stand in a pattern here.
const ADDRESS = "/(^|\\w:)\\x2f\\x2f/";

const NOT_OFF =
  "The listeners are on in every test. Do not switch one off or go around it.";

// Without these properties no test gets a page that the listeners do not see, or hides a finding.
const RESTRICTED_PROPERTIES = [
  ...["browser", "playwright", "newContext"],
  ...["off", "removeListener", "removeAllListeners"],
  ...["fail", "expectedStatus"],
].map((property) => ({ property, message: NOT_OFF }));

// In WebKit the listeners permit the style of Playwright only while takePicture works, see knownLines.ts.
const PICTURE = {
  property: "screenshot",
  message: "Take a picture with takePicture of fixtures/picture.ts.",
};

// A test that is switched off here has no owner and no end date.
const SWITCHED_OFF = ["skip", "fixme"].map((property) => ({
  property,
  message: "Only quarantine.yaml takes a test out for some days.",
}));

const ENVIRONMENT_IMPORTS = ["process", "node:process"].map((name) => ({
  name,
  message: "Only target.ts reads the environment.",
}));

const RESTRICTED_CODE = [
  ...["name", "value"].map((kind) => ({
    selector: `Property[key.${kind}='retries'][value.raw!='0']`,
    message: "A test has no automatic repeat (part 11, section 7.7).",
  })),
  ...[
    "Identifier[name='pageListeners']",
    "Literal[value='pageListeners']",
    // The rule for imports reads only the imports at the top of a file.
    "ImportExpression",
  ].map((selector) => ({ selector, message: NOT_OFF })),
  ...[
    `Identifier[name=${BYPASS}]`,
    `Literal[value=${BYPASS}]`,
    `TemplateElement[value.raw=${BYPASS}]`,
  ].map((selector) => ({
    selector,
    message: "Without the CSP the tests prove nothing about it.",
  })),
  ...[`Literal[value=${ADDRESS}]`, `TemplateElement[value.raw=${ADDRESS}]`].map(
    (selector) => ({
      selector,
      message: "Only target.ts holds an address. Write a path.",
    }),
  ),
];

const PROPERTIES = [
  {
    property: "waitForTimeout",
    message: "Wait for a state of the page, never for a time.",
  },
  {
    property: "env",
    message: "Only target.ts reads the environment.",
  },
  ...RESTRICTED_PROPERTIES,
  ...SWITCHED_OFF,
];

export default defineConfig(
  globalIgnores(["playwright-report/", "test-results/"]),
  // A comment cannot switch off a rule. An exception is a line in this file.
  { linterOptions: { noInlineConfig: true } },
  {
    files: ["**/*.js"],
    extends: [js.configs.recommended],
  },
  {
    files: ["**/*.ts"],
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
  },
  {
    files: ["**/*.ts"],
    // The tests of this project itself hold planted faults.
    ignores: ["target.ts", "*.test.ts", "lint/*.test.ts"],
    plugins: { docvault: { rules: { "by-role": byRole } } },
    rules: {
      "docvault/by-role": "error",
      // Playwright wants "{}" as the first parameter of a fixture that uses no other one.
      "no-empty-pattern": ["error", { allowObjectPatternsAsParameters: true }],
      "no-restricted-syntax": ["error", ...RESTRICTED_CODE],
      "no-restricted-properties": ["error", ...PROPERTIES],
      "@typescript-eslint/no-restricted-imports": [
        "error",
        {
          paths: ENVIRONMENT_IMPORTS,
          patterns: [
            {
              regex: "^(@playwright/|playwright)",
              allowImportNames: ["defineConfig", "devices", "expect"],
              allowTypeImports: true,
              message: `Take "test" from fixtures/listeners.ts. ${NOT_OFF}`,
            },
          ],
        },
      ],
    },
  },
  {
    // The tests of the real stack. The component page has its own tests, and only Chromium takes pictures there.
    files: ["tests/**/*.ts", "fixtures/**/*.ts"],
    ignores: ["fixtures/picture.ts", "**/*.test.ts"],
    rules: { "no-restricted-properties": ["error", ...PROPERTIES, PICTURE] },
  },
  {
    // The one file that builds the listeners.
    files: ["fixtures/listeners.ts"],
    rules: {
      "no-restricted-syntax": [
        "error",
        ...RESTRICTED_CODE.filter(({ message }) => message !== NOT_OFF),
      ],
      "@typescript-eslint/no-restricted-imports": [
        "error",
        { paths: ENVIRONMENT_IMPORTS },
      ],
    },
  },
);

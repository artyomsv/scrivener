import js from "@eslint/js";
import { defineConfig, globalIgnores } from "eslint/config";
import tseslint from "typescript-eslint";
import { byRole } from "./lint/byRole.ts";

// Part 11, section 7.2. Each rule of this file has a planted fault in lint/rules.test.ts.

const BYPASS = "/bypassCSP/i";
// "\x2f" is "/", which cannot stand in a pattern here.
const ADDRESS = "/(^|\\w:)\\x2f\\x2f/";

const RESTRICTED_CODE = [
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
      "no-restricted-syntax": ["error", ...RESTRICTED_CODE],
      "no-restricted-properties": [
        "error",
        {
          property: "waitForTimeout",
          message: "Wait for a state of the page, never for a time.",
        },
        {
          object: "process",
          property: "env",
          message: "Only target.ts reads the environment.",
        },
      ],
      "no-restricted-imports": [
        "error",
        ...["process", "node:process"].map((name) => ({
          name,
          message: "Only target.ts reads the environment.",
        })),
      ],
    },
  },
);

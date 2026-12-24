import {
  AST_NODE_TYPES,
  ASTUtils,
  ESLintUtils,
} from "@typescript-eslint/utils";

// The browser gives a password field no role, so getByLabel finds it by its name.
const PERMITTED = /^getBy(Role|Label)$/;
const OTHER_WAYS = /^(getBy|getElements?By|dragAndDrop$)/;

// Playwright and the DOM name a parameter for CSS like this. So "page.click" is found, and
// "locator.click" is not.
const CSS_PARAMETER = /^selector(s|OrLocator)?$/;

/** Elements are found by role and name (part 11, section 7.2, rule 1). */
export const byRole = ESLintUtils.RuleCreator.withoutDocs({
  meta: {
    type: "problem",
    messages: { other: "Find an element by its role and name: getByRole." },
    schema: [],
  },
  create(context) {
    const services = ESLintUtils.getParserServices(context);
    const checker = services.program.getTypeChecker();
    return {
      CallExpression(node) {
        const called = node.callee;
        const name =
          called.type === AST_NODE_TYPES.MemberExpression
            ? (ASTUtils.getPropertyName(called) ?? "")
            : "";
        if (PERMITTED.test(name)) return;
        const signature = checker.getResolvedSignature(
          services.esTreeNodeToTSNodeMap.get(node),
        );
        const first = signature?.getParameters()[0]?.name ?? "";
        if (OTHER_WAYS.test(name) || CSS_PARAMETER.test(first)) {
          context.report({ node, messageId: "other" });
        }
      },
    };
  },
});

import {
  AST_NODE_TYPES,
  ESLintUtils,
  type TSESTree,
} from "@typescript-eslint/utils";

const LETTER = /\p{L}/u;

// Attributes and props that a person reads or hears.
const READ_BY_PEOPLE =
  /^(alt|title|placeholder|label|description|heading|aria-(label|description|placeholder|roledescription|valuetext|braillelabel))$/;

/** The parts of an expression that hold fixed text and that the page can show. */
function fixedTexts(node: TSESTree.Node): TSESTree.Node[] {
  switch (node.type) {
    case AST_NODE_TYPES.Literal:
      return typeof node.value === "string" && LETTER.test(node.value)
        ? [node]
        : [];
    case AST_NODE_TYPES.TemplateLiteral:
      return node.quasis.some((part) => LETTER.test(part.value.raw))
        ? [node]
        : [];
    case AST_NODE_TYPES.ConditionalExpression:
      return [...fixedTexts(node.consequent), ...fixedTexts(node.alternate)];
    case AST_NODE_TYPES.LogicalExpression:
      return [...fixedTexts(node.left), ...fixedTexts(node.right)];
    case AST_NODE_TYPES.BinaryExpression:
      // A comparison gives no text.
      return node.operator === "+"
        ? [...fixedTexts(node.left), ...fixedTexts(node.right)]
        : [];
    case AST_NODE_TYPES.JSXExpressionContainer:
      return fixedTexts(node.expression);
    default:
      return [];
  }
}

/** Each text for people is a key of the translation files (part 08, section 17). */
export const fixedText = ESLintUtils.RuleCreator.withoutDocs({
  meta: {
    type: "problem",
    messages: {
      fixed: "Fixed text. Write it into the translation files and use its key.",
    },
    schema: [],
  },
  create(context) {
    function check(node: TSESTree.Node | null): void {
      if (node === null) return;
      for (const text of fixedTexts(node)) {
        context.report({ node: text, messageId: "fixed" });
      }
    }
    return {
      JSXText(node) {
        if (LETTER.test(node.value)) {
          context.report({ node, messageId: "fixed" });
        }
      },
      ":matches(JSXElement, JSXFragment) > JSXExpressionContainer": (
        node: TSESTree.JSXExpressionContainer,
      ) => {
        check(node.expression);
      },
      JSXAttribute(node) {
        const name = node.name.name;
        if (typeof name === "string" && READ_BY_PEOPLE.test(name)) {
          check(node.value);
        }
      },
      "AssignmentExpression[left.property.name='title']": (
        node: TSESTree.AssignmentExpression,
      ) => {
        check(node.right);
      },
    };
  },
});

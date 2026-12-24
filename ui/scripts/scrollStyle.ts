import type { Plugin } from "vite";

// While a dialog is open on an iPhone, React Aria adds a style element, which the CSP blocks (part
// 08, section 21). It has no switch for it. So the build takes these lines out, and src/design/base.css
// has the same rule.

/** The file of the library, for its test. */
export const SCROLL_FILE =
  "react-aria/dist/private/overlays/usePreventScroll.mjs";

const STYLE =
  /style\.textContent = `\s*@layer \{\s*\* \{\s*overscroll-behavior: contain;\s*\}\s*\}`\.trim\(\);\s*document\.head\.prepend\(style\);/;

export function withoutScrollStyle(code: string): string {
  if (!STYLE.test(code)) {
    throw new Error(
      "usePreventScroll of React Aria is new: compare its style with base.css",
    );
  }
  return code.replace(STYLE, "");
}

export function noScrollStyle(): Plugin {
  return {
    name: "docvault-no-scroll-style",
    enforce: "pre",
    transform(code, id) {
      return id.replaceAll("\\", "/").includes(`/${SCROLL_FILE}`)
        ? { code: withoutScrollStyle(code), map: null }
        : null;
    },
  };
}

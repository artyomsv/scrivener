import { JSDOM } from "jsdom";

/** What the CSP would block in an HTML file: inline scripts, styles and handlers. */
export function inlineCode(html: string): string[] {
  const { document } = new JSDOM(html).window;
  const problems: string[] = [];
  for (const element of document.querySelectorAll("*")) {
    const name = element.localName;
    if (name === "style") problems.push("a style element");
    if (name === "script" && element.getAttribute("src") === null) {
      problems.push("a script without src");
    }
    for (const { name: attribute, value } of element.attributes) {
      if (attribute === "style" || attribute.startsWith("on")) {
        problems.push(`the attribute ${attribute} of ${name}`);
      }
      if (/^\s*(javascript|data):/i.test(value)) {
        problems.push(`an address with code in ${attribute} of ${name}`);
      }
    }
  }
  return problems;
}

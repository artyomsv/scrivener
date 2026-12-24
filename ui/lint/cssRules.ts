export interface Declaration {
  name: string;
  value: string;
}

export interface CssRule {
  /** The selector, and before it each block around the rule, for example "@media print". */
  place: readonly string[];
  declarations: readonly Declaration[];
}

/** The rules of a CSS file that have declarations. Good for our own files, which hold no braces in texts. */
export function cssRules(css: string): CssRule[] {
  const rules: CssRule[] = [];
  const open: { heading: string; declarations: Declaration[] }[] = [];
  let text = "";

  function endDeclaration(): void {
    const [name = "", ...value] = text.split(":");
    text = "";
    if (value.length === 0) return;
    open.at(-1)?.declarations.push({
      name: name.trim(),
      value: value.join(":").trim(),
    });
  }

  for (const character of css.replaceAll(/\/\*[^]*?\*\//g, " ")) {
    if (character === "{") {
      const heading = text.trim().replaceAll(/\s+/g, " ");
      open.push({ heading, declarations: [] });
      text = "";
    } else if (character === ";") {
      endDeclaration();
    } else if (character === "}") {
      endDeclaration();
      const block = open.pop();
      if (block === undefined) throw new Error("A } without a {");
      if (block.declarations.length === 0) continue;
      const place = [...open, block].map(({ heading }) => heading);
      rules.push({ place, declarations: block.declarations });
    } else {
      text += character;
    }
  }
  if (open.length > 0) throw new Error("A { without a }");
  return rules;
}

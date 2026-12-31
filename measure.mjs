// Says why axe gave no answer about the contrast. The result of the test stays the same.
import fs from "node:fs";
const file = "e2e/fixtures/axe.ts";
let text = fs.readFileSync(file, "utf8");
text = text.replace("const { passes, violations } =", "const { passes, violations, incomplete } =").replace(
  '    throw new Error("axe did',
  `    const opacity = await page.evaluate(() =>
      [...document.querySelectorAll("[role=alertdialog]")].flatMap((e) => {
        const all: string[] = [];
        for (let at: Element | null = e; at; at = at.parentElement)
          all.push(at.className + "=" + getComputedStyle(at).opacity + "/" + String(at.getAnimations().length));
        return all;
      }),
    );
    console.log("MEASURE now", JSON.stringify(opacity));
    for (const { id, nodes } of incomplete)
      console.log("MEASURE", id, nodes.map((n) => n.target.join() + " " + JSON.stringify(n.any.map((a) => [a.message, a.data]))).slice(0, 4).join(" | "));
    throw new Error("axe did`);
fs.writeFileSync(file, text);

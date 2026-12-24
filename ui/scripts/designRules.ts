/** Paths with "/" and their content. */
export type Files = ReadonlyMap<string, Buffer>;

// Part 08, section 20.
const MAX_FONTS = 3;
const MAX_FONT_BYTES = 150_000;

const LICENCES = ["licences/archivo.txt", "licences/martian-mono.txt"];
const PAGE_TITLE = "TEST component page";
const PLACEHOLDER = "TEST-ONLY";

function holding(files: Files, text: string): string[] {
  return [...files]
    .filter(([, content]) => content.includes(text))
    .map(([file]) => file);
}

/**
 * What a production build does wrong. "source" is src/design, because the build drops the comments
 * of a CSS file. "componentPage" is the build with the component page: without its title there, the
 * search for the title proves nothing.
 */
export function designProblems(
  dist: Files,
  source: Files,
  componentPage: Files,
): string[] {
  const fonts = [...dist].filter(([file]) => file.endsWith(".woff2"));
  const bytes = fonts.reduce((sum, [, content]) => sum + content.length, 0);
  const html = dist.get("index.html")?.toString() ?? "";
  const theme = html.indexOf('<script src="/theme.js"></script>');
  const app = html.indexOf('<script type="module"');
  return [
    ...(holding(componentPage, PAGE_TITLE).length > 0
      ? []
      : [`the build of the component page has no "${PAGE_TITLE}"`]),
    ...holding(dist, PAGE_TITLE).map((file) => `${file}: the component page`),
    ...[...holding(dist, PLACEHOLDER), ...holding(source, PLACEHOLDER)].map(
      (file) => `${file}: the mark ${PLACEHOLDER}`,
    ),
    ...(fonts.length > 0 && fonts.length <= MAX_FONTS
      ? []
      : [`${String(fonts.length)} fonts and not 1 to ${String(MAX_FONTS)}`]),
    ...(bytes <= MAX_FONT_BYTES
      ? []
      : [`${String(bytes)} bytes of fonts, max ${String(MAX_FONT_BYTES)}`]),
    ...["theme.js", ...LICENCES]
      .filter((file) => !dist.has(file))
      .map((file) => `${file} is missing`),
    ...(theme >= 0 && theme < app
      ? []
      : ["index.html does not load theme.js before the app"]),
  ];
}

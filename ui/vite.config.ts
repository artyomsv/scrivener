import path from "node:path";
import { lingui } from "@lingui/vite-plugin";
import { defineConfig } from "vitest/config";
import { importEarly, withoutStartFile } from "./scripts/preloads.ts";
import { noScrollStyle } from "./scripts/scrollStyle.ts";
import { printStartParts } from "./scripts/startParts.ts";

/** The internal page with all components. It is never in the production build. */
const COMPONENT_PAGE = {
  outDir: "build/components",
  rolldownOptions: {
    input: path.resolve(import.meta.dirname, "components.html"),
  },
};

export default defineConfig(({ mode }) => ({
  plugins: [
    lingui({ failOnMissing: true, failOnCompileError: true }),
    importEarly(),
    noScrollStyle(),
    ...(mode === "components" ? [] : [printStartParts()]),
  ],
  build: {
    // The CSP permits no "data:" address, so no file goes into the code as text.
    assetsInlineLimit: 0,
    sourcemap: false,
    modulePreload: {
      // Its code calls fetch, and all browsers that we support know "modulepreload".
      polyfill: false,
      // A part that loads later, like the scanner, uses code of the start file. Vite then asks the
      // browser to load the start file early, but it runs already. WebKit loads it a second time.
      resolveDependencies: (_file, files) => withoutStartFile(files),
    },
    ...(mode === "components" ? COMPONENT_PAGE : {}),
  },
  test: {
    environment: "jsdom",
    include: ["{src,lint,scripts}/**/*.test.{ts,tsx}"],
    setupFiles: ["src/test/setup.ts"],
  },
}));

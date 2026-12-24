import path from "node:path";
import { lingui } from "@lingui/vite-plugin";
import { defineConfig } from "vitest/config";
import { noScrollStyle } from "./scripts/scrollStyle.ts";

/** The internal page with all components. It is never in the production build. */
const COMPONENT_PAGE = {
  outDir: "build/components",
  rolldownOptions: {
    input: path.resolve(import.meta.dirname, "components.html"),
  },
};

export default defineConfig(({ mode }) => ({
  base: mode === "components" ? "/component-page/" : "/",
  plugins: [
    lingui({ failOnMissing: true, failOnCompileError: true }),
    noScrollStyle(),
  ],
  build: {
    // The CSP permits no "data:" address, so no file goes into the code as text.
    assetsInlineLimit: 0,
    sourcemap: false,
    // Its code calls fetch, and all browsers that we support know "modulepreload".
    modulePreload: { polyfill: false },
    ...(mode === "components" ? COMPONENT_PAGE : {}),
  },
  test: {
    environment: "jsdom",
    include: ["{src,lint,scripts}/**/*.test.{ts,tsx}"],
    setupFiles: ["src/test/setup.ts"],
  },
}));

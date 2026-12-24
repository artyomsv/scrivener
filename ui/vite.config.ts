import { lingui } from "@lingui/vite-plugin";
import { defineConfig } from "vitest/config";

export default defineConfig({
  plugins: [lingui({ failOnMissing: true, failOnCompileError: true })],
  build: {
    // The CSP permits no "data:" address, so no file goes into the code as text.
    assetsInlineLimit: 0,
    sourcemap: false,
    // Its code calls fetch, and all browsers that we support know "modulepreload".
    modulePreload: { polyfill: false },
  },
  test: {
    environment: "jsdom",
    include: ["{src,lint,scripts}/**/*.test.{ts,tsx}"],
    setupFiles: ["src/test/setup.ts"],
  },
});

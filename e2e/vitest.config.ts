import { defineConfig } from "vitest/config";

// Tests of this project itself. Playwright runs the browser tests in tests/.
export default defineConfig({
  test: { include: ["*.test.ts", "lint/*.test.ts"] },
});

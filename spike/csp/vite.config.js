import { defineConfig } from 'vite';

// One named chunk for each library: the source file of a violation then names the library.
const library = (name, pattern, priority) => ({
  name,
  priority,
  test: new RegExp(`[\\\\/]node_modules[\\\\/](?:${pattern})[\\\\/]`),
});

export default defineConfig({
  build: {
    rolldownOptions: {
      output: {
        codeSplitting: {
          groups: [
            library('react', 'react|react-dom|scheduler|use-sync-external-store', 30),
            library('lingui', '@lingui|@messageformat', 20),
            library('uqr', 'uqr', 20),
            library('lean-qr', 'lean-qr', 20),
            library(
              'react-aria',
              'react-aria-components|react-aria|react-stately|@internationalized|@swc|aria-hidden|clsx|client-only',
              10,
            ),
          ],
        },
      },
    },
  },
});

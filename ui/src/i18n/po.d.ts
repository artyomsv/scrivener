// @lingui/vite-plugin compiles these files in the build.
declare module "*.po" {
  import type { Messages } from "@lingui/core";
  export const messages: Messages;
}

// The same file as a module of its own. The plugin knows only this word.
declare module "*.po?lingui" {
  import type { Messages } from "@lingui/core";
  export const messages: Messages;
}

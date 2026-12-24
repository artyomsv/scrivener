// @lingui/vite-plugin compiles these files in the build.
declare module "*.po" {
  import type { Messages } from "@lingui/core";
  export const messages: Messages;
}

import { setupI18n } from "@lingui/core";

/** Without "missing", Lingui writes to the console when a key has no text. */
export const i18n = setupI18n({ missing: (_locale, key) => key });

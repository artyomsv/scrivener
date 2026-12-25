import { expectTypeOf, it } from "vitest";
import type { Language as ApiLanguage } from "../api/generated";
import type { Language } from "../i18n/language";

// i18n imports nothing of ours, so it has its own type. "npm run typecheck" compares both.
it("the app and the server know the same languages", () => {
  expectTypeOf<Language>().toEqualTypeOf<ApiLanguage>();
});

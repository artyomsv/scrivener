import { type ReactElement, useState } from "react";
import { SegmentedControl } from "../design/primitives/SegmentedControl";
import type { Language } from "../i18n/language";
import { switchLanguage } from "../i18n/switchLanguage";
import { useLanguage } from "../i18n/useLanguage";
import { useText } from "../i18n/useText";
import {
  readTheme,
  storePreference,
  switchTheme,
  type Theme,
} from "./preferences";

function showLanguage(next: Language): void {
  storePreference("lang", next);
  void switchLanguage(next);
}

/** Language and theme before the login. Both work without a reload. */
export function LookSwitches(): ReactElement {
  const text = useText();
  const language = useLanguage();
  const [theme, setTheme] = useState<Theme>(readTheme);
  return (
    <>
      <SegmentedControl<Language>
        label={text("field.language")}
        value={language}
        onChange={showLanguage}
        segments={[
          {
            value: "en",
            label: text("value.language_en"),
            labelLang: "en",
          },
          {
            value: "de",
            label: text("value.language_de"),
            labelLang: "de",
          },
        ]}
      />
      <SegmentedControl<Theme>
        label={text("field.theme")}
        value={theme}
        onChange={(next) => {
          switchTheme(next);
          setTheme(next);
        }}
        segments={[
          { value: "light", label: text("value.theme_light") },
          { value: "dark", label: text("value.theme_dark") },
          { value: "system", label: text("value.theme_system") },
        ]}
      />
    </>
  );
}

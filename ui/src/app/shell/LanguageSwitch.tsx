import type { ReactElement } from "react";
import { SegmentedButtons } from "../../design/primitives/SegmentedButtons";
import type { Language } from "../../i18n/language";
import { switchLanguage } from "../../i18n/switchLanguage";
import { useLanguage } from "../../i18n/useLanguage";
import { useText } from "../../i18n/useText";
import { tellTabs } from "../../session/tabMessages";
import { storePreference } from "../preferences";

function choose(language: Language): void {
  storePreference("lang", language);
  void switchLanguage(language);
  tellTabs("preferences");
}

/** For the pages before the login. Each language has its own name, so everybody finds it. */
export function LanguageSwitch(): ReactElement {
  const text = useText();
  return (
    <SegmentedButtons
      label={text("language.title")}
      value={useLanguage()}
      choices={[
        { value: "en", label: text("language.en"), lang: "en" },
        { value: "de", label: text("language.de"), lang: "de" },
      ]}
      onChange={choose}
    />
  );
}

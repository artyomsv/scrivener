import { type ReactElement, useState } from "react";
import { useAnnouncer } from "../../design/primitives/LiveRegions";
import { Icon } from "../../design/primitives/Icon";
import { SegmentedButtons } from "../../design/primitives/SegmentedButtons";
import { type Language, LANGUAGES } from "../../i18n/language";
import { tryLanguage } from "../../i18n/switchLanguage";
import { useLanguage } from "../../i18n/useLanguage";
import { useText } from "../../i18n/useText";
import { tellTabs } from "../../session/tabMessages";
import { storePreference } from "../preferences";
import styles from "./LanguageSwitch.module.css";

/**
 * For the pages before the login. Each language has its own name, so everybody finds it. The problem is there
 * when the texts of the other language did not come.
 */
export function useLanguageSwitch(): {
  buttons: ReactElement;
  problem: ReactElement | null;
} {
  const text = useText();
  const { announce } = useAnnouncer();
  const now = useLanguage();
  const [problemOf, setFailed] = useState<Language | null>(null);
  // Nobody knows which of the two languages the person reads.
  const words = {
    en: text("language.failed_en"),
    de: text("language.failed_de"),
  };

  async function choose(language: Language): Promise<void> {
    setFailed(null);
    const result = await tryLanguage(language);
    if (result === "failed") {
      setFailed(language);
      // One message per sentence, so that each has the voice of its language.
      announce(`${words.en} ${words.de}`);
    }
    // A language without its texts is not stored: the next start of the app would fail with it.
    if (result !== "done") return;
    storePreference("lang", language);
    tellTabs("preferences");
  }

  return {
    buttons: (
      <SegmentedButtons
        label={text("language.title")}
        value={now}
        choices={[
          { value: "en", label: text("language.en"), lang: "en" },
          { value: "de", label: text("language.de"), lang: "de" },
        ]}
        onChange={(language) => {
          void choose(language);
        }}
      />
    ),
    // Another tab can bring the language later. Then the text is not true any more.
    problem:
      problemOf === null || problemOf === now ? null : (
        <p className={styles["problem"]}>
          <Icon name="cross" size="small" />
          <span>
            {LANGUAGES.map((language) => (
              <span key={language} lang={language}>
                {words[language]}
              </span>
            ))}
          </span>
        </p>
      ),
  };
}

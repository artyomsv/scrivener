import { type ReactElement, useState } from "react";
import { Button } from "../../design/primitives/Button";
import { LANGUAGES, type Language } from "../../i18n/language";
import { switchLanguage } from "../../i18n/switchLanguage";
import { useLanguage } from "../../i18n/useLanguage";
import {
  readTheme,
  storePreference,
  switchTheme,
  type Theme,
  THEMES,
} from "../preferences";
import { ButtonSamples } from "./ButtonSamples";
import styles from "./ComponentPage.module.css";
import { DialogSamples } from "./DialogSamples";
import { FieldSamples } from "./FieldSamples";
import { FormSamples } from "./FormSamples";
import { IconSamples } from "./IconSamples";
import { NoticeSamples } from "./NoticeSamples";
import { Sample } from "./Sample";
import { TableSamples } from "./TableSamples";
import { VaultCodeSamples } from "./VaultCodeSamples";

/**
 * Each component with all its states, in both themes and languages (part 08, section 15.2). Only
 * "vite build --mode components" builds it. scripts/checkDesign.ts looks for its title in dist/.
 * A new component gets its own file with samples here.
 */
export function ComponentPage(): ReactElement {
  const [theme, setTheme] = useState<Theme>(readTheme);
  const language = useLanguage();

  function showTheme(next: Theme): void {
    switchTheme(next);
    setTheme(next);
  }

  function showLanguage(next: Language): void {
    storePreference("lang", next);
    void switchLanguage(next);
  }

  return (
    <main className={styles["page"]}>
      <title>TEST component page</title>
      <h1>Components</h1>
      <p role="status" className={styles["status"]}>
        {`Theme: ${theme}. Language: ${language}.`}
      </p>
      <div className={styles["row"]}>
        {THEMES.map((each) => (
          <Button
            key={each}
            size="small"
            onPress={() => {
              showTheme(each);
            }}
          >
            {`Theme ${each}`}
          </Button>
        ))}
        {LANGUAGES.map((each) => (
          <Button
            key={each}
            size="small"
            onPress={() => {
              showLanguage(each);
            }}
          >
            {`Language ${each}`}
          </Button>
        ))}
      </div>
      <Sample title="Icons">
        <IconSamples />
      </Sample>
      <ButtonSamples />
      <FieldSamples />
      <FormSamples />
      <VaultCodeSamples />
      <TableSamples />
      <DialogSamples />
      <NoticeSamples />
    </main>
  );
}

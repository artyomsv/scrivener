import { type ReactElement, useEffect, useState } from "react";
import { SegmentedButtons } from "../../design/primitives/SegmentedButtons";
import { useText } from "../../i18n/useText";
import { onTabMessage, tellTabs } from "../../session/tabMessages";
import { readTheme, switchTheme, type Theme } from "../preferences";

/** For the welcome page. It works without a reload. */
export function ThemeSwitch(): ReactElement {
  const text = useText();
  const [theme, setTheme] = useState<Theme>(readTheme);
  useEffect(
    () =>
      onTabMessage((message) => {
        if (message === "preferences") setTheme(readTheme());
      }),
    [],
  );
  return (
    <SegmentedButtons<Theme>
      label={text("field.theme")}
      value={theme}
      choices={[
        { value: "light", label: text("value.theme_light") },
        { value: "dark", label: text("value.theme_dark") },
        { value: "system", label: text("value.theme_system") },
      ]}
      onChange={(next) => {
        switchTheme(next);
        setTheme(next);
        tellTabs("preferences");
      }}
    />
  );
}

import type { ReactElement } from "react";
import { useLanguageSwitch } from "./useLanguageSwitch";

/** The buttons with the problem below them. */
export function LanguageSwitch(): ReactElement {
  const { buttons, problem } = useLanguageSwitch();
  return (
    <>
      {buttons}
      {problem}
    </>
  );
}

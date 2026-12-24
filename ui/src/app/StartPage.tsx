import type { ReactElement } from "react";
import { useText } from "../i18n/useText";

export function StartPage(): ReactElement {
  const text = useText();
  return (
    <main>
      <title>{text("app.name")}</title>
      <h1>{text("app.name")}</h1>
    </main>
  );
}

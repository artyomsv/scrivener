import "../../design/base.css";
import { I18nProvider } from "@lingui/react";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import { Toasts } from "../../design/primitives/Toasts";
import { i18n } from "../../i18n/i18n";
import { chooseLanguage } from "../../i18n/language";
import { switchLanguage } from "../../i18n/switchLanguage";
import { readPreference } from "../preferences";
import { ComponentPage } from "./ComponentPage";

await switchLanguage(
  chooseLanguage({
    stored: readPreference("lang"),
    browser: navigator.languages,
  }),
);
const container = document.getElementById("root");
if (container !== null) {
  createRoot(container).render(
    <StrictMode>
      <I18nProvider i18n={i18n}>
        <LiveRegions>
          <Toasts>
            <ComponentPage />
          </Toasts>
        </LiveRegions>
      </I18nProvider>
    </StrictMode>,
  );
}

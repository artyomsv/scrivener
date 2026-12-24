import "../../design/base.css";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { chooseLanguage } from "../../i18n/language";
import { LanguageProvider } from "../../i18n/LanguageProvider";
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
      <LanguageProvider>
        <ComponentPage />
      </LanguageProvider>
    </StrictMode>,
  );
}

import "../design/base.css";
import { I18nProvider } from "@lingui/react";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { LiveRegions } from "../design/primitives/LiveRegions";
import { Toasts } from "../design/primitives/Toasts";
import { i18n } from "../i18n/i18n";
import { chooseLanguage } from "../i18n/language";
import { switchLanguage } from "../i18n/switchLanguage";
import { readPreference } from "./preferences";
import { StartPage } from "./StartPage";

async function start(container: HTMLElement): Promise<void> {
  await switchLanguage(
    chooseLanguage({
      stored: readPreference("lang"),
      browser: navigator.languages,
    }),
  );
  createRoot(container).render(
    <StrictMode>
      <I18nProvider i18n={i18n}>
        <LiveRegions>
          <Toasts>
            <StartPage />
          </Toasts>
        </LiveRegions>
      </I18nProvider>
    </StrictMode>,
  );
}

const container = document.getElementById("root");
if (container === null) {
  throw new Error("index.html has no element with the ID root");
}
void start(container);

import "../design/base.css";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { LiveRegions } from "../design/primitives/LiveRegions";
import { Toasts } from "../design/primitives/Toasts";
import { chooseLanguage } from "../i18n/language";
import { LanguageProvider } from "../i18n/LanguageProvider";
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
      <LanguageProvider>
        <LiveRegions>
          <Toasts>
            <StartPage />
          </Toasts>
        </LiveRegions>
      </LanguageProvider>
    </StrictMode>,
  );
}

const container = document.getElementById("root");
if (container === null) {
  throw new Error("index.html has no element with the ID root");
}
void start(container);

import "../../design/base.css";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { connectSession } from "../../api/sessionPort";
import { LiveRegions } from "../../design/primitives/LiveRegions";
import { Toasts } from "../../design/primitives/Toasts";
import { chooseLanguage } from "../../i18n/language";
import { LanguageProvider } from "../../i18n/LanguageProvider";
import { loadTexts, switchLanguage } from "../../i18n/switchLanguage";
import { openPeriod } from "../../session/openPeriod";
import { ROOT_HANDLERS } from "../errors/supportFacts";
import { readPreference } from "../preferences";
import { ComponentPage } from "./ComponentPage";
import { lockSample } from "./LockSample";
import { screenSample } from "./ScreenSamples";
import { shellSample } from "./ShellSamples";
import { uploadSample } from "./UploadSample";

connectSession({ openPeriod });
await loadTexts(["unlock", "setup", "documents"]);
await switchLanguage(
  chooseLanguage({
    stored: readPreference("lang"),
    browser: navigator.languages,
  }),
);
const container = document.getElementById("root");
if (container !== null) {
  createRoot(container, ROOT_HANDLERS).render(
    <StrictMode>
      <LanguageProvider>
        <LiveRegions>
          <Toasts>
            {screenSample(window.location.hash) ??
              shellSample(window.location.hash) ??
              uploadSample(window.location.hash) ??
              lockSample(window.location.hash) ?? <ComponentPage />}
          </Toasts>
        </LiveRegions>
      </LanguageProvider>
    </StrictMode>,
  );
}

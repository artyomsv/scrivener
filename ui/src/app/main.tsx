import "../design/base.css";
import { QueryClientProvider } from "@tanstack/react-query";
import { type ReactElement, StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { makeQueryClient } from "../api/queryClient";
import { connectSession } from "../api/sessionPort";
import { LiveRegions } from "../design/primitives/LiveRegions";
import { Toasts } from "../design/primitives/Toasts";
import { chooseLanguage } from "../i18n/language";
import { LanguageProvider } from "../i18n/LanguageProvider";
import { switchLanguage } from "../i18n/switchLanguage";
import { missingFunctions } from "../session/browserFunctions";
import { openPeriod } from "../session/openPeriod";
import { loadAgain, openPath } from "./browserPage";
import { RootBoundary } from "./errors/boundaries";
import { ScreenFrame } from "./errors/ScreenFrame";
import { OldBrowserScreen } from "./errors/startScreens";
import { ROOT_HANDLERS } from "./errors/supportFacts";
import { lockNow } from "./lockNow";
import { readPreference } from "./preferences";
import { StartPage } from "./StartPage";
import { registerStartReactions } from "./startReactions";

const PRIVACY = "/privacy";

const queryClient = makeQueryClient();

async function lockAndLeave(): Promise<void> {
  await lockNow(queryClient);
  openPath("/unlock");
}

function App(): ReactElement {
  const missing = missingFunctions();
  // Screen X6 has a button to the privacy page, so that page stays open in an old browser.
  if (missing.length > 0 && window.location.pathname !== PRIVACY) {
    return (
      <ScreenFrame>
        <OldBrowserScreen
          missing={missing}
          onPrivacy={() => {
            openPath(PRIVACY);
          }}
        />
      </ScreenFrame>
    );
  }
  return <StartPage />;
}

async function start(container: HTMLElement): Promise<void> {
  connectSession({ openPeriod });
  // Until the router is there, each of these pages is a new load of the app.
  registerStartReactions(queryClient, openPath);
  await switchLanguage(
    chooseLanguage({
      stored: readPreference("lang"),
      browser: navigator.languages,
    }),
  );
  createRoot(container, ROOT_HANDLERS).render(
    <StrictMode>
      <LanguageProvider>
        <LiveRegions>
          <Toasts>
            <RootBoundary onLoadAgain={loadAgain} onLock={lockAndLeave}>
              <QueryClientProvider client={queryClient}>
                <App />
              </QueryClientProvider>
            </RootBoundary>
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

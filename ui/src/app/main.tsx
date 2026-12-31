import "../design/base.css";
import { QueryClientProvider } from "@tanstack/react-query";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { clearAtLock } from "../api/openedData";
import { makeQueryClient } from "../api/queryClient";
import { connectSession } from "../api/sessionPort";
import { LiveRegions } from "../design/primitives/LiveRegions";
import { Toasts } from "../design/primitives/Toasts";
import { chooseLanguage } from "../i18n/language";
import { LanguageProvider } from "../i18n/LanguageProvider";
import { switchLanguage } from "../i18n/switchLanguage";
import { missingFunctions } from "../session/browserFunctions";
import { openPeriod } from "../session/openPeriod";
import { AwayGate } from "./AwayGate";
import { dropBrokenPath, loadAgain, openPath } from "./browserPage";
import { RootBoundary } from "./errors/boundaries";
import { ROOT_HANDLERS } from "./errors/supportFacts";
import { lockNow } from "./lockNow";
import { listenForLocks } from "./pageLockEvents";
import { readPreference } from "./preferences";
import {
  AppPages,
  type AppRouter,
  jumpWith,
  makeRouter,
  needsLogin,
} from "./router";
import { loadShell } from "./shell/loadShell";
import { orStartHelp } from "./startHelp";
import { meQuery, publicConfigQuery } from "./startQueries";
import { registerStartReactions } from "./startReactions";
import { watchActivity } from "./watchActivity";
import { watchServer } from "./watchServer";
import { watchVaultEnd } from "./watchVaultEnd";

const queryClient = makeQueryClient();

async function lockAndLeave(): Promise<void> {
  await lockNow(queryClient);
  openPath("/unlock");
}

/** An old browser gets screen X6 in place of the page, and that needs nothing of the service. */
function startsWithShell(router: AppRouter): boolean {
  return needsLogin(router) && missingFunctions().length === 0;
}

async function start(container: HTMLElement): Promise<void> {
  connectSession({ openPeriod });
  dropBrokenPath();
  const router = makeRouter();
  registerStartReactions(queryClient, jumpWith(router));
  listenForLocks(queryClient);
  watchServer(queryClient);
  watchVaultEnd(queryClient);
  watchActivity(queryClient);
  // The first page waits for these answers, so the questions do not wait for the texts.
  if (startsWithShell(router)) {
    // RequireState and the page show a fault.
    queryClient.query(meQuery).catch(() => undefined);
    queryClient.query(publicConfigQuery).catch(() => undefined);
  }
  const language = chooseLanguage({
    stored: readPreference("lang"),
    browser: navigator.languages,
  });
  if (!(await orStartHelp(switchLanguage(language)))) return;
  // It comes while React draws the first picture. Together with the texts, it would hold them up.
  if (startsWithShell(router)) void loadShell();
  createRoot(container, ROOT_HANDLERS).render(
    <StrictMode>
      <LanguageProvider>
        <LiveRegions onForget={clearAtLock}>
          <AwayGate>
            <Toasts onForget={clearAtLock}>
              <RootBoundary onLoadAgain={loadAgain} onLock={lockAndLeave}>
                <QueryClientProvider client={queryClient}>
                  <AppPages router={router} />
                </QueryClientProvider>
              </RootBoundary>
            </Toasts>
          </AwayGate>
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

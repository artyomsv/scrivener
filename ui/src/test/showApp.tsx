import { QueryClientProvider } from "@tanstack/react-query";
import { render } from "@testing-library/react";
import { createMemoryRouter } from "react-router";
import { vi } from "vitest";
import { makeQueryClient } from "../api/queryClient";
import { connectSession } from "../api/sessionPort";
import { RootBoundary } from "../app/errors/boundaries";
import { ROOT_HANDLERS } from "../app/errors/supportFacts";
import { AppPages, makeRoutes } from "../app/router";
import { LiveRegions } from "../design/primitives/LiveRegions";
import { LanguageProvider } from "../i18n/LanguageProvider";
import { switchLanguage } from "../i18n/switchLanguage";
import { endPageLock } from "../session/lockedPage";

/** Shows the app at a path for a user with this state, from the boundary of the root on. */
export async function showApp(appState: string, path: string) {
  const answers: Record<string, object> = {
    "/api/me": { appState, roles: [], version: "TEST-0.0.1" },
    "/api/public-config": { appName: "TEST app", features: [], limits: {} },
  };
  endPageLock();
  vi.stubGlobal("scrollTo", vi.fn());
  vi.stubGlobal("fetch", (asked: string) => {
    const body = answers[asked];
    return body === undefined
      ? Promise.reject(new TypeError("TEST"))
      : Promise.resolve(Response.json(body));
  });
  const { signal } = new AbortController();
  connectSession({ openPeriod: () => ({ number: 1, signal }) });
  await switchLanguage("en");
  const onLoadAgain = vi.fn();
  const onLock = vi.fn(() => Promise.resolve());
  const router = createMemoryRouter(makeRoutes({}), { initialEntries: [path] });
  const { onCaughtError, onRecoverableError } = ROOT_HANDLERS;
  render(
    <LanguageProvider>
      <LiveRegions>
        <RootBoundary onLoadAgain={onLoadAgain} onLock={onLock}>
          <QueryClientProvider client={makeQueryClient()}>
            <AppPages router={router} />
          </QueryClientProvider>
        </RootBoundary>
      </LiveRegions>
    </LanguageProvider>,
    { onCaughtError, onRecoverableError },
  );
  return { router, onLoadAgain, onLock };
}

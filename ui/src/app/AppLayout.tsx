import { useQuery } from "@tanstack/react-query";
import { type ReactElement, Suspense, useState } from "react";
import { RouterProvider as LinkProvider } from "react-aria-components";
import { useLocation, useMatches, useNavigate } from "react-router";
import { useText } from "../i18n/useText";
import { missingFunctions } from "../session/browserFunctions";
import { isPathOf } from "../session/returnPath";
import { loadAgain, openPath } from "./browserPage";
import { RouteBoundary } from "./errors/boundaries";
import { OldBrowserScreen } from "./errors/startScreens";
import { type Flags, flagOf } from "./flags";
import { PageContent } from "./PageContent";
import { HOME, NOT_FOUND, type Page, PAGES } from "./pages";
import { RequireState } from "./RequireState";
import { AppFrame } from "./shell/AppFrame";
import { frameOf } from "./shell/frameOf";
import { meQuery } from "./startQueries";
import { usePageStart } from "./usePageStart";

const PRIVACY = "/privacy";

/** The router also takes a coded letter, a "/" at the end and any text as an ID. Our paths have one form only. */
function useOpenPage(): Page {
  const { pathname } = useLocation();
  const id = useMatches().at(-1)?.id;
  const page = PAGES.find(({ pageId }) => pageId === id);
  if (page === undefined || page === NOT_FOUND) return NOT_FOUND;
  return isPathOf(page.path, pathname) ? page : NOT_FOUND;
}

/** False after the first change of the page, also when the user comes back to the first one. */
function useIsFirst(entry: string): boolean {
  const [first, setFirst] = useState<string | null>(entry);
  if (first !== null && first !== entry) setFirst(null);
  return first === entry;
}

function PageStart({
  page,
  entry,
  isFirst,
}: {
  page: Page;
  entry: string;
  isFirst: boolean;
}): ReactElement | null {
  const text = useText();
  usePageStart(entry, isFirst);
  // NotFoundPage has its own title, as each screen that takes the place of a page.
  if (page === NOT_FOUND) return null;
  return <title>{`${text(page.titleKey)} - ${text("app.name")}`}</title>;
}

function isServerPath(path: string): path is `/api/${string}` {
  return path.startsWith("/api/");
}

/** Around each page: the frame, the guard and the boundary for errors. */
export function AppLayout({ flags }: { flags: Flags }): ReactElement {
  const { pathname, key } = useLocation();
  const navigate = useNavigate();
  const page = useOpenPage();
  const isFirst = useIsFirst(key);
  const [missing] = useState(missingFunctions);
  // RequireState asks. A page for everybody asks nothing, but it knows a user who came from another page.
  const { data: user } = useQuery({ ...meQuery, enabled: false });

  function open(path: string): void {
    // The login and the logout are pages of the service.
    if (isServerPath(path)) openPath(path);
    else void navigate(path);
  }

  // Screen X6 has a button to the privacy page, so that page stays open in an old browser.
  const isOld = missing.length > 0 && page.path !== PRIVACY;
  return (
    <LinkProvider navigate={open}>
      <AppFrame kind={isOld ? "public" : frameOf(page, user?.appState)}>
        {isOld ? (
          <OldBrowserScreen
            missing={missing}
            onPrivacy={() => {
              open(PRIVACY);
            }}
          />
        ) : (
          <RequireState
            page={page}
            path={pathname}
            flag={flagOf(page.pageId, flags)}
          >
            {(permitted) => (
              <RouteBoundary
                key={pathname}
                onLoadAgain={loadAgain}
                onHome={() => {
                  open(HOME);
                }}
              >
                <Suspense fallback={null}>
                  <PageStart
                    page={permitted ?? NOT_FOUND}
                    entry={key}
                    isFirst={isFirst}
                  />
                  <PageContent page={permitted ?? NOT_FOUND} />
                </Suspense>
              </RouteBoundary>
            )}
          </RequireState>
        )}
      </AppFrame>
    </LinkProvider>
  );
}

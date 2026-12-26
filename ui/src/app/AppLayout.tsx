import { useQuery } from "@tanstack/react-query";
import { type ReactElement, Suspense, useState } from "react";
import { RouterProvider as LinkProvider } from "react-aria-components";
import { useLocation, useMatches, useNavigate } from "react-router";
import { useText } from "../i18n/useText";
import { missingFunctions } from "../session/browserFunctions";
import { isPathOf, keepStartReason } from "../session/returnPath";
import { loadAgain, openPath } from "./browserPage";
import { RouteBoundary } from "./errors/boundaries";
import { OldBrowserScreen } from "./errors/startScreens";
import { type Flags, flagOf } from "./flags";
import { PageContent } from "./PageContent";
import { HOME, NOT_FOUND, type Page, PAGES } from "./pages";
import { RequireState } from "./RequireState";
import { StartWait } from "./StartWait";
import { AppFrame, type ShellFacts } from "./shell/AppFrame";
import { frameOf } from "./shell/frameOf";
import { LOGOUT_PATH } from "./shell/navigation";
import { useShellNotices } from "./shell/useShellNotices";
import { useVaultActions } from "./shell/useVaultActions";
import { WelcomeFooter } from "./shell/WelcomeFooter";
import { meQuery, publicConfigQuery } from "./startQueries";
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

/**
 * What the shell needs. RequireState asks for the user. A page for everybody asks nothing, but it knows a
 * user who came from another page.
 */
function useShell(page: Page, flags: Flags): ShellFacts | undefined {
  const { data: user } = useQuery({ ...meQuery, enabled: false });
  const { data: config } = useQuery({
    ...publicConfigQuery,
    enabled: user !== undefined && Object.keys(flags).length > 0,
  });
  const { actions, lock, hasFailed } = useVaultActions();
  const notices = useShellNotices(hasFailed, lock);
  if (user === undefined) return undefined;
  const features = config?.features ?? [];
  return { page, user, features, flags, actions, notices };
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
  const shell = useShell(page, flags);

  function open(path: string): void {
    // The login and the logout are pages of the service.
    if (path === LOGOUT_PATH) keepStartReason("LOGGED_OUT");
    if (isServerPath(path)) openPath(path);
    else void navigate(path);
  }

  // Screen X6 has a button to the privacy page, so that page stays open in an old browser.
  const isOld = missing.length > 0 && page.path !== PRIVACY;
  const kind = isOld ? "public" : frameOf(page, shell?.user.appState);
  return (
    <LinkProvider navigate={open}>
      <AppFrame
        kind={kind}
        shell={shell}
        footer={kind === "welcome" && <WelcomeFooter />}
      >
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
                <Suspense fallback={<StartWait />}>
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

import { useQuery, useQueryClient } from "@tanstack/react-query";
import {
  type ReactElement,
  type ReactNode,
  Suspense,
  useEffect,
  useState,
} from "react";
import { RouterProvider as LinkProvider } from "react-aria-components";
import { useLocation, useMatches, useNavigate } from "react-router";
import { useText } from "../i18n/useText";
import { missingFunctions } from "../session/browserFunctions";
import { loadAgain, openPath } from "./browserPage";
import { RouteBoundary } from "./errors/boundaries";
import { MissingFileError } from "./errors/missingFile";
import { OldBrowserScreen } from "./errors/startScreens";
import { type Flags, flagOf, isOn } from "./flags";
import { useLockWarning } from "./lockWarning/useLockWarning";
import { useVaultTimes } from "./lockWarning/useVaultTimes";
import { logOut } from "./logOut";
import { loadPageFiles, PageContent } from "./PageContent";
import { HOME, NOT_FOUND, openPageOf, type Page } from "./pages";
import { RequireState } from "./RequireState";
import { StartWait } from "./StartWait";
import { AppFrame, type ShellFacts } from "./shell/AppFrame";
import { frameOf } from "./shell/frameOf";
import { type LoadedShell, useLoadedShell } from "./shell/loadShell";
import { LOGOUT_PATH } from "./shell/navigation";
import { useShellNotices } from "./shell/useShellNotices";
import { useVaultActions } from "./shell/useVaultActions";
import { WelcomeFooter } from "./shell/WelcomeFooter";
import { meQuery, publicConfigQuery } from "./startQueries";
import { useLockDoubt } from "./lockDoubt";
import { useHold } from "./useHold";
import { usePageStart } from "./usePageStart";

const PRIVACY = "/privacy";

function useOpenPage(): Page {
  const { pathname } = useLocation();
  return openPageOf(useMatches().at(-1)?.id, pathname);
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

/** Shows no page before the shell is there, so nobody has typed anything yet when its file is missing. */
function AfterShell({
  loaded: { parts, isMissing },
  isNeeded,
  page,
  children,
}: {
  loaded: LoadedShell;
  /** False on a page for everybody, and as long as nobody is logged in. */
  isNeeded: boolean;
  /** The guard has permitted it. */
  page: Page;
  children: ReactNode;
}): ReactNode {
  const isWaiting = isNeeded && parts === undefined;
  useEffect(() => {
    if (isWaiting) loadPageFiles(page);
  }, [isWaiting, page]);
  if (!isNeeded) return children;
  // The boundary of the root has screen X5, with "Lock now".
  if (isMissing === true) {
    throw new MissingFileError("The file of the shell is missing");
  }
  return isWaiting ? <StartWait /> : children;
}

/**
 * What the shell needs. RequireState asks for the user. A page for everybody asks nothing, but it knows a
 * user who came from another page.
 */
function useShell(
  page: Page,
  flags: Flags,
  isOld: boolean,
): {
  facts: ShellFacts | undefined;
  loaded: LoadedShell;
  /** The page shows only with the shell. */
  needsShell: boolean;
  isWaiting: boolean;
  dialogs: ReactElement;
} {
  const { data: me, errorUpdateCount: meFaults } = useQuery({
    ...meQuery,
    enabled: false,
  });
  const hold = useHold();
  const user = me === undefined ? undefined : hold(me);
  const { data: config, errorUpdateCount: configFaults } = useQuery({
    ...publicConfigQuery,
    enabled: user !== undefined && Object.keys(flags).length > 0,
  });
  const isOpen = user?.appState === "OPEN";
  const isLoggedIn = user !== undefined && user.appState !== "ANONYMOUS";
  const isForAll = page.needs === "A";
  // main.tsx asks for the first page before that.
  const loaded = useLoadedShell(!isForAll || isLoggedIn || (isOld && isForAll));
  const { actions, lock, question } = useVaultActions(
    isOpen,
    loaded.parts?.LockEverywhere,
  );
  const times = useVaultTimes(isOpen ? me : undefined);
  const warning = useLockWarning(
    times,
    () => {
      lock("THIS");
    },
    loaded.parts?.LockWarning,
  );
  const lockDoubt = useLockDoubt();
  const notices = [...useShellNotices(lock, lockDoubt), ...warning.notices];
  const dialogs = (
    <>
      {question}
      {warning.dialog}
    </>
  );
  const features = config?.features ?? [];
  const hasFlag = flagOf(page.pageId, flags) !== undefined;
  const isOff = config !== undefined && !isOn(page.pageId, features, flags);
  // A start screen stays also while it tries again.
  const hasStartScreen =
    (me === undefined && meFaults > 0) ||
    (hasFlag && config === undefined && configFaults > 0);
  const isWaiting = !isOff && !hasStartScreen;
  const rest = {
    loaded,
    needsShell: isLoggedIn && !isForAll,
    isWaiting,
    dialogs,
  };
  if (user === undefined) return { facts: undefined, ...rest };
  return {
    facts: {
      page,
      user,
      features,
      flags,
      actions: { ...actions, ...warning.actions },
      times,
      notices,
      lockDoubt,
    },
    ...rest,
  };
}

function isServerPath(path: string): path is `/api/${string}` {
  return path.startsWith("/api/");
}

/** Around each page: the frame, the guard and the boundary for errors. */
export function AppLayout({ flags }: { flags: Flags }): ReactElement {
  const { pathname, key } = useLocation();
  const navigate = useNavigate();
  const client = useQueryClient();
  const page = useOpenPage();
  const isFirst = useIsFirst(key);
  const [missing] = useState(missingFunctions);
  // Screen X6 has a button to the privacy page, so that page stays open in an old browser.
  const isOld = missing.length > 0 && page.path !== PRIVACY;
  const {
    facts: shell,
    loaded,
    needsShell,
    isWaiting,
    dialogs,
  } = useShell(page, flags, isOld);

  function open(path: string): void {
    // The login and the logout are pages of the service.
    if (path === LOGOUT_PATH) logOut(client);
    else if (isServerPath(path)) openPath(path);
    else void navigate(path);
  }

  const kind = isOld
    ? "public"
    : frameOf(page, shell?.user.appState, isWaiting);
  return (
    <LinkProvider navigate={open}>
      <AppFrame
        kind={kind}
        shell={shell}
        parts={loaded.parts}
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
              <AfterShell
                loaded={loaded}
                isNeeded={needsShell}
                page={permitted ?? NOT_FOUND}
              >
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
              </AfterShell>
            )}
          </RequireState>
        )}
      </AppFrame>
      {dialogs}
    </LinkProvider>
  );
}

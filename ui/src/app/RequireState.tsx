import {
  useQuery,
  useQueryClient,
  type UseQueryResult,
} from "@tanstack/react-query";
import {
  type ReactNode,
  useCallback,
  useEffect,
  useRef,
  useState,
} from "react";
import { useNavigate } from "react-router";
import { ApiFault } from "../api/apiError";
import { takeReturnPath } from "../session/returnPath";
import { hasStartScreen, StartErrorScreen } from "./errors/startScreens";
import { type Decision, decide, isJump, type UserState } from "./guard";
import { keepPathBefore } from "./jump";
import { isLeaving } from "../session/leaving";
import { HOME, type Page, RETURN_PATHS } from "./pages";
import { StartWait } from "./StartWait";
import { meQuery, publicConfigQuery } from "./startQueries";
import { useHold } from "./useHold";

/** The state is not one that this version of the app knows. */
class UnknownStateError extends Error {
  override readonly name = "UnknownStateError";
}

/** Says that the page loads until the first answer is there. Without an answer, it shows X1, X2 or X3. */
function FirstAnswer<Data>({
  query: { data, error, refetch },
  children,
}: {
  query: UseQueryResult<Data>;
  children: (data: Data) => ReactNode;
}): ReactNode {
  // A new try deletes the error of the query. The screen must stay, because it counts the tries.
  const [lastError, setLastError] = useState<Error | null>(null);
  const shown = data === undefined ? (error ?? lastError) : null;
  if (shown !== lastError) setLastError(shown);
  const tryAgain = useCallback(async () => {
    await refetch();
  }, [refetch]);

  if (data !== undefined) return children(data);
  if (shown === null) return <StartWait />;
  if (shown instanceof ApiFault && hasStartScreen(shown)) {
    return <StartErrorScreen error={shown} onTryAgain={tryAgain} />;
  }
  throw shown;
}

interface GuardedProps {
  page: Page;
  path: string;
  /** Gets the page that the user may see, or null for "Page not found". */
  children: (page: Page | null) => ReactNode;
}

/** After the login, the service always opens the home page. From there the user goes to the wanted page. */
function targetOf(
  decision: Decision,
  path: string,
  { appState }: UserState,
  isLeft: boolean,
): string | null {
  if (path === HOME && appState !== "ANONYMOUS") {
    const wanted = takeReturnPath(RETURN_PATHS);
    if (wanted !== null) return wanted;
  }
  if (!isJump(decision)) return null;
  if (!isLeft) keepPathBefore(decision, path);
  return decision;
}

function Guarded({
  page,
  path,
  user,
  children,
}: GuardedProps & { user: UserState }): ReactNode {
  const navigate = useNavigate();
  const client = useQueryClient();
  const decision = decide(page, user);
  if (decision === "unknown") {
    throw new UnknownStateError("The app does not know this state");
  }
  // The return path can be read only once, so each decision is carried out once.
  const done = useRef<Decision>(null);
  useEffect(() => {
    if (done.current === decision) return;
    done.current = decision;
    const target = targetOf(decision, path, user, isLeaving(client));
    if (target !== null) void navigate(target, { replace: true });
  }, [decision, path, user, navigate, client]);

  if (isJump(decision)) return null;
  return children(decision === "page" ? page : null);
}

function NeedsUser({ page, path, children }: GuardedProps): ReactNode {
  const me = useQuery(meQuery);
  const hold = useHold();
  return (
    <FirstAnswer query={me}>
      {(user) => (
        <Guarded key={path} page={page} path={path} user={hold(user)}>
          {children}
        </Guarded>
      )}
    </FirstAnswer>
  );
}

function NeedsFlag({
  flag,
  ...guarded
}: GuardedProps & { flag: string }): ReactNode {
  const config = useQuery(publicConfigQuery);
  return (
    <FirstAnswer query={config}>
      {({ features }) =>
        features.includes(flag) ? (
          <RequireState {...guarded} />
        ) : (
          guarded.children(null)
        )
      }
    </FirstAnswer>
  );
}

/**
 * Compares what the page needs with the state of the user (part 08, section 2.3). It only shows the right
 * page and replaces no check of the service. A page for everybody waits for no answer.
 */
export function RequireState({
  flag,
  ...guarded
}: GuardedProps & {
  /** The page is off without this flag. */
  flag?: string | undefined;
}): ReactNode {
  if (flag !== undefined) return <NeedsFlag flag={flag} {...guarded} />;
  if (guarded.page.needs === "A") return guarded.children(guarded.page);
  return <NeedsUser {...guarded} />;
}

import type { QueryClient } from "@tanstack/react-query";
import type { ReactElement } from "react";
import {
  createBrowserRouter,
  type RouteObject,
  RouterProvider,
  useRouteError,
} from "react-router";
import type { ReactionPage } from "../api/reactions";
import { keepStartReason } from "../session/returnPath";
import { AppLayout } from "./AppLayout";
import { ROOT_HANDLERS, setSupportFacts } from "./errors/supportFacts";
import { FLAGS, type Flags } from "./flags";
import { keepPathBefore } from "./jump";
import { isLeaving } from "../session/leaving";
import { LeavingGate } from "./LeavingGate";
import { openPageOf, type Page, PAGES, type RouteHandle } from "./pages";

export type AppRouter = ReturnType<typeof createBrowserRouter>;

/** Else the router shows its own page with the message of the error. The boundary of the root has X4. */
function PassOn(): ReactElement {
  const error = useRouteError();
  throw error instanceof Error ? error : new Error("The router has an error");
}

function handleOf({ pageId, titleKey, needs, nav }: Page): RouteHandle {
  const handle = { pageId, titleKey, needs };
  return nav === undefined ? handle : { ...handle, nav };
}

/** AppLayout chooses what is shown, so the routes themselves are empty. */
export function makeRoutes(flags: Flags = FLAGS): RouteObject[] {
  return [
    {
      element: (
        <LeavingGate>
          <AppLayout flags={flags} />
        </LeavingGate>
      ),
      errorElement: <PassOn />,
      children: PAGES.map((page) => ({
        id: page.pageId,
        path: page.path,
        caseSensitive: true,
        handle: handleOf(page),
        element: null,
      })),
    },
  ];
}

/** Screen X4 names the page that was open. */
function tellOpenPage({ state }: AppRouter): void {
  const pageId = state.matches.at(-1)?.route.id;
  if (pageId !== undefined) setSupportFacts({ pageId });
}

export function makeRouter(): AppRouter {
  // usePageStart does this. The browser would do it before the page is there.
  window.history.scrollRestoration = "manual";
  const router = createBrowserRouter(makeRoutes());
  tellOpenPage(router);
  router.subscribe(() => {
    tellOpenPage(router);
  });
  return router;
}

/** The open page is only for a person who is logged in. An address with a wrong ID is a page for everybody. */
export function needsLogin({ state }: AppRouter): boolean {
  const routeId = state.matches.at(-1)?.route.id;
  return openPageOf(routeId, state.location.pathname).needs !== "A";
}

/** For the reactions to a code of the service. "Back" does not show the page that was refused. */
export function jumpWith(
  router: AppRouter,
  client: QueryClient,
): (page: ReactionPage) => void {
  return (page) => {
    const { pathname } = router.state.location;
    if (pathname === page) return;
    // A vault without a tested code cannot be opened. The set-up says how to go on.
    if (page === "/unlock" && pathname === "/setup") return;
    // The notes are for the next page then, and it has its own reason.
    if (!isLeaving(client)) {
      keepPathBefore(page, pathname);
      // Only the end of a login leads there.
      if (page === "/welcome") keepStartReason("LOGIN_ENDED");
    }
    void router.navigate(page, { replace: true });
  };
}

export function AppPages({ router }: { router: AppRouter }): ReactElement {
  return (
    <RouterProvider
      router={router}
      // Without it, the router writes each error to the console.
      onError={ROOT_HANDLERS.onCaughtError}
      // Else the page of an open vault could stay for a moment after a lock.
      useTransitions={false}
    />
  );
}

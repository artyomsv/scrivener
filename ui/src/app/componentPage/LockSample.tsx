import { QueryClientProvider, useQuery } from "@tanstack/react-query";
import { type ReactElement, useEffect, useState } from "react";
import {
  createMemoryRouter,
  Outlet,
  RouterProvider,
  useLocation,
} from "react-router";
import { apiFetch } from "../../api/apiFetch";
import { makeObjectUrl } from "../../api/objectUrls";
import { makeQueryClient } from "../../api/queryClient";
import { keys, READS } from "../../api/queryKeys";
import { Button } from "../../design/primitives/Button";
import { Dialog } from "../../design/primitives/Dialog";
import { AwayGate } from "../AwayGate";
import { listenForLocks } from "../pageLockEvents";
import { PAGES } from "../pages";
import { RequireState } from "../RequireState";
import { LockEverywhere } from "../shell/LockEverywhere";
import { useShellNotices } from "../shell/useShellNotices";
import { useVaultActions } from "../shell/useVaultActions";
import { meQuery } from "../startQueries";
import { useHold } from "../useHold";

// No page of the app shows a record yet, so T-UIX-03 has one here: a query, a file, a dialog and a field,
// behind the real guard and the real lock. The browser test answers the calls.

/** P23 needs a vault, but no open one. */
const STAYING = "/settings/keys";
const ID = "00000000-0000-4000-8000-000000000000";
const LATE_ID = "00000000-0000-4000-8000-000000000001";
const PICTURE =
  '<svg xmlns="http://www.w3.org/2000/svg" width="8" height="8"/>';

function read(documentId: string, signal?: AbortSignal): Promise<unknown> {
  return apiFetch("/api/documents/{documentId}", {
    ids: { documentId },
    ...(signal === undefined ? {} : { signal }),
    userAction: false,
  });
}

/** It never takes its address back. A page can forget this, so the lock must do it. */
function Picture(): ReactElement {
  const [url] = useState(() =>
    makeObjectUrl(new Blob([PICTURE], { type: "image/svg+xml" })),
  );
  return <img src={url} alt="TEST page" />;
}

function OpenedRecord({ onLate }: { onLate: () => void }): ReactElement {
  const [isAsked, setAsked] = useState(false);
  const { data } = useQuery({
    queryKey: keys.document(ID),
    queryFn: ({ signal }) => read(ID, signal),
  });
  const shown = JSON.stringify(data ?? null);
  return (
    <>
      <h1>TEST record</h1>
      <p>{shown}</p>
      <Picture />
      <label>
        TEST field
        <input />
      </label>
      <Button onPress={onLate}>Read a late record</Button>
      <Button
        onPress={() => {
          setAsked(true);
        }}
      >
        Open the record
      </Button>
      <Dialog
        title="TEST dialog"
        isOpen={isAsked}
        onClose={() => {
          setAsked(false);
        }}
        actions={null}
      >
        <p>{shown}</p>
      </Dialog>
    </>
  );
}

/** A page that stays at a lock. The service gives the name of the vault only while the vault is open. */
function StayingPage(): ReactElement {
  const { data } = useQuery({
    queryKey: READS["/api/vault"],
    queryFn: ({ signal }) =>
      apiFetch("/api/vault", { signal, userAction: false }),
  });
  return (
    <>
      <h1>TEST vault</h1>
      <p>{JSON.stringify(data ?? null)}</p>
    </>
  );
}

function Shell(): ReactElement {
  const { data } = useQuery({ ...meQuery, enabled: false });
  const hold = useHold();
  const { lock, question } = useVaultActions(
    data !== undefined && hold(data).appState === "OPEN",
    LockEverywhere,
  );
  const notices = useShellNotices(lock);
  return (
    <main id="main" tabIndex={-1}>
      <Button
        onPress={() => {
          lock("THIS");
        }}
      >
        Lock now
      </Button>
      {notices.map(({ kind, title }) => (
        <p key={kind}>{title}</p>
      ))}
      <Outlet />
      {question}
    </main>
  );
}

const client = makeQueryClient();

/** As a page that writes an answer into the cache itself, for example after a change. */
function readLate(): void {
  read(LATE_ID)
    .then(
      (data) => {
        client.setQueryData(keys.document(LATE_ID), data);
      },
      // The lock has stopped the call.
      () => undefined,
    )
    .finally(() => {
      // The test waits for it, because an answer that nobody takes changes nothing on the page.
      Object.assign(window, { testIsLateOver: true });
    });
}

function GuardedPage(): ReactElement {
  const { pathname } = useLocation();
  const page = PAGES.find(({ path }) => path === pathname);
  if (page === undefined) return <h1>TEST no page</h1>;
  return (
    <RequireState page={page} path={pathname}>
      {() => {
        if (page.needs === "V") return <OpenedRecord onLate={readLate} />;
        if (pathname === STAYING) return <StayingPage />;
        return <h1>TEST locked</h1>;
      }}
    </RequireState>
  );
}

function LockSample({ path }: { path: string }): ReactElement {
  const [router] = useState(() =>
    createMemoryRouter(
      [
        {
          element: <Shell />,
          children: [{ path: "*", element: <GuardedPage /> }],
        },
      ],
      { initialEntries: [path] },
    ),
  );
  useEffect(() => {
    // Only this internal page has it: the test looks into the cache.
    Object.assign(window, {
      testCache: () =>
        JSON.stringify(
          client
            .getQueryCache()
            .getAll()
            .map(({ queryKey, state }) => [queryKey, state.data]),
        ),
    });
    return listenForLocks(client);
  }, []);
  return (
    <AwayGate>
      <QueryClientProvider client={client}>
        <RouterProvider router={router} useTransitions={false} />
      </QueryClientProvider>
    </AwayGate>
  );
}

/** Undefined: the address does not name this sample. */
export function lockSample(hash: string): ReactElement | undefined {
  if (hash === "#lock") return <LockSample path="/documents" />;
  return hash === "#lock-stays" ? <LockSample path={STAYING} /> : undefined;
}

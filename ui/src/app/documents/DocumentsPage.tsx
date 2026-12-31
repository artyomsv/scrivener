import {
  useQuery,
  useQueryClient,
  useSuspenseQuery,
} from "@tanstack/react-query";
import { type ReactElement, useEffect, useRef, useState } from "react";
import { useSearchParams } from "react-router";
import { Button } from "../../design/primitives/Button";
import { DeleteDialog } from "../../features/documents/DeleteDialog";
import { DocumentList } from "../../features/documents/DocumentList";
import {
  documentListQuery,
  PAGE_SIZE,
  readListsAgain,
} from "../../features/documents/documentQueries";
import { FirstDocuments } from "../../features/documents/FirstDocuments";
import { UploadPanel, useChoice } from "../../features/documents/UploadPanel";
import type { DeleteRequest } from "../../features/documents/useDeletion";
import { useText } from "../../i18n/useText";
import { usePageStateNumber } from "../../session/pageState";
import { usePendingFiles } from "../../session/pendingFiles";
import { meQuery, publicConfigQuery } from "../startQueries";
import styles from "./DocumentsPage.module.css";

/** Only whole numbers from 1 on. Each other text is the first page (part 08, section 2.3). */
const PAGE = /^[1-9]\d{0,6}$/;

/** The page of the list is in the address, so "Back" and a reload show it again. Nothing else is there. */
function useOffset(): [number, (offset: number) => void] {
  const [parameters, setParameters] = useSearchParams();
  const page = parameters.get("page") ?? "";
  const offset = PAGE.test(page) ? (Number(page) - 1) * PAGE_SIZE : 0;
  return [
    offset,
    (next) => {
      const number = Math.floor(next / PAGE_SIZE) + 1;
      setParameters(number === 1 ? {} : { page: String(number) });
    },
  ];
}

/** A file that the service has stored is a new document. The list must not wait for the next poll. */
function useNewDocuments(): void {
  const client = useQueryClient();
  const stored = usePendingFiles().filter(
    ({ state }) => state === "SENT",
  ).length;
  useEffect(() => {
    if (stored > 0) readListsAgain(client);
  }, [client, stored]);
}

/** After it React Aria has given the focus back to the opener of a closed dialog, or has found none. */
const FOCUS_BACK_MILLISECONDS = 100;

interface Deleting {
  request: DeleteRequest | null;
  ask: (request: DeleteRequest) => void;
  close: (closed: DeleteRequest, isGone: boolean) => void;
}

/**
 * The one dialog D-DELETE of the page, for the list and for the upload panel. It names a document, so it
 * goes with each new page state: after another login nobody may see or confirm it.
 *
 * After a deletion the row of the opener is gone, and the focus would be nowhere. The opener names a
 * place for it.
 */
function useDeleting(pageState: number): Deleting {
  const [request, setRequest] = useState<DeleteRequest | null>(null);
  const [askedIn, setAskedIn] = useState(pageState);
  const [gone, setGone] = useState<DeleteRequest | null>(null);
  if (askedIn !== pageState) {
    setAskedIn(pageState);
    setRequest(null);
    setGone(null);
  }
  useEffect(() => {
    if (gone === null) return undefined;
    gone.onGone();
    // The dialog gives the focus back to its opener a moment later. That one is gone, so nothing has it.
    const timer = setTimeout(() => {
      if (document.activeElement === document.body) gone.onGone();
    }, FOCUS_BACK_MILLISECONDS);
    return () => {
      clearTimeout(timer);
    };
  }, [gone]);
  return {
    request,
    ask: setRequest,
    close: (closed, isGone) => {
      // An answer can come after "Cancel". Then another dialog can be open, and it stays.
      setRequest((open) => (open === closed ? null : open));
      if (isGone) setGone(closed);
    },
  };
}

/** Page P05 (part 08): the documents of the vault and the upload panel. */
export function DocumentsPage(): ReactElement {
  const text = useText();
  const { data: config } = useSuspenseQuery(publicConfigQuery);
  // RequireState has asked already. The files go only to the vault of this login.
  const { data: me } = useQuery({ ...meQuery, enabled: false });
  const [isOpen, setOpen] = useState(false);
  const [offset, setOffset] = useOffset();
  const list = useQuery(documentListQuery(offset));
  const choice = useChoice(config.limits, me?.loginMark);
  const pageState = usePageStateNumber();
  const [firstState] = useState(pageState);
  const deleting = useDeleting(pageState);
  const title = useRef<HTMLHeadingElement>(null);
  const listHeading = useRef<HTMLHeadingElement>(null);
  useNewDocuments();
  // The first page without a document. An empty later page is no empty vault.
  const isEmpty = list.data?.total === 0;
  const open = (): void => {
    setOpen(true);
  };
  const opener = (block: boolean): ReactElement => (
    <Button kind="primary" icon="add" block={block} onPress={open}>
      {text("upload.title")}
    </Button>
  );
  return (
    <div className={styles["page"]}>
      <header className={styles["head"]}>
        <h1 ref={title} tabIndex={-1}>
          {text("page.documents.title")}
        </h1>
        {!isEmpty && <div className={styles["wide"]}>{opener(false)}</div>}
      </header>
      {isEmpty ? (
        <FirstDocuments
          limits={config.limits}
          choice={choice}
          onChosen={open}
        />
      ) : (
        // The chosen row and the open form for a name are content. After another login they must not
        // come back with the list of the new person, so the list is built again.
        <DocumentList
          key={pageState}
          list={list}
          offset={offset}
          onOffset={setOffset}
          headingRef={listHeading}
          takesFocus={pageState !== firstState}
          onDelete={(target) => {
            deleting.ask({
              target,
              offset,
              // Without a document there is no list. Then the heading of the page is the nearest place.
              onGone: () => {
                const place = listHeading.current ?? title.current;
                place?.focus({ preventScroll: true });
              },
            });
          }}
        />
      )}
      {/* On a phone the button stays above the navigation. */}
      {!isEmpty && <div className={styles["small"]}>{opener(true)}</div>}
      <UploadPanel
        isOpen={isOpen}
        onClose={() => {
          setOpen(false);
        }}
        limits={config.limits}
        loginMark={me?.loginMark}
        choice={choice}
        onDelete={(target, after) => {
          deleting.ask({ target, offset, ...after });
        }}
      />
      <DeleteDialog request={deleting.request} onClose={deleting.close} />
    </div>
  );
}

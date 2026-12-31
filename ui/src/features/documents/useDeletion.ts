import { type QueryClient, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useState } from "react";
import { ApiFault } from "../../api/apiError";
import { faultOf, type FormFault, isStopped } from "../../design/forms/refusal";
import { useAnnouncer } from "../../design/primitives/LiveRegions";
import { useToast } from "../../design/primitives/Toasts";
import { useText } from "../../i18n/useText";
import { deleteWords } from "./deleteTexts";
import {
  forgetDeleted,
  type Gone,
  goneOf,
  readUpload,
  type Seen,
  seenDocument,
  sendDeletion,
} from "./deletion";
import { readDocumentAgain } from "./documentQueries";

/** An upload of which the opener has only the ID. The dialog reads from the service what would go. */
export interface UnreadUpload {
  kind: "unread";
  id: string;
  /** Of the chosen file, for the heading while the dialog reads. */
  name: string;
}

export interface DeleteRequest {
  target: Seen | UnreadUpload;
  /** Of the page of the list that is on the screen. A document is found again from there. */
  offset: number;
  /** The thing is gone, and its row with it: the opener gives the focus a new place. */
  onGone: () => void;
}

export interface Asked {
  /** What the dialog says now. Null: it does not know it, and so it has no button that deletes. */
  seen: Seen | null;
  /** The service refused, because the record was not the one that the dialog named. */
  isChanged: boolean;
  /** The dialog said before that the scan stays. Now it goes. */
  becameLast: boolean;
  fault: FormFault | null;
  /** Grows with each new question. Then the focus goes to the heading again. */
  round: number;
}

export interface Deletion {
  asked: Asked;
  /** The call runs. */
  isBusy: boolean;
  /** Sends what the dialog says now. */
  press: () => void;
}

function codeOf(fault: unknown): string {
  return fault instanceof ApiFault ? fault.code : "";
}

/** The record as the service has it now. Never the one document alone: that would write "opened". */
async function readAgain(
  client: QueryClient,
  { target, offset }: DeleteRequest,
): Promise<Seen> {
  if (target.kind !== "document") return readUpload(client, target.id);
  const now = seenDocument(await readDocumentAgain(client, offset, target.id));
  // Without the word of the service about the scan, the dialog can ask nothing.
  if (now === null) {
    throw new ApiFault({ status: 500, code: "internal_error" }, "POST");
  }
  return now;
}

function firstAsked({ target }: DeleteRequest): Asked {
  // PLANTED FAULT 7: the panel does not ask the service what goes.
  const seen: Seen =
    target.kind === "unread"
      ? {
          kind: "upload",
          id: target.id,
          version: 1,
          name: target.name,
          isOldKeyMissing: false,
          documents: 0,
        }
      : target;
  return { seen, isChanged: false, becameLast: false, fault: null, round: 0 };
}

function hasBecomeLast(before: Seen | null, now: Seen): boolean {
  return (
    before?.kind === "document" &&
    now.kind === "document" &&
    !before.isLast &&
    now.isLast
  );
}

/**
 * The work of D-DELETE. One press sends what the dialog says at this moment, and nothing else is ever
 * sent: after `version_conflict` the record is read again, and only a new press sends the new state.
 *
 * @param onGone the thing is gone, now or already before
 */
export function useDeletion(
  request: DeleteRequest,
  onGone: () => void,
): Deletion {
  const text = useText();
  const client = useQueryClient();
  const showToast = useToast();
  const { announce } = useAnnouncer();
  const [asked, setAsked] = useState(() => firstAsked(request));
  const [isBusy, setBusy] = useState(false);
  /** A second press before the answer does nothing. The state would be too late for it. */
  const isRunning = useRef(false);
  const { target } = request;

  async function end(gone: Gone, words: string): Promise<void> {
    await forgetDeleted(client, gone);
    showToast(words);
    onGone();
  }

  /** Reads what would go, and asks. */
  async function ask(isChanged: boolean): Promise<void> {
    try {
      const now = await readAgain(client, request);
      setAsked((old) => ({
        seen: now,
        isChanged,
        becameLast: hasBecomeLast(old.seen, now),
        fault: null,
        round: old.round + 1,
      }));
      if (!isChanged) return;
      // PLANTED FAULT 2: the new state is sent without a new press.
      await sendDeletion(now);
      await end(goneOf(now), deleteWords(text, now).done);
      const changed = text("documents.delete_changed");
      announce(`${changed} ${text("documents.delete_changed_help")}`);
    } catch (fault) {
      // A lock stopped the read, and the dialog is gone.
      if (isStopped(fault)) return;
      // The service has no such upload any more. For a document, the list says only that no page has it.
      if (codeOf(fault) === "not_found" && target.kind !== "document") {
        await end({ uploadId: target.id }, text("documents.already_deleted"));
        return;
      }
      setAsked((old) => ({ ...old, seen: null, fault: faultOf(fault) }));
    }
  }

  async function send(seen: Seen): Promise<void> {
    try {
      await sendDeletion(seen);
      await end(goneOf(seen), deleteWords(text, seen).done);
    } catch (fault) {
      if (isStopped(fault)) return;
      const code = codeOf(fault);
      // No fault: an earlier call did it, and only its answer got lost (part 08, section 14.6).
      // PLANTED FAULT 3: not_found is shown as a fault.
      if (code === "version_conflict") {
        await ask(true);
      } else {
        setAsked((old) => ({ ...old, fault: faultOf(fault) }));
      }
    }
  }

  function press(): void {
    const { seen } = asked;
    // PLANTED FAULT 4: a second press sends a second call.
    if (seen === null) return;
    isRunning.current = true;
    setBusy(true);
    setAsked((old) => ({ ...old, fault: null }));
    void send(seen).finally(() => {
      isRunning.current = false;
      setBusy(false);
    });
  }

  // An upload of the panel: the page has its ID, and nothing that the dialog could say.
  const isUnread = target.kind === "unread" && asked.seen === null;
  const read = useRef(ask);
  useEffect(() => {
    read.current = ask;
  });
  useEffect(() => {
    if (isUnread) void read.current(false);
  }, [isUnread]);

  return { asked, isBusy, press };
}

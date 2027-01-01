import { type QueryClient, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useState } from "react";
import { ApiFault } from "../../api/apiError";
import { faultOf, type FormFault, isStopped } from "../../design/forms/refusal";
import { useAnnouncer } from "../../design/primitives/LiveRegions";
import { useToast } from "../../design/primitives/Toasts";
import { useText } from "../../i18n/useText";
import { openPeriod } from "../../session/openPeriod";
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
import { SECOND_PRESS_MILLISECONDS, useSettled } from "./useSettled";

/**
 * If the dialog is gone before the second press of a double click, this press goes to the page behind it:
 * it takes the focus away, or presses what stands there.
 */
function secondPress(): Promise<void> {
  return new Promise((resolve) => {
    setTimeout(resolve, SECOND_PRESS_MILLISECONDS);
  });
}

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
  /** The thing is gone, and the dialog is still open: a row that is not in a list of the service goes now. */
  onDeleted?: (() => void) | undefined;
  /** The dialog is closed after it: the opener gives the focus a new place. */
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
  /** The call runs, or the read after a refused one, or the dialog is about to close. */
  isBusy: boolean;
  /** What the dialog says now stands there long enough to be read. Before, its button takes no press. */
  isSettled: boolean;
  /** Somebody wanted to leave while the deletion was on its way. */
  mustWait: boolean;
  /** Sends what the dialog says now. */
  press: () => void;
  /** Closes the dialog, but not while the deletion is on its way: closed, it would look cancelled. */
  leave: () => void;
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
  const seen = target.kind === "unread" ? null : target;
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
 * @param onLeave the person decided against it, and nothing is on its way
 */
export function useDeletion(
  request: DeleteRequest,
  onGone: () => void,
  onLeave: () => void,
): Deletion {
  const text = useText();
  const client = useQueryClient();
  const showToast = useToast();
  const { announce } = useAnnouncer();
  const [asked, setAsked] = useState(() => firstAsked(request));
  const isSettled = useSettled(asked);
  /**
   * "sends": the deletion is on its way. "reads": it was refused, and the record is read again. "ends": the
   * thing is gone, and the dialog closes by itself in a moment.
   */
  const [work, setWork] = useState<"none" | "sends" | "reads" | "ends">("none");
  const [mustWait, setMustWait] = useState(false);
  /** A second press before the answer does nothing. The state would be too late for it. */
  const isRunning = useRef(false);
  /** False after the dialog is gone. An answer can still come then. */
  const isThere = useRef(true);
  /** The second press of the last double click is over. The first press can be the one that opened the dialog. */
  const pressIsOver = useRef<Promise<void>>(Promise.resolve());
  useEffect(() => {
    isThere.current = true;
    pressIsOver.current = secondPress();
    return () => {
      isThere.current = false;
    };
  }, []);
  const { target } = request;

  async function end(gone: Gone, words: string): Promise<void> {
    const { number } = openPeriod();
    request.onDeleted?.();
    await forgetDeleted(client, gone);
    if (isThere.current) {
      setWork("ends");
      await pressIsOver.current;
    }
    // A lock or another login came in between. The name must not come back in a toast. After "Back" of the
    // browser it is still the same person, who hears that the thing is deleted.
    if (openPeriod().number !== number) return;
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
      // Without the dialog there is nothing to read and to decide.
      if (!isChanged || !isThere.current) return;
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
      if (code === "not_found") {
        await end(goneOf(seen), text("documents.already_deleted"));
      } else if (code === "version_conflict") {
        setWork("reads");
        setMustWait(false);
        await ask(true);
      } else {
        setAsked((old) => ({ ...old, fault: faultOf(fault) }));
      }
    }
  }

  function press(): void {
    const { seen } = asked;
    if (isRunning.current || seen === null) return;
    isRunning.current = true;
    pressIsOver.current = secondPress();
    setWork("sends");
    setAsked((old) => ({ ...old, fault: null }));
    void send(seen).finally(() => {
      isRunning.current = false;
      setWork("none");
      setMustWait(false);
    });
  }

  function leave(): void {
    if (work === "ends") return;
    if (work !== "sends") {
      onLeave();
      return;
    }
    setMustWait(true);
    announce(text("documents.delete_wait"));
  }

  // An upload of the panel: the page has its ID, and nothing that the dialog could say.
  const isUnread = target.kind === "unread";
  const read = useRef(ask);
  useEffect(() => {
    read.current = ask;
  });
  useEffect(() => {
    if (isUnread) void read.current(false);
  }, [isUnread]);

  return {
    asked,
    isBusy: work !== "none",
    isSettled,
    mustWait,
    press,
    leave,
  };
}

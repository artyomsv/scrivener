import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useState } from "react";
import { serverNow } from "../../api/serverClock";
import { startDownload } from "../../api/startDownload";
import { faultOf } from "../../design/forms/refusal";
import { useAnnouncer } from "../../design/primitives/LiveRegions";
import { useText } from "../../i18n/useText";
import { noteEnded, noteStarted } from "../../session/preparedExport";
import { askBeforePart, codeOf, exportStateQuery, isLeft } from "./exportCalls";
import type { Notice } from "./ExportNotice";

/** The service has the request of the browser after this time. */
const LOOK_AFTER_MILLISECONDS = 1_500;

export interface Parts {
  /** The page asks for this part at the moment. */
  asking: number | null;
  /** A part of this person is on its way, perhaps to another tab. */
  isPartRunning: boolean;
  load: (part: number) => void;
}

/** @param onOver the service does not know this list any more */
export function useParts(
  exportId: string,
  onNotice: (notice: Notice | null) => void,
  onOver: () => void,
): Parts {
  const text = useText();
  const client = useQueryClient();
  const { announce } = useAnnouncer();
  const { data, error } = useQuery(exportStateQuery(exportId));
  const [asking, setAsking] = useState<number | null>(null);
  /** A second press before the answer does nothing. The state would be too late for it. */
  const isAsking = useRef(false);

  const isOver = codeOf(error) === "not_found";
  useEffect(() => {
    if (isOver) onOver();
  }, [isOver, onOver]);

  const hasEnded = data?.partRunning === false;
  useEffect(() => {
    if (hasEnded && exportId === "") noteEnded(exportId);
  }, [hasEnded, exportId]);

  async function start(part: number): Promise<void> {
    const { queryKey } = exportStateQuery(exportId);
    try {
      const state = await askBeforePart(exportId);
      if (!state.partRunning) {
        startDownload("/api/exports/{exportId}/parts/{part}", {
          exportId,
          part,
        });
        noteStarted(exportId, part, new Date(serverNow()).toISOString());
        announce(text("export.part_started", { part }));
        setTimeout(() => {
          void client.invalidateQueries({ queryKey });
        }, LOOK_AFTER_MILLISECONDS);
      }
      // Until the service says something else.
      client.setQueryData(queryKey, { partRunning: true });
    } catch (fault) {
      if (isLeft(fault)) return;
      if (codeOf(fault) === "not_found") onOver();
      else onNotice({ kind: "not_started", part, fault: faultOf(fault) });
    }
  }

  return {
    asking,
    isPartRunning: data?.partRunning === true,
    load: (part) => {
      if (isAsking.current) return;
      isAsking.current = true;
      setAsking(part);
      onNotice(null);
      void start(part).finally(() => {
        isAsking.current = false;
        setAsking(null);
      });
    },
  };
}

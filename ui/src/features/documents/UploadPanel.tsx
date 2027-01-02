import { type ReactElement, useRef, useState } from "react";
import type { PublicLimits } from "../../api/generated";
import { Button } from "../../design/primitives/Button";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { SidePanel } from "../../design/primitives/SidePanel";
import { useText } from "../../i18n/useText";
import { openPeriod } from "../../session/openPeriod";
import {
  type PendingFile,
  removeFile,
  sendFiles,
  useFilesOfOtherLogin,
  usePendingFiles,
} from "../../session/pendingFiles";
import { DropArea } from "./DropArea";
import { checkFiles } from "./fileCheck";
import { FileRow } from "./FileRow";
import styles from "./UploadPanel.module.css";
import type { DeleteRequest, UnreadUpload } from "./useDeletion";

export interface UploadPanelProps {
  isOpen: boolean;
  onClose: () => void;
  limits: PublicLimits;
  /** Of GET /api/me. The files go only to the vault of this login. */
  loginMark: string | undefined;
  /** Of useChoice, if the page has a second place to choose files. Else the panel has its own. */
  choice?: Choice | undefined;
  /**
   * Opens D-DELETE for a stored file. The panel has only the ID of its upload, so the dialog reads what
   * would go.
   *
   * @param after what the panel does when the upload is gone: first its row goes, and after the dialog the
   *     focus gets a place
   */
  onDelete?:
    | ((
        target: UnreadUpload,
        after: Pick<DeleteRequest, "onDeleted" | "onGone">,
      ) => void)
    | undefined;
}

function SumLine({ files }: { files: readonly PendingFile[] }): ReactElement {
  const text = useText();
  const count = (state: PendingFile["state"]) =>
    files.filter((each) => each.state === state).length;
  const refused = count("REFUSED");
  return (
    <p role="status" className={styles["sum"]}>
      {text("upload.sum", {
        sent: count("SENT"),
        all: files.length - refused,
        refused,
      })}
    </p>
  );
}

/** Why the last choice or drop took no file. */
export type Nothing = "too_many" | "no_file" | undefined;

interface NoticesProps {
  files: readonly PendingFile[];
  limits: PublicLimits;
  nothing: Nothing;
}

/** What a person must know before the list. No notice names a file. */
function Notices({ files, limits, nothing }: NoticesProps): ReactElement {
  const text = useText();
  const isOtherLogin = useFilesOfOtherLogin();
  const isVaultFull = files.some(
    ({ problem }) => problem?.code === "vault_full",
  );
  return (
    <>
      {isOtherLogin && (
        <NoticeBar tone="warning" title={text("upload.other_login")} />
      )}
      {/* The app cannot delete a year yet, so the text does not send the person to "delete, or export". */}
      {isVaultFull && (
        <NoticeBar tone="danger" title={text("upload.vault_full")} />
      )}
      {nothing === "too_many" && (
        <NoticeBar
          tone="danger"
          title={text("upload.too_many", { files: limits.filesPerUpload })}
        >
          {text("upload.too_many_help")}
        </NoticeBar>
      )}
      {nothing === "no_file" && (
        <NoticeBar tone="warning" title={text("upload.nothing")} />
      )}
    </>
  );
}

export interface Choice {
  nothing: Nothing;
  choose: (files: readonly File[]) => void;
  onNothing: () => void;
}

/** Takes the files of one choice or drop. The panel shows them, wherever they were chosen. */
export function useChoice(
  limits: PublicLimits,
  loginMark: string | undefined,
): Choice {
  const [nothing, setNothing] = useState<Nothing>(undefined);

  async function choose(chosen: readonly File[]): Promise<void> {
    const { number } = openPeriod();
    const checked = await checkFiles(chosen, limits);
    // A lock came during the read of the first bytes. Another person can have unlocked in another tab
    // since then, and this panel must not get the names of these files.
    if (openPeriod().number !== number) return;
    setNothing(checked === null ? "too_many" : undefined);
    if (checked !== null) sendFiles(checked, loginMark);
  }

  return {
    nothing,
    choose: (chosen) => {
      void choose(chosen);
    },
    onNothing: () => {
      setNothing("no_file");
    },
  };
}

/** Adds documents (part 08, page P05). The files go on when the panel is closed. */
export function UploadPanel({
  isOpen,
  onClose,
  limits,
  loginMark,
  choice,
  onDelete,
}: UploadPanelProps): ReactElement {
  const text = useText();
  const files = usePendingFiles();
  const own = useChoice(limits, loginMark);
  const { nothing, choose, onNothing } = choice ?? own;
  const list = useRef<HTMLUListElement>(null);

  /** The button of the row is gone, and the focus must not go to the start of the page. */
  function focusList(): void {
    list.current?.focus();
  }

  function remove(id: string): void {
    removeFile(id);
    focusList();
  }

  /** Undefined: the page has no dialog, so no row offers "Delete". */
  const ask =
    onDelete &&
    (({ id, file, uploadId = "" }: PendingFile): void => {
      onDelete(
        { kind: "unread", id: uploadId, name: file.name },
        {
          onDeleted: () => {
            removeFile(id);
          },
          onGone: focusList,
        },
      );
    });

  return (
    <SidePanel
      title={text("upload.title")}
      isOpen={isOpen}
      onClose={onClose}
      actions={
        <Button kind="primary" onPress={onClose}>
          {text("upload.done")}
        </Button>
      }
    >
      <Notices files={files} limits={limits} nothing={nothing} />
      <DropArea limits={limits} onChoose={choose} onNothing={onNothing} />
      <div>
        <ul
          ref={list}
          tabIndex={-1}
          aria-label={text("upload.list")}
          className={styles["list"]}
        >
          {files.map((each) => (
            <FileRow
              key={each.id}
              each={each}
              limits={limits}
              onRemove={remove}
              onDelete={ask}
            />
          ))}
        </ul>
        <SumLine files={files} />
      </div>
    </SidePanel>
  );
}

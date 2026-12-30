import { type ReactElement, useRef, useState } from "react";
import type { PublicLimits } from "../../api/generated";
import { Button } from "../../design/primitives/Button";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { SidePanel } from "../../design/primitives/SidePanel";
import { errorText } from "../../i18n/codeText";
import { useText } from "../../i18n/useText";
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

export interface UploadPanelProps {
  isOpen: boolean;
  onClose: () => void;
  limits: PublicLimits;
  /** Of GET /api/me. The files go only to the vault of this login. */
  loginMark: string | undefined;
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

/** Adds documents (part 08, page P05). The files go on when the panel is closed. */
export function UploadPanel({
  isOpen,
  onClose,
  limits,
  loginMark,
}: UploadPanelProps): ReactElement {
  const text = useText();
  const files = usePendingFiles();
  const isOtherLogin = useFilesOfOtherLogin();
  const [isTooMany, setIsTooMany] = useState(false);
  const list = useRef<HTMLUListElement>(null);
  const isVaultFull = files.some(
    ({ problem }) => problem?.code === "vault_full",
  );

  async function choose(chosen: readonly File[]): Promise<void> {
    const checked = await checkFiles(chosen, limits);
    setIsTooMany(checked === null);
    if (checked !== null) sendFiles(checked, loginMark);
  }

  function remove(id: string): void {
    removeFile(id);
    // The button is gone, and the focus must not go to the start of the page.
    list.current?.focus();
  }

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
      {isOtherLogin && (
        <NoticeBar tone="warning" title={text("upload.other_login")} />
      )}
      {isVaultFull && (
        <NoticeBar
          tone="danger"
          title={errorText(text, { code: "vault_full" }).sentence}
        />
      )}
      {isTooMany && (
        <NoticeBar
          tone="danger"
          title={text("upload.too_many", { files: limits.filesPerUpload })}
        >
          {text("upload.too_many_help")}
        </NoticeBar>
      )}
      <DropArea
        limits={limits}
        onChoose={(chosen) => {
          void choose(chosen);
        }}
      />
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
            />
          ))}
        </ul>
        <SumLine files={files} />
      </div>
    </SidePanel>
  );
}

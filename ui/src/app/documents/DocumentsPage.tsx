import { useQuery, useSuspenseQuery } from "@tanstack/react-query";
import { type ReactElement, useState } from "react";
import { Button } from "../../design/primitives/Button";
import { UploadPanel } from "../../features/documents/UploadPanel";
import { useText } from "../../i18n/useText";
import { meQuery, publicConfigQuery } from "../startQueries";
import styles from "./DocumentsPage.module.css";

/**
 * Page P05 (part 08). It has the upload panel. The list of the documents comes with
 * artyomsv/scrivener#276, so the page says nothing about what the vault holds.
 */
export function DocumentsPage(): ReactElement {
  const text = useText();
  const { data: config } = useSuspenseQuery(publicConfigQuery);
  // RequireState has asked already. The files go only to the vault of this login.
  const { data: me } = useQuery({ ...meQuery, enabled: false });
  const [isOpen, setOpen] = useState(false);
  const opener = (block: boolean): ReactElement => (
    <Button
      kind="primary"
      icon="export"
      block={block}
      onPress={() => {
        setOpen(true);
      }}
    >
      {text("upload.title")}
    </Button>
  );
  return (
    <div className={styles["page"]}>
      <header className={styles["head"]}>
        <h1>{text("page.documents.title")}</h1>
        <div className={styles["wide"]}>{opener(false)}</div>
      </header>
      <p className={styles["body"]}>{text("upload.no_list")}</p>
      {/* On a phone the button stays above the navigation. */}
      <div className={styles["small"]}>{opener(true)}</div>
      <UploadPanel
        isOpen={isOpen}
        onClose={() => {
          setOpen(false);
        }}
        limits={config.limits}
        loginMark={me?.loginMark}
      />
    </div>
  );
}

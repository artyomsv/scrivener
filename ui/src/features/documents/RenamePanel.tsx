import { useQueryClient } from "@tanstack/react-query";
import { type ReactElement, useState } from "react";
import { ApiFault } from "../../api/apiError";
import type { DocumentView } from "../../api/generated";
import { RecordForm } from "../../design/forms/RecordForm";
import { SaveButton } from "../../design/forms/SaveButton";
import { useRecordForm } from "../../design/forms/useRecordForm";
import { Button } from "../../design/primitives/Button";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { SidePanel } from "../../design/primitives/SidePanel";
import { TextField } from "../../design/primitives/TextField";
import { useText } from "../../i18n/useText";
import { readDocumentAgain, renameDocument } from "./documentQueries";

/** L23 of part 03: the longest name. */
const MAX_LENGTH = 200;

export interface RenamePanelProps {
  /** Null: the panel is closed. */
  row: DocumentView | null;
  /** Of the page of the list that shows the document. */
  offset: number;
  onClose: () => void;
}

interface FormProps extends RenamePanelProps {
  row: DocumentView;
}

/**
 * After `version_conflict` the form shows the name that somebody else gave, keeps the typed one and asks
 * again: the next save sends the new version (part 03, section 6). So both names are on the page, and
 * nothing is written over without a second press.
 */
function NameForm({ row, offset, onClose }: FormProps): ReactElement {
  const text = useText();
  const client = useQueryClient();
  const [version, setVersion] = useState(row.version);
  /** The name of another window or device. Undefined: nobody else has changed it. */
  const [nameNow, setNameNow] = useState<string>();
  const form = useRecordForm({
    record: { values: { name: row.name ?? "" } },
    fields: {
      name: {
        label: text("documents.name"),
        required: true,
        maxLength: MAX_LENGTH,
      },
    },
    save: async ({ values }) => {
      try {
        await renameDocument(client, row.id, version, values.name.trim());
      } catch (fault) {
        if (!(fault instanceof ApiFault) || fault.code !== "version_conflict") {
          throw fault;
        }
        const now = await readDocumentAgain(client, offset, row.id);
        // PLANTED FAULT 2: the form keeps the version that is too old.
        setVersion(row.version);
        setNameNow(now.name ?? "");
        throw fault;
      }
    },
    onSaved: onClose,
  });
  const close = (): void => {
    form.leave(onClose);
  };
  return (
    <SidePanel
      title={text("documents.rename_title")}
      isOpen
      onClose={close}
      focusField
      actions={
        <>
          <SaveButton form={form} />
          <Button onPress={close}>{text("action.cancel")}</Button>
        </>
      }
    >
      <RecordForm form={form}>
        {nameNow !== undefined && (
          <NoticeBar
            tone="warning"
            title={text("documents.name_now", { name: nameNow })}
          >
            {text("documents.name_now_help")}
          </NoticeBar>
        )}
        <TextField {...form.input("name")} maxLength={MAX_LENGTH} />
      </RecordForm>
    </SidePanel>
  );
}

/** The side panel for the name of one document. A lock takes it away with its text. */
export function RenamePanel({
  row,
  offset,
  onClose,
}: RenamePanelProps): ReactElement | null {
  if (row === null) return null;
  return <NameForm key={row.id} row={row} offset={offset} onClose={onClose} />;
}

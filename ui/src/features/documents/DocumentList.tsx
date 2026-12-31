import type { UseQueryResult } from "@tanstack/react-query";
import {
  type ReactElement,
  type RefObject,
  useEffect,
  useId,
  useState,
} from "react";
import type { DocumentView, PageDocumentView } from "../../api/generated";
import { MissingValue } from "../../design/domain/MissingValue";
import { faultOf, type FormFault, isStopped } from "../../design/forms/refusal";
import { Button } from "../../design/primitives/Button";
import { EmptyState } from "../../design/primitives/EmptyState";
import { ErrorPanel } from "../../design/primitives/ErrorPanel";
import { Icon } from "../../design/primitives/Icon";
import { useAnnouncer } from "../../design/primitives/LiveRegions";
import {
  Menu,
  type MenuEntry,
  type MenuGroup,
} from "../../design/primitives/Menu";
import { NoticeBar } from "../../design/primitives/NoticeBar";
import { Pager } from "../../design/primitives/Pager";
import { Skeleton } from "../../design/primitives/Skeleton";
import { Table } from "../../design/primitives/Table";
import type { Column } from "../../design/primitives/tableTypes";
import { WorkSquares } from "../../design/primitives/WorkSquares";
import { errorText } from "../../i18n/codeText";
import { formatTime } from "../../i18n/format";
import { type TextFunction, useText } from "../../i18n/useText";
import { type Seen, seenDocument } from "./deletion";
import styles from "./DocumentList.module.css";
import { downloadOriginal, PAGE_SIZE } from "./documentQueries";
import { fileIcon, fileWords, isUnreadable, nameOf } from "./documentTexts";
import { RenamePanel } from "./RenamePanel";
import { WorkLine } from "./WorkLine";

export interface DocumentListProps {
  /** Of documentListQuery for this page. */
  list: UseQueryResult<PageDocumentView>;
  /** The first document of the page, counted from 0. */
  offset: number;
  onOffset: (offset: number) => void;
  /** Opens D-DELETE for a document or for an upload in work. */
  onDelete: (target: Seen) => void;
  /** The heading above the list. After a deletion the focus goes there, because the row is gone. */
  headingRef: RefObject<HTMLHeadingElement | null>;
  /** The list is built again after another login. The element with the focus went away with the old one. */
  takesFocus: boolean;
}

/** "id": this original is on its way. "fault": the last one did not come. */
type Download = { id: string } | { fault: FormFault } | null;

function useDownload(): {
  download: Download;
  save: (row: DocumentView) => void;
} {
  const [download, setDownload] = useState<Download>(null);
  function save(row: DocumentView): void {
    // One at a time: an original can have 50 MB, and it is in the memory of the page.
    if (download !== null && "id" in download) return;
    setDownload({ id: row.id });
    downloadOriginal(row).then(
      () => {
        setDownload(null);
      },
      (fault: unknown) => {
        // A lock stopped it, and the page is gone.
        setDownload(isStopped(fault) ? null : { fault: faultOf(fault) });
      },
    );
  }
  return { download, save };
}

function State({ row }: { row: DocumentView }): ReactElement {
  const text = useText();
  // A document that does not open says so in the place of its name. Nobody knows its file.
  if (row.name === undefined) return <MissingValue />;
  return (
    <span className={styles["state"]}>
      <Icon name={fileIcon(row)} size="small" />
      <span>{fileWords(text, row)}</span>
    </span>
  );
}

interface Actions {
  rename: (row: DocumentView) => void;
  save: (row: DocumentView) => void;
  remove: (target: Seen) => void;
}

/** What changes or gives one document. A record that does not open has none of it: nobody may write over it. */
function entriesOf(
  text: TextFunction,
  row: DocumentView,
  { rename, save }: Actions,
): MenuEntry[] {
  if (isUnreadable(row)) return [];
  const entries: MenuEntry[] = [
    {
      label: text("documents.rename"),
      icon: "edit",
      onAction: () => {
        rename(row);
      },
    },
  ];
  // The service sends no file with a virus, and none that is not there yet.
  if (row.readingState !== "BLOCKED" && row.readingState !== "RECEIVING") {
    entries.push({
      label: text("documents.download"),
      icon: "download",
      onAction: () => {
        save(row);
      },
    });
  }
  return entries;
}

/**
 * The menu gives the focus back to its button one picture after it closed. A dialog takes the element with
 * the focus as its opener, and gives the focus back to it after "Cancel". So the dialog opens only when
 * the button has the focus again. Else the focus would be nowhere afterwards.
 */
function afterMenu(task: () => void): void {
  requestAnimationFrame(() => {
    requestAnimationFrame(task);
  });
}

/**
 * The menu of one document. "Delete" stands alone below a line, also for a record that does not open and
 * for a file with a virus: the service opens nothing that goes. It is missing only if the service did not
 * say whether the scan goes too, because then the dialog could not say it.
 */
function groupsOf(
  text: TextFunction,
  row: DocumentView,
  actions: Actions,
): MenuGroup[] {
  const entries = entriesOf(text, row, actions);
  const groups: MenuGroup[] = entries.length > 0 ? [{ entries }] : [];
  const target = seenDocument(row);
  if (target !== null) {
    const remove = (): void => {
      afterMenu(() => {
        actions.remove(target);
      });
    };
    groups.push({
      entries: [
        {
          label: text("action.delete"),
          icon: "delete",
          danger: true,
          onAction: remove,
        },
      ],
    });
  }
  return groups;
}

function columnsOf(
  text: TextFunction,
  actions: Actions,
): readonly [Column<DocumentView>, ...Column<DocumentView>[]] {
  return [
    {
      id: "name",
      label: text("documents.name"),
      cell: (row) =>
        row.name === undefined ? (
          <span className={styles["unreadable"]}>{nameOf(text, row)}</span>
        ) : (
          <strong>{row.name}</strong>
        ),
    },
    {
      id: "state",
      label: text("documents.state"),
      cell: (row) => <State row={row} />,
    },
    {
      id: "uploaded",
      label: text("documents.uploaded"),
      cell: ({ createdAt }) => (
        <time dateTime={createdAt}>{formatTime(createdAt)}</time>
      ),
    },
    {
      id: "menu",
      label: text("documents.actions"),
      kind: "menu",
      cell: (row) => {
        const groups = groupsOf(text, row, actions);
        if (groups.length === 0) return null;
        return (
          <Menu
            label={text("documents.actions_for", { name: nameOf(text, row) })}
            groups={groups}
          />
        );
      },
    },
  ];
}

/** A large original takes some time, and the browser shows nothing before it is saved. */
function DownloadNotice({
  download,
}: {
  download: Download;
}): ReactElement | null {
  const text = useText();
  const { announce } = useAnnouncer();
  const isRunning = download !== null && "id" in download;
  const words = text("documents.loading_file");
  useEffect(() => {
    if (isRunning) announce(words);
  }, [announce, isRunning, words]);
  if (download === null) return null;
  if ("fault" in download) {
    return (
      <NoticeBar tone="danger" title={text("documents.not_saved")}>
        {errorText(text, download.fault).sentence}
      </NoticeBar>
    );
  }
  return (
    <p className={styles["status"]}>
      <WorkSquares />
      {words}
    </p>
  );
}

/** The documents of the vault (part 08, page P05): one page of them, and what is in work above it. */
export function DocumentList({
  list,
  offset,
  onOffset,
  onDelete,
  headingRef,
  takesFocus,
}: DocumentListProps): ReactElement {
  const text = useText();
  const { download, save } = useDownload();
  const [renamed, setRenamed] = useState<DocumentView | null>(null);
  const countId = useId();
  const { data } = list;
  const isShown = data !== undefined;
  useEffect(() => {
    // Only a focus that is nowhere moves: a person can be in the upload panel.
    if (!isShown || !takesFocus || document.activeElement !== document.body) {
      return;
    }
    headingRef.current?.focus({ preventScroll: true });
  }, [headingRef, isShown, takesFocus]);
  if (data === undefined) {
    if (!list.isError) {
      return (
        <div className={styles["list"]}>
          <div className={styles["fault"]}>
            <Skeleton rows={10} size="normal" />
          </div>
        </div>
      );
    }
    return (
      <div className={styles["fault"]}>
        <ErrorPanel
          title={text("documents.no_list")}
          error={faultOf(list.error)}
          onTryAgain={() => {
            void list.refetch();
          }}
        />
      </div>
    );
  }
  // The end of the list comes from the total, never from a short page (part 03, section 10).
  const count = text("documents.count", { count: data.total });
  return (
    <section className={styles["list"]} aria-labelledby={countId}>
      <h2 ref={headingRef} id={countId} tabIndex={-1} className={styles["bar"]}>
        {count}
      </h2>
      <DownloadNotice download={download} />
      <WorkLine onDelete={onDelete} />
      <Table
        caption={text("documents.caption")}
        columns={columnsOf(text, {
          rename: setRenamed,
          save,
          remove: onDelete,
        })}
        rows={data.items}
        rowKey={({ id }) => id}
        rowName={(row) => nameOf(text, row)}
        isLoading={list.isPlaceholderData}
        cardsBelow={40}
        empty={
          <EmptyState
            title={text("documents.page_empty")}
            action={
              <Button
                onPress={() => {
                  void list.refetch();
                }}
              >
                {text("action.load_again")}
              </Button>
            }
          />
        }
      />
      <footer className={styles["foot"]}>
        <Pager
          page={{ total: data.total, offset, limit: PAGE_SIZE }}
          count={count}
          isLoading={list.isPlaceholderData}
          onChange={onOffset}
        />
      </footer>
      <RenamePanel
        row={renamed}
        offset={offset}
        onClose={() => {
          setRenamed(null);
        }}
      />
    </section>
  );
}
